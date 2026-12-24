package com.byeonggon.latent.backup

import android.content.ContentResolver
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import androidx.core.net.toUri
import com.byeonggon.latent.data.SettingsRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.IOException
import java.io.SyncFailedException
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

    /** Opens [file] to be written from its start; what it held is gone. */
    @Throws(IOException::class)
    fun open(file: Uri): ParcelFileDescriptor = try {
        resolver.openFileDescriptor(file, "wt")
    } catch (e: IOException) {
        throw e
    } catch (e: Exception) {
        // A provider that does not take the mode, or is gone, says so in its own way.
        throw IOException("Cannot open $file", e)
    } ?: throw IOException("Cannot open $file")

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
 * The only whole backups ever deleted are those this installation wrote into this folder itself and still knows by
 * name ([com.byeonggon.latent.data.AppSettings.automaticBackups]): a backup the person saved or renamed, one of
 * another phone or of the app before it was installed again, and anything else kept in the folder, stays. Of
 * unfinished files, only those with the name an automatic backup has while it is written are cleared away.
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

    /** When a try last could not write its file: the next waits [RETRY_AFTER]. Forgotten with the app, and with the folder. */
    @Volatile
    private var failedAt: Long? = null

    /** The backup being written now, and the folder it goes into. */
    @Volatile
    private var inFlight: Pair<String, Deferred<Outcome>>? = null

    private sealed interface Outcome {
        data object Saved : Outcome

        /** The folder was changed or given up while its backup was written: nothing of it stays. */
        data object GivenUp : Outcome

        data class Failed(val why: AutomaticBackupFailure) : Outcome
    }

    /** The name of the folder [tree] is, or null when it cannot be read now. */
    suspend fun folderName(tree: String): String? = withContext(Dispatchers.IO) { BackupFolder(resolver, tree.toUri()).name() }

    /**
     * Takes [tree] as the folder to save into, or none with null; the next [runIfDue] makes a backup at once. A
     * backup being written into another folder at that moment is stopped and leaves nothing there: a folder turned
     * off gets no file after that. The backups known as this installation's are those of the folder they are in, so
     * that turning the backups off and on again keeps them, and another folder starts with none.
     */
    suspend fun useFolder(tree: String?) {
        settings.update {
            when {
                tree == null -> it.copy(backupFolder = null)
                tree == it.automaticBackupsFolder -> it.copy(backupFolder = tree, automaticBackupAt = 0)
                else -> it.copy(backupFolder = tree, automaticBackupAt = 0, automaticBackupsFolder = tree, automaticBackups = emptySet())
            }
        }
        _failure.value = null
        failedAt = null
        inFlight?.let { (folder, write) -> if (folder != tree) write.cancel() }
    }

    /**
     * Makes a backup if a folder is chosen and the last one is [EVERY] old or was made, by the clock, after now.
     * Returns whether the folder now holds one of this moment. Never throws but when it is cancelled; the unfinished
     * file is deleted then too. After a try that could not write its file, the next is not made for [RETRY_AFTER]:
     * this is called each time the library comes back to the front.
     */
    suspend fun runIfDue(): Boolean = running.withLock {
        val current = settings.settings.first()
        val tree = current.backupFolder ?: return false
        val now = clock()
        // A clock that was ahead when the last was made would otherwise keep the next away until it is right again.
        if (current.automaticBackupAt in (now - EVERY + 1)..now) return false
        failedAt?.let { if (now in it until it + RETRY_AFTER) return false }
        val own = if (current.automaticBackupsFolder == tree) current.automaticBackups else emptySet()
        _writing.value = true
        try {
            val outcome = try {
                coroutineScope {
                    val write = async(Dispatchers.IO) { write(BackupFolder(resolver, tree.toUri()), tree, own, now) }
                    inFlight = tree to write
                    try {
                        write.await()
                    } finally {
                        inFlight = null
                    }
                }
            } catch (e: CancellationException) {
                // Stopped by [useFolder], unless it is this call that was cancelled.
                currentCoroutineContext().ensureActive()
                Outcome.GivenUp
            }
            when (outcome) {
                Outcome.Saved -> {
                    _failure.value = null
                    failedAt = null
                }
                // What is shown and waited for is the new folder's by now.
                Outcome.GivenUp -> Unit
                is Outcome.Failed -> {
                    _failure.value = outcome.why
                    // A folder that is not there costs one look, and is to be found again as soon as its card is back.
                    failedAt = now.takeIf { outcome.why != AutomaticBackupFailure.FOLDER_GONE }
                }
            }
            outcome == Outcome.Saved
        } finally {
            _writing.value = false
        }
    }

    private suspend fun write(folder: BackupFolder, tree: String, own: Set<String>, now: Long): Outcome {
        if (folder.name() == null) return Outcome.Failed(AutomaticBackupFailure.FOLDER_GONE)
        val name = BackupFormat.automaticFileName(Instant.ofEpochMilli(now), zone())
        val before = try {
            folder.files { BackupFormat.AUTOMATIC_FILE.matches(it.removeSuffix(BackupFormat.UNFINISHED_SUFFIX)) }
        } catch (e: IOException) {
            return Outcome.Failed(AutomaticBackupFailure.FOLDER_GONE)
        }
        // What a try that was stopped with the app left behind: never a whole backup.
        val (unfinished, backups) = before.partition { it.name.endsWith(BackupFormat.UNFINISHED_SUFFIX) }
        unfinished.forEach { folder.delete(it.uri) }
        val mine = backups.filter { it.name in own }
        // Made within this very minute, by a clock that went back or by another phone: it stands for this one.
        if (backups.any { it.name == name }) return withContext(NonCancellable) { done(tree, now, mine.map { it.name }.toSet()) }

        val partName = name + BackupFormat.UNFINISHED_SUFFIX
        val part = try {
            folder.create(partName)
        } catch (e: IOException) {
            return Outcome.Failed(AutomaticBackupFailure.NOT_WRITTEN)
        }
        var whole = false
        try {
            // A provider gives a file another name when the one asked for is taken, here by a folder or by what
            // could not be deleted above: under such a name it would never be cleared away again.
            if (folder.nameOf(part) != partName) return Outcome.Failed(AutomaticBackupFailure.NOT_WRITTEN)
            ParcelFileDescriptor.AutoCloseOutputStream(folder.open(part)).use { output ->
                writer.write(output)
                output.flush()
                try {
                    // On the card before older backups make way for it.
                    output.fd.sync()
                } catch (e: SyncFailedException) {
                    // A provider that hands out a pipe has nothing to sync.
                }
            }
            whole = true
        } catch (e: CancellationException) {
            throw e
        } catch (e: BackupTooLargeException) {
            return Outcome.Failed(AutomaticBackupFailure.TOO_LARGE)
        } catch (e: Exception) {
            // Not only IOException: a document provider is another app, and what it throws comes over as it is.
            return Outcome.Failed(AutomaticBackupFailure.NOT_WRITTEN)
        } finally {
            // Also when cancelled: nothing unfinished stays in the person's folder.
            if (!whole) withContext(NonCancellable) { folder.delete(part) }
        }
        // The backup is whole: it gets its name and is counted even if the app is being left just now.
        return withContext(NonCancellable) {
            if (folderNow() != tree) {
                folder.delete(part)
                return@withContext Outcome.GivenUp
            }
            val named = folder.rename(part, name)
            when {
                named == null -> {
                    folder.delete(part)
                    Outcome.Failed(AutomaticBackupFailure.NOT_WRITTEN)
                }
                // Under another name than the one asked for it would never be counted or deleted again, so it does not stay.
                folder.nameOf(named) != name -> {
                    folder.delete(named)
                    Outcome.Failed(AutomaticBackupFailure.NOT_WRITTEN)
                }
                else -> {
                    // The one just made always stays, whatever the names of the others say of their age: a clock that
                    // was ahead once has left names from the future. The names sort by their time.
                    val deleted = mine.sortedByDescending { it.name }.drop(KEPT - 1).filter { folder.delete(it.uri) }.map { it.name }
                    done(tree, now, mine.map { it.name }.toSet() - deleted.toSet() + name)
                }
            }
        }
    }

    private suspend fun folderNow(): String? = try {
        settings.settings.first().backupFolder
    } catch (e: IOException) {
        null
    }

    /** Notes that the backup of [now] is in the folder [tree], and which of the backups there are this installation's. */
    private suspend fun done(tree: String, now: Long, own: Set<String>): Outcome = try {
        // The folder may have been changed or given up meanwhile: the time is of a backup into this one.
        settings.update { if (it.backupFolder == tree) it.copy(automaticBackupAt = now, automaticBackupsFolder = tree, automaticBackups = own) else it }
        Outcome.Saved
    } catch (e: IOException) {
        // The phone is full: the backup is in the folder, and unknown to the next try, which makes another.
        Outcome.Failed(AutomaticBackupFailure.NOT_WRITTEN)
    }

    companion object {
        /** A week between two backups: a choice, not a measurement. */
        const val EVERY = 7 * 24 * 60 * 60 * 1000L

        /** How many automatic backups stay in the folder, a month of them: a choice as well. */
        const val KEPT = 4

        /** An hour before a backup that could not be written is tried again while the app stays open: a choice too. */
        const val RETRY_AFTER = 60 * 60 * 1000L
    }
}
