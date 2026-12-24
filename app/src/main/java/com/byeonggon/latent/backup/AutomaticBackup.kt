package com.byeonggon.latent.backup

import android.content.ContentResolver
import android.database.SQLException
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import androidx.core.net.toUri
import com.byeonggon.latent.data.SettingsRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.IOException
import java.time.Instant
import java.time.ZoneId

/** Why the last backup the app tried to make by itself was not made. */
enum class AutomaticBackupFailure {
    /** The folder cannot be read now: its card or drive is out, it was deleted, or the access to it was taken away. */
    FOLDER_GONE,

    /** The folder is there and the file could not be written, or not given its name. */
    NOT_WRITTEN,

    /** The library is larger than a restore reads (see [BackupTooLargeException]). */
    TOO_LARGE,
}

/** A file of the backup folder. */
internal data class FolderFile(val uri: Uri, val name: String)

/**
 * The folder the person chose for the backups the app makes by itself, reached through the tree the system's folder
 * dialog gave. Only its own files are looked at, never what is in the folders inside it.
 */
internal class BackupFolder(private val resolver: ContentResolver, private val tree: Uri) {
    private val root: Uri get() = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))

    /** The folder's name, or null when it cannot be read now. */
    fun name(): String? = try {
        resolver.query(root, arrayOf(Document.COLUMN_DISPLAY_NAME), null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
    } catch (e: Exception) {
        // A card taken out or a tree that is no tree shows up as an exception, of a kind that depends on the provider.
        null
    }

    /**
     * The files of the folder whose names [wanted] takes, folders left out. Only those are kept, so that a folder of
     * very many other files costs their listing and nothing more.
     */
    @Throws(IOException::class)
    fun files(wanted: (String) -> Boolean): List<FolderFile> = try {
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        val columns = arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE)
        resolver.query(children, columns, null, null)?.use { cursor ->
            buildList {
                while (cursor.moveToNext()) {
                    val id = cursor.getString(0) ?: continue
                    val name = cursor.getString(1) ?: continue
                    if (cursor.getString(2) == Document.MIME_TYPE_DIR || !wanted(name)) continue
                    add(FolderFile(DocumentsContract.buildDocumentUriUsingTree(tree, id), name))
                }
            }
        } ?: throw IOException("Cannot list the backup folder")
    } catch (e: IOException) {
        throw e
    } catch (e: Exception) {
        throw IOException("Cannot list the backup folder", e)
    }

    /** Makes an empty file called [name]. A provider gives it another name when that one is taken: see [nameOf]. */
    @Throws(IOException::class)
    fun create(name: String): Uri = try {
        // Any other type would have the provider add an extension of its own choosing to the name.
        DocumentsContract.createDocument(resolver, root, "application/octet-stream", name)
    } catch (e: Exception) {
        throw IOException("Cannot make $name", e)
    } ?: throw IOException("Cannot make $name")

    /** Renames [file]. Returns it under its new name, or null when the provider did not rename it. */
    fun rename(file: Uri, name: String): Uri? = try {
        DocumentsContract.renameDocument(resolver, file, name)
    } catch (e: Exception) {
        null
    }

    /** What [file] is called now, or null when that cannot be told. */
    fun nameOf(file: Uri): String? = try {
        resolver.query(file, arrayOf(Document.COLUMN_DISPLAY_NAME), null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
    } catch (e: Exception) {
        null
    }

    /** Deletes [file]. Returns whether it is gone. */
    fun delete(file: Uri): Boolean = try {
        DocumentsContract.deleteDocument(resolver, file)
    } catch (e: Exception) {
        // A provider says that it cannot in its own way; the file then stays where it is.
        false
    }
}

/**
 * The backups the app makes by itself: one into the folder the person chose when the last is [EVERY] old, under a
 * name of its own ([BackupFormat.automaticFileName]), and the newest [KEPT] of them stay. A backup is written under
 * another name and given its own once it is whole, so that a file with a backup's name can be restored.
 *
 * Nothing but files with exactly those names is ever deleted: a backup the person saved or renamed, and anything
 * else they keep in the folder, stays.
 */
