package com.byeonggon.latent.backup

import android.content.ContentResolver
import android.database.Cursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import android.util.Log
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
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.FilterOutputStream
import java.io.IOException
import java.io.OutputStream
import java.io.SyncFailedException
import java.security.MessageDigest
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

    /**
     * A backup that was not to stay (its folder was turned off or changed as it got its name, or it could not be
     * noted) may still be there: it could not be read to be told from another's file, or not deleted. Said
     * whichever folder is chosen by then.
     */
    LEFT_BEHIND,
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
        resolver.query(root, arrayOf(Document.COLUMN_DISPLAY_NAME), null, null)?.use { if (it.moveToFirst()) it.text(Document.COLUMN_DISPLAY_NAME) else null }
    } catch (e: Exception) {
        // A card taken out or a tree that is no tree shows up as an exception, of a kind that depends on the provider.
        null
    }

    /** What the row holds under [column], asked for by name: a provider may answer with other columns than those asked for, or in another order. */
    private fun Cursor.text(column: String): String? = getColumnIndex(column).takeIf { it >= 0 }?.let(::getString)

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
                    val id = cursor.text(Document.COLUMN_DOCUMENT_ID) ?: continue
                    val name = cursor.text(Document.COLUMN_DISPLAY_NAME) ?: continue
                    if (cursor.text(Document.COLUMN_MIME_TYPE) == Document.MIME_TYPE_DIR || !wanted(name)) continue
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

    /** The file called [name] in the folder, or null when there is none or the folder cannot be listed. */
    fun find(name: String): Uri? = try {
        files { it == name }.firstOrNull()?.uri
    } catch (e: IOException) {
        null
    }

    /** Renames [file]. Returns it under its new name, or null when the provider did not rename it. */
    fun rename(file: Uri, name: String): Uri? = try {
        DocumentsContract.renameDocument(resolver, file, name)
    } catch (e: Exception) {
        null
    }

    /** What [file] is called now, or null when that cannot be told. */
    fun nameOf(file: Uri): String? = try {
        resolver.query(file, arrayOf(Document.COLUMN_DISPLAY_NAME), null, null)?.use { if (it.moveToFirst()) it.text(Document.COLUMN_DISPLAY_NAME) else null }
    } catch (e: Exception) {
        null
    }

    /**
     * Whether [file] holds what [mark] is the mark of ([BackupMark]); null when it cannot be read now. No more of it
     * is read than the backup was long: a large file under a backup's name costs no more than the backup did.
     */
    fun holds(file: Uri, mark: String): Boolean? {
        val length = BackupMark.lengthOf(mark) ?: return false
        return try {
            resolver.openInputStream(file)?.use { input ->
                val digest = BackupMark.digest()
                val buffer = ByteArray(64 * 1024)
                var left = length
                while (left > 0) {
                    val read = input.read(buffer, 0, minOf(left, buffer.size.toLong()).toInt())
                    if (read < 0) return false
                    digest.update(buffer, 0, read)
                    left -= read
                }
                input.read() < 0 && BackupMark.of(length, digest) == mark
            }
        } catch (e: Exception) {
            null
        }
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
 * What a backup this installation wrote is known again by: its length and the SHA-256 of what is in it, as
 * `LENGTH-HEX`. Its name is not enough for that: another file can come to have it, in a folder two phones save into
 * or that another app copies into, and so is the place a provider keeps it at, which a file put there later takes over.
 */
internal object BackupMark {
    fun digest(): MessageDigest = MessageDigest.getInstance("SHA-256")

    fun of(length: Long, digest: MessageDigest): String = "$length-" + digest.digest().joinToString("") { "%02x".format(it) }

    /** The mark of [bytes], for what is already in memory. */
    fun of(bytes: ByteArray): String = of(bytes.size.toLong(), digest().apply { update(bytes) })

    /** How long what [mark] is of is; null for what is no mark. */
    fun lengthOf(mark: String): Long? = mark.substringBefore('-', "").toLongOrNull()?.takeIf { it >= 0 }

    /** Passes on what is written to it and marks it. */
    class Marking(out: OutputStream) : FilterOutputStream(out) {
        private val digest = digest()
        private var length = 0L

        override fun write(byte: Int) {
            out.write(byte)
            digest.update(byte.toByte())
            length++
        }

        override fun write(bytes: ByteArray, offset: Int, count: Int) {
            out.write(bytes, offset, count)
            digest.update(bytes, offset, count)
            length += count
        }

        /** The mark of all that was written; asked for once, at the end. */
        fun mark(): String = of(length, digest)
    }
}

/**
 * The backups the app makes by itself: one into the folder the person chose when the last is [EVERY] old, under a
 * name of its own ([BackupFormat.automaticFileName]), and the newest [KEPT] of them stay. A backup is written under
 * another name and given its own once it is whole, so that a file with a backup's name can be restored.
 *
 * The only whole backups ever deleted are those this installation wrote into this folder itself and still knows, by
 * name and by what is in them ([com.byeonggon.latent.data.AppSettings.automaticBackups], [BackupMark]): a backup the
 * person saved or renamed, one of another phone or of the app before it was installed again, a file that has taken
 * the name of one of its own since, and anything else kept in the folder, stays. Of unfinished files, only those
 * with the name an automatic backup has while it is written are cleared away.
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
     * off gets no file after that, or it is said that one may be there ([AutomaticBackupFailure.LEFT_BEHIND]). The backups known as this installation's are those of the folder they are in, so
     * that turning the backups off and on again keeps them, and another folder starts with none.
     */
    suspend fun useFolder(tree: String?) {
        settings.update {
            when {
                tree == null -> it.copy(backupFolder = null)
                tree == it.automaticBackupsFolder -> it.copy(backupFolder = tree, automaticBackupAt = 0)
                else -> it.copy(backupFolder = tree, automaticBackupAt = 0, automaticBackupsFolder = tree, automaticBackups = emptyMap())
            }
        }
        // A backup that may have been left behind is of the folder that was: it stays said until a backup is made.
        _failure.update { it.takeIf { why -> why == AutomaticBackupFailure.LEFT_BEHIND } }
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
        val current = settingsNow() ?: return false
        val tree = current.backupFolder ?: return false
        val now = clock()
        // A clock that was ahead when the last was made would otherwise keep the next away until it is right again.
        if (current.automaticBackupAt in (now - EVERY + 1)..now) return false
        failedAt?.let { if (now in it until it + RETRY_AFTER) return false }
        val own = if (current.automaticBackupsFolder == tree) current.automaticBackups else emptyMap()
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
            when {
                outcome == Outcome.Saved -> {
                    _failure.value = null
                    failedAt = null
                }
                outcome !is Outcome.Failed -> Unit
                // Of the folder that was written into, whichever is chosen by now.
                outcome.why == AutomaticBackupFailure.LEFT_BEHIND -> {
                    _failure.value = outcome.why
                    if (settingsNow()?.backupFolder == tree) failedAt = now
                }
                // What else is shown and waited for is the new folder's by now, also when the old one's try failed.
                settingsNow()?.backupFolder != tree -> Unit
                else -> {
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

    private suspend fun write(folder: BackupFolder, tree: String, own: Map<String, String>, now: Long): Outcome {
        if (folder.name() == null) return Outcome.Failed(AutomaticBackupFailure.FOLDER_GONE)
        val name = BackupFormat.automaticFileName(Instant.ofEpochMilli(now), zone())
        // Turned off or changed between the look at the settings and here, before [useFolder] could know of this write.
        if (folderNow(tree) != tree) return Outcome.GivenUp
        val before = try {
            folder.files { BackupFormat.AUTOMATIC_FILE.matches(it.removeSuffix(BackupFormat.UNFINISHED_SUFFIX)) }
        } catch (e: IOException) {
            return Outcome.Failed(AutomaticBackupFailure.FOLDER_GONE)
        }
        // What a try that was stopped with the app left behind: never a whole backup.
        val (unfinished, backups) = before.partition { it.name.endsWith(BackupFormat.UNFINISHED_SUFFIX) }
        unfinished.forEach { folder.delete(it.uri) }
        val mine = backups.filter { it.name in own }
        val known = own.filterKeys { key -> mine.any { it.name == key } }
        if (backups.any { it.name == name }) {
            // Its own, made within this very minute by a clock that went back: it stands for this one. Another's of
            // that name (a second installation in the folder, a copy, a file put in its place) is no backup of this
            // library: the name is free again at the next try.
            val standing = backups.singleOrNull { it.name == name }?.takeIf { file -> own[name]?.let { folder.holds(file.uri, it) } == true }
            return if (standing != null) withContext(NonCancellable) { commit(tree, now, known) } else Outcome.Failed(AutomaticBackupFailure.NOT_WRITTEN)
        }

        val partName = name + BackupFormat.UNFINISHED_SUFFIX
        val part = try {
            folder.create(partName)
        } catch (e: IOException) {
            return Outcome.Failed(AutomaticBackupFailure.NOT_WRITTEN)
        }
        var whole = false
        var mark = ""
        try {
            // A provider gives a file another name when the one asked for is taken, here by a folder or by what
            // could not be deleted above: under such a name it would never be cleared away again.
            if (folder.nameOf(part) != partName) return Outcome.Failed(AutomaticBackupFailure.NOT_WRITTEN)
            folder.open(part).use { descriptor ->
                ParcelFileDescriptor.AutoCloseOutputStream(descriptor).use { output ->
                    val marking = BackupMark.Marking(output)
                    writer.write(marking)
                    marking.flush()
                    mark = marking.mark()
                    try {
                        // On the card before older backups make way for it.
                        output.fd.sync()
                    } catch (e: SyncFailedException) {
                        // A provider that hands out a pipe has nothing to sync, and says so with no size; of a file,
                        // this is the card saying that what was written did not get onto it.
                        if (descriptor.statSize >= 0) throw e
                    }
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
            // Also when cancelled: nothing unfinished stays in the person's folder, or it is said that it may.
            if (!whole) withContext(NonCancellable) { clear(folder, part) }
        }
        // The backup is whole: it gets its name and is counted even if the app is being left just now.
        return withContext(NonCancellable) {
            if (folderNow(tree) != tree) {
                clear(folder, part)
                return@withContext Outcome.GivenUp
            }
            val named = folder.rename(part, name)
            // A provider can fail after it has renamed: a file under the new name may be the backup all the same.
            val there = named ?: folder.find(name)
            // Under another name than the one asked for it would never be counted or deleted again, so it does not stay.
            if (named != null && folder.nameOf(named) != name) {
                return@withContext if (discard(folder, named, mark)) Outcome.Failed(AutomaticBackupFailure.NOT_WRITTEN) else leftBehind()
            }
            // The backup is the file that holds what was just written, looked at before it is counted and before
            // anything makes way for it: another writer may have put a file of its own in that place meanwhile.
            val verified = there?.let { folder.holds(it, mark) }
            if (named == null && verified != true) {
                // Still the unfinished one, which goes. If it cannot be deleted it may have got its name after all,
                // and so may a file of that name that cannot be read: either way a backup may be there unknown.
                val cleared = clear(folder, part)
                return@withContext if (!cleared || (there != null && verified == null)) leftBehind() else Outcome.Failed(AutomaticBackupFailure.NOT_WRITTEN)
            }
            // Another's by now: left alone, not counted and not noted, and the backup is tried again.
            if (there == null || verified == false) return@withContext Outcome.Failed(AutomaticBackupFailure.NOT_WRITTEN)
            val landed: Uri = there
            // Counted before older ones make way for it: one that cannot be noted (the phone is full) does not stay,
            // or each try would leave another that no later one knows to delete. Nor does one whose folder was
            // turned off or changed while it got its name, after the look above: the note is where that shows last.
            val noted = commit(tree, now, known + (name to mark))
            if (noted != Outcome.Saved) return@withContext if (discard(folder, landed, mark)) noted else leftBehind()
            // The one just made always stays, and of the others the newest by their names, which sort by their
            // time, that still hold what was written under them: a file in the place of one is none of the [KEPT],
            // and no older backup makes way for it. A name later than the one just made is of a clock that was
            // ahead once: such a backup is older than it says, and goes first. With no more than stay, none is read;
            // and while the one just made cannot be read to be sure of it, none makes way for it.
            if (verified == null) Log.w("AutomaticBackup", "The backup just made cannot be read back: nothing older is deleted for it")
            val newestFirst = mine.sortedWith(compareBy<FolderFile> { it.name > name }.thenByDescending { it.name }).takeIf { it.size >= KEPT && verified == true }.orEmpty()
            // No longer its own: deleted, or holding something else than it wrote under that name.
            val gone = HashSet<String>()
            var staying = 1
            for (file in newestFirst) {
                // Two files of one name, as some providers allow: which is whose is not for this to guess.
                if (backups.count { it.name == file.name } > 1) continue
                when (folder.holds(file.uri, known.getValue(file.name))) {
                    true -> if (staying < KEPT) staying++ else if (folder.delete(file.uri)) gone += file.name
                    false -> gone += file.name
                    // Cannot be read now: it is neither counted nor deleted, and waits for another time.
                    null -> Unit
                }
            }
            if (gone.isNotEmpty()) note(tree, known + (name to mark) - gone)
            Outcome.Saved
        }
    }

    /**
     * Deletes [file], which this try wrote, while it still holds what was written ([mark]): by now another writer
     * may have put a file of its own in that place, which is not this try's to delete. Returns whether nothing of
     * the try is left; false when the file cannot be read to be told, or cannot be deleted.
     */
    private fun discard(folder: BackupFolder, file: Uri, mark: String): Boolean = when (folder.holds(file, mark)) {
        true -> folder.delete(file)
        false -> true
        null -> false
    }

    /** Says at once that a backup may have been left: a write stopped by [useFolder] has no outcome that is looked at. */
    private fun leftBehind(): Outcome {
        _failure.value = AutomaticBackupFailure.LEFT_BEHIND
        return Outcome.Failed(AutomaticBackupFailure.LEFT_BEHIND)
    }

    /**
     * Deletes the unfinished file [part]. One that cannot be deleted may still be there, which is said at once: the
     * next try in this folder clears it away and says how that try went, but a folder turned off has no next try.
     */
    private fun clear(folder: BackupFolder, part: Uri): Boolean = folder.delete(part).also { if (!it) _failure.value = AutomaticBackupFailure.LEFT_BEHIND }

    /** The folder chosen now; taken as unchanged, still [tree], when the settings cannot be read, so that a whole backup is not deleted for that. */
    private suspend fun folderNow(tree: String): String? = settingsNow().let { if (it == null) tree else it.backupFolder }

    private suspend fun settingsNow() = try {
        settings.settings.first()
    } catch (e: IOException) {
        null
    }

    /**
     * Notes that the backup of [now] is in the folder [tree], and which backups there are this installation's, if
     * that is still the folder chosen at this moment; [Outcome.GivenUp] and nothing noted if it is not. The look
     * and the note are one step, so that a folder turned off beside it is either told of in time or was turned off
     * after its backup was made.
     */
    private suspend fun commit(tree: String, now: Long, own: Map<String, String>): Outcome = try {
        var chosen = false
        settings.update {
            chosen = it.backupFolder == tree
            if (chosen) it.copy(automaticBackupAt = now, automaticBackupsFolder = tree, automaticBackups = own) else it
        }
        if (chosen) Outcome.Saved else Outcome.GivenUp
    } catch (e: IOException) {
        Outcome.Failed(AutomaticBackupFailure.NOT_WRITTEN)
    }

    /** Notes which backups in the folder [tree] are still this installation's, while its list is that folder's. */
    private suspend fun note(tree: String, own: Map<String, String>) {
        try {
            settings.update { if (it.automaticBackupsFolder == tree) it.copy(automaticBackups = own) else it }
        } catch (e: IOException) {
            // What stays noted of a backup that is gone names no file, and costs nothing.
        }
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