class AutomaticBackup(
    private val resolver: ContentResolver,
    private val settings: SettingsRepository,
    private val writer: BackupWriter,
    private val clock: () -> Long = System::currentTimeMillis,
    private val zone: () -> ZoneId = ZoneId::systemDefault,
) {
    private val running = Mutex()
    private val _failure = MutableStateFlow<AutomaticBackupFailure?>(null)

    /** Why the last try made no backup; null after one that did, and before the first. Forgotten when the app closes. */
    val failure: StateFlow<AutomaticBackupFailure?> = _failure.asStateFlow()

    private val _writing = MutableStateFlow(false)
    val writing: StateFlow<Boolean> = _writing.asStateFlow()

    /** The name of the folder [tree] is, or null when it cannot be read now. */
    suspend fun folderName(tree: String): String? = withContext(Dispatchers.IO) { BackupFolder(resolver, tree.toUri()).name() }

    /**
     * Makes a backup if a folder is chosen and the last one is [EVERY] old or was made, by the clock, after now.
     * Returns whether the folder now holds one of this moment. Never throws but when it is cancelled; the unfinished
     * file is deleted then too.
     */
    suspend fun runIfDue(): Boolean = running.withLock {
        val current = settings.settings.first()
        val tree = current.backupFolder ?: return false
        val now = clock()
        // A clock that was ahead when the last was made would otherwise keep the next away until it is right again.
        if (current.automaticBackupAt in (now - EVERY + 1)..now) return false
        _writing.value = true
        try {
            val failed = withContext(Dispatchers.IO) { write(BackupFolder(resolver, tree.toUri()), tree, now) }
            _failure.value = failed
            failed == null
        } finally {
            _writing.value = false
        }
    }

    private suspend fun write(folder: BackupFolder, tree: String, now: Long): AutomaticBackupFailure? {
        if (folder.name() == null) return AutomaticBackupFailure.FOLDER_GONE
        val name = BackupFormat.automaticFileName(Instant.ofEpochMilli(now), zone())
        val before = try {
            folder.files { BackupFormat.AUTOMATIC_FILE.matches(it.removeSuffix(BackupFormat.UNFINISHED_SUFFIX)) }
        } catch (e: IOException) {
            return AutomaticBackupFailure.FOLDER_GONE
        }
        // What a try that was stopped with the app left behind: never a whole backup.
        val (unfinished, backups) = before.partition { it.name.endsWith(BackupFormat.UNFINISHED_SUFFIX) }
        unfinished.forEach { folder.delete(it.uri) }
        // Made within this very minute, by a clock that went back: it stands for this one.
        if (backups.any { it.name == name }) return withContext(NonCancellable) { done(tree, now) }

        val part = try {
            folder.create(name + BackupFormat.UNFINISHED_SUFFIX)
        } catch (e: IOException) {
            return AutomaticBackupFailure.NOT_WRITTEN
        }
        var whole = false
        try {
            val output = resolver.openOutputStream(part, "wt") ?: throw IOException("Cannot open $part")
            output.use { writer.write(it) }
            whole = true
        } catch (e: BackupTooLargeException) {
            return AutomaticBackupFailure.TOO_LARGE
        } catch (e: IOException) {
            return AutomaticBackupFailure.NOT_WRITTEN
        } catch (e: SecurityException) {
            return AutomaticBackupFailure.NOT_WRITTEN
        } catch (e: SQLException) {
            return AutomaticBackupFailure.NOT_WRITTEN
        } finally {
            // Also when cancelled: nothing unfinished stays in the person's folder.
            if (!whole) withContext(NonCancellable) { folder.delete(part) }
        }
        // The backup is whole: it gets its name and is counted even if the app is being left just now.
        return withContext(NonCancellable) {
            val named = folder.rename(part, name)
            when {
                named == null -> {
                    folder.delete(part)
                    AutomaticBackupFailure.NOT_WRITTEN
                }
                // A provider gives a file another name when the one asked for is taken: such a one would never be
                // counted or deleted again, so it does not stay.
                folder.nameOf(named) != name -> {
                    folder.delete(named)
                    AutomaticBackupFailure.NOT_WRITTEN
                }
                else -> {
                    // The one just made always stays, whatever the names of the others say of their age: a clock that
                    // was ahead once has left names from the future. The names sort by their time.
                    backups.sortedByDescending { it.name }.drop(KEPT - 1).forEach { folder.delete(it.uri) }
                    done(tree, now)
                }
            }
        }
    }

    /** Notes that the backup of [now] is in the folder [tree]. */
    private suspend fun done(tree: String, now: Long): AutomaticBackupFailure? {
        // The folder may have been changed or given up meanwhile: the time is of a backup into this one.
        settings.update { if (it.backupFolder == tree) it.copy(automaticBackupAt = now) else it }
        _failure.value = null
        return null
    }

    companion object {
        /** A week between two backups: a choice, not a measurement. */
        const val EVERY = 7 * 24 * 60 * 60 * 1000L

        /** How many automatic backups stay in the folder, a month of them: a choice as well. */
        const val KEPT = 4
    }
}
