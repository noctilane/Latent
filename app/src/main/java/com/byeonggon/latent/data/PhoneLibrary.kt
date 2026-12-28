package com.byeonggon.latent.data

import android.content.ContentResolver
import android.content.ContentUris
import android.content.Context
import android.content.IntentSender
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import androidx.room.withTransaction
import com.byeonggon.latent.BuildConfig
import com.byeonggon.latent.data.db.AppDatabase
import com.byeonggon.latent.data.db.GeoSource
import com.byeonggon.latent.data.db.MediaDao
import com.byeonggon.latent.data.db.MediaItemEntity
import com.byeonggon.latent.data.db.MediaKind
import com.byeonggon.latent.data.db.MediaOrigin
import com.byeonggon.latent.location.MediaMetadataReader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File

/**
 * The photos and videos that other apps keep on the phone, such as its camera's, listed in the library
 * without being copied or changed. What is done to them is kept as settings. The person chooses the
 * folders; the library's own folder is never among them.
 *
 * Deleted, such a file goes to the system's trash, which keeps it in its folder under a hidden name, and its entry
 * is in the trash here with what was done to the photo: [MediaItemEntity.path] says where the system keeps it and
 * [MediaItemEntity.trashedFrom] where it was. The system puts it back or deletes it for good, at the person's word
 * to its own question; the app only follows what the system's trash holds.
 */
class PhoneLibrary(private val context: Context, private val database: AppDatabase) {
    /** A folder of the phone with photos or videos in it: [path] as MediaStore names it, such as "DCIM/Camera/". */
    data class Folder(val path: String, val count: Int)

    private class Row(val path: String, val folder: String, val name: String, val kind: MediaKind, val size: Long, val takenAt: Long)

    /** A file in the system's trash: [path] where it is kept, [from] where it was, [expires] the second it goes for good. */
    private class Trashed(val path: String, val from: String, val expires: Long)

    private val resolver get() = context.contentResolver
    private val collection: Uri = MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL)

    /** The folders that hold photos or videos, the most filled first, leaving out the library's own and phone raw files. */
    suspend fun folders(): List<Folder> = withContext(Dispatchers.IO) {
        rows().groupingBy { it.folder }.eachCount().map { (path, count) -> Folder(path, count) }.sortedByDescending { it.count }
    }

    /**
     * Lists the photos and videos in [chosen] folders that the library does not have yet, and drops
     * what is gone from the phone, and what lay in folders no longer chosen unless it was edited.
     * What the system took into its trash is in the trash here, and back in the library once it is back in its place.
     * Returns how many were added.
     */
    suspend fun refresh(chosen: Set<String>): Int = withContext(Dispatchers.IO) { listFrom(chosen) }

    @OptIn(ExperimentalCoroutinesApi::class)
    private val readers = Dispatchers.IO.limitedParallelism(READERS)

    private suspend fun listFrom(chosen: Set<String>): Int = coroutineScope {
        val dao = database.mediaDao()
        followTheSystemsTrash(dao)
        val known = dao.fromPhone()
        // A card that is out takes its files with it for now: they are away, not gone, and keep what was done to them
        // while their folder stays chosen. A card that never comes back is forgotten by taking its folder out.
        val gone = known.filter {
            // What is in the trash is the system's to keep and cannot be looked for where it is: its entry stays
            // until the system has it no longer, or its folder is chosen no longer, as with a file in its place.
            val from = it.trashedFrom
            if (it.trashedAt != null && from != null) return@filter folderOf(from) !in chosen && it.edit == null
            val there = File(it.path).exists()
            val wanted = folderOf(it.path) in chosen
            if (there) !wanted && it.edit == null else !wanted || !isAway(it.path)
        }
        gone.map { it.id }.chunked(500).forEach { dao.deleteByIds(it) }
        if (chosen.isEmpty()) return@coroutineScope 0

        // A file in the place of one that is in the trash is another photo: only what is in its place is known by it.
        val have = known.mapTo(HashSet()) { it.path }
        val fresh = rows().filter { it.folder in chosen && it.path !in have }
        val now = System.currentTimeMillis()
        for (batch in fresh.chunked(BATCH)) {
            ensureActive()
            // Reading the place out of each file is what takes the time; a few at once make the most of the storage.
            val items = batch.map { row -> async(readers) { row to MediaMetadataReader.read(File(row.path), row.kind) } }.awaitAll().map { (row, metadata) ->
                MediaItemEntity(
                    path = row.path,
                    fileName = row.name,
                    kind = row.kind,
                    sizeBytes = row.size,
                    capturedAt = row.takenAt.takeIf { it > 0 } ?: metadata.capturedAt ?: File(row.path).lastModified(),
                    importedAt = now,
                    latitude = metadata.location?.latitude,
                    longitude = metadata.location?.longitude,
                    altitude = metadata.location?.altitude,
                    geoSource = if (metadata.location != null) GeoSource.CAMERA else GeoSource.NONE,
                    origin = MediaOrigin.PHONE,
                )
            }
            database.withTransaction { items.forEach { dao.insertUnlessKnown(it) } }
        }
        fresh.size
    }

    /**
     * Brings the entries in line with the system's trash, where a photo of another app goes when it is deleted, here
     * or in any other app. An entry whose file went there is in the trash here and keeps what was done to the photo;
     * one whose file is back in its place is back in the library; one that the system keeps no longer is dropped.
     * Where the system will not say what its trash holds, nothing changes, and a file that is gone is a photo deleted.
     */
    private suspend fun followTheSystemsTrash(dao: MediaDao) {
        val trashed = trashed() ?: return
        val known = dao.fromPhone()
        val (inTrash, listed) = known.partition { it.trashedAt != null }
        val kept = trashed.mapTo(HashSet()) { it.path }
        // What an entry already stands for is no other entry's: two files deleted under one name are two photos.
        val claimed = inTrash.mapNotNullTo(HashSet()) { item -> item.path.takeIf { it in kept } }
        val places = listed.mapTo(HashSet()) { it.path }
        for (item in inTrash) {
            if (item.path in kept) continue
            val from = item.trashedFrom ?: continue
            // The system gives a file another name in its trash when it puts off the day the file goes.
            val renamed = trashed.filter { it.from == from && it.path !in claimed }.maxByOrNull { it.expires }
            when {
                renamed != null -> {
                    dao.setPlace(item.id, renamed.path, item.trashedAt, from)
                    claimed += renamed.path
                }
                // Back in its place, put there by the system at this app's asking or another's, unless that place
                // has meanwhile been taken by another photo that the library knows.
                File(from).exists() && places.add(from) -> dao.setPlace(item.id, from, null, null)
                // A card that is out takes its trash with it.
                isAway(from) -> Unit
                else -> dao.deleteByIds(listOf(item.id))
            }
        }
        val now = System.currentTimeMillis()
        for (item in listed) {
            if (File(item.path).exists()) continue
            // Of several deleted under this name, the one deleted last: the others were gone before this file was.
            // Not told apart by size, which another app's edit changes without the entry's following it.
            val there = trashed.filter { it.from == item.path && it.path !in claimed }.maxByOrNull { it.expires } ?: continue
            dao.setPlace(item.id, there.path, now, item.path)
            claimed += there.path
        }
    }

    /**
     * What the system keeps in its trash; null when it will not say. Asked for as such: unasked, the system leaves
     * what is in its trash out of every listing. A file there keeps its folder and is named ".trashed-", the second
     * it goes for good, "-" and its own name (MediaProvider's `FileUtils.PATTERN_EXPIRES_FILE`).
     */
    private fun trashed(): List<Trashed>? = try {
        val asked = Bundle().apply { putInt(MediaStore.QUERY_ARG_MATCH_TRASHED, MediaStore.MATCH_ONLY) }
        resolver.query(collection, arrayOf(MediaStore.MediaColumns.DATA), asked, null)?.use { cursor ->
            val result = ArrayList<Trashed>()
            while (cursor.moveToNext()) {
                val file = File(cursor.getString(0) ?: continue)
                val (expires, name) = TRASHED_NAME.matchEntire(file.name)?.destructured ?: continue
                result += Trashed(file.path, File(file.parentFile, name).path, expires.toLongOrNull() ?: continue)
            }
            result
        }
    } catch (e: Exception) {
        Log.w("PhoneLibrary", "The system will not say what its trash holds", e)
        null
    }

    /**
     * Whether the volume that held [path] is out: the system knows it in another state than mounted, or (a card
     * taken out of its reader) no longer at all. What the phone itself holds is always mounted while the app runs.
     */
    private fun isAway(path: String): Boolean = when (Environment.getExternalStorageState(File(path))) {
        Environment.MEDIA_MOUNTED, Environment.MEDIA_MOUNTED_READ_ONLY, null -> false
        else -> true
    }

    /**
     * The address by which the system knows the file at [path], for asking it to delete the file; null if it does
     * not know it as a picture or a video. Their own address: the system refuses a request to delete or trash what
     * is named as any file (MediaProvider's "All requested items must be Media items").
     */
    fun uriOf(path: String): Uri? = uriOf(path, inTrash = false)

    /** The same of a file that the system keeps in its trash at [path] when [inTrash], where it is found only when asked for as such. */
    private fun uriOf(path: String, inTrash: Boolean): Uri? {
        val columns = arrayOf(MediaStore.MediaColumns._ID, MediaStore.Files.FileColumns.MEDIA_TYPE)
        val found = if (inTrash) {
            val asked = Bundle().apply {
                putString(ContentResolver.QUERY_ARG_SQL_SELECTION, "${MediaStore.MediaColumns.DATA} = ?")
                putStringArray(ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS, arrayOf(path))
                putInt(MediaStore.QUERY_ARG_MATCH_TRASHED, MediaStore.MATCH_ONLY)
            }
            resolver.query(collection, columns, asked, null)
        } else {
            resolver.query(collection, columns, "${MediaStore.MediaColumns.DATA} = ?", arrayOf(path), null)
        }
        return found?.use {
            if (!it.moveToFirst()) return null
            val of = when (it.getInt(1)) {
                MediaStore.Files.FileColumns.MEDIA_TYPE_IMAGE -> MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
                MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO -> MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
                // Asked about with the others, such a file would have the system refuse them all.
                else -> return null
            }
            ContentUris.withAppendedId(of, it.getLong(0))
        }
    }

    /**
     * The system's question whether [items] go to its trash, to be put to the person; null when it knows none of
     * them or will not ask (it says so with an exception of its own). And whether the question covers every one.
     */
    fun trashRequest(items: List<String>): Pair<IntentSender?, Boolean> =
        request(items, inTrash = false) { MediaStore.createTrashRequest(resolver, it, true).intentSender }

    /** The system's question whether what it keeps in its trash at [items] goes back where it was; as [trashRequest]. */
    fun restoreRequest(items: List<String>): Pair<IntentSender?, Boolean> =
        request(items, inTrash = true) { MediaStore.createTrashRequest(resolver, it, false).intentSender }

    /** The system's question whether what it keeps in its trash at [items] is deleted for good; as [trashRequest]. */
    fun deleteRequest(items: List<String>): Pair<IntentSender?, Boolean> =
        request(items, inTrash = true) { MediaStore.createDeleteRequest(resolver, it).intentSender }

    private fun request(items: List<String>, inTrash: Boolean, ask: (List<Uri>) -> IntentSender): Pair<IntentSender?, Boolean> {
        return try {
            val uris = items.mapNotNull { uriOf(it, inTrash) }
            if (uris.isEmpty()) return null to false
            ask(uris) to (uris.size == items.size)
        } catch (e: Exception) {
            Log.w("PhoneLibrary", "The system will not ask about ${items.size} files", e)
            null to false
        }
    }

    private fun rows(): List<Row> {
        val result = ArrayList<Row>()
        val projection = arrayOf(
            MediaStore.MediaColumns.DATA,
            MediaStore.MediaColumns.RELATIVE_PATH,
            MediaStore.MediaColumns.DISPLAY_NAME,
            MediaStore.MediaColumns.SIZE,
            MediaStore.MediaColumns.DATE_TAKEN,
            MediaStore.Files.FileColumns.MEDIA_TYPE,
        )
        val types = "${MediaStore.Files.FileColumns.MEDIA_TYPE_IMAGE}, ${MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO}"
        val selection = "${MediaStore.Files.FileColumns.MEDIA_TYPE} IN ($types) OR LOWER(${MediaStore.MediaColumns.DISPLAY_NAME}) LIKE '%.dng.tiff'"
        resolver.query(collection, projection, selection, null, null)?.use { cursor ->
            while (cursor.moveToNext()) {
                val path = cursor.getString(0) ?: continue
                val folder = groupOf(cursor.getString(1) ?: continue)
                val name = cursor.getString(2) ?: continue
                val kind = MediaKind.fromFile(File(path)) ?: continue
                if (LIBRARY_FOLDERS.any(folder::startsWith)) continue
                result += Row(path, folder, name, kind, cursor.getLong(3), cursor.getLong(4))
            }
        }
        return result
    }

    companion object {
        private const val BATCH = 200
        private const val READERS = 4

        /** The library's own folder as MediaStore names it. */
        const val LIBRARY_FOLDER = "DCIM/${BuildConfig.LIBRARY_FOLDER}/"

        /** The libraries of both builds, the installed app's and the debug one's: neither lists the other's as the phone's. */
        val LIBRARY_FOLDERS = listOf("DCIM/Latent/", "DCIM/Latent Debug/")

        /** The phone's own camera. */
        const val CAMERA_FOLDER = "DCIM/Camera/"

        private val VOLUME_PREFIX = Regex("^/storage/(emulated/\\d+|[^/]+)/")

        /** The name the system gives a file in its trash: the second it goes for good, and the file's own name. */
        private val TRASHED_NAME = Regex("^\\.trashed-(\\d+)-(.+)$", RegexOption.IGNORE_CASE)

        /**
         * The folder of a file by the path, as MediaStore names folders: "DCIM/Camera/" for ".../0/DCIM/Camera/a.jpg".
         * Folders of years and days are counted with the folder they are kept in: see [groupOf].
         */
        fun folderOf(path: String): String {
            val folder = relativePathOf(path).substringBeforeLast('/', "")
            return groupOf(if (folder.isEmpty()) "" else "$folder/")
        }

        /**
         * Where a file is on its storage volume, as MediaStore's relative path and name put it: "DCIM/Camera/a.jpg"
         * for ".../0/DCIM/Camera/a.jpg". The same on every phone and for every user of one.
         */
        fun relativePathOf(path: String): String {
            val internal = Environment.getExternalStorageDirectory().path + "/"
            return if (path.startsWith(internal)) path.removePrefix(internal) else path.replace(VOLUME_PREFIX, "")
        }

        private val DATED = Regex("^\\d{4}(-\\d{2}(-\\d{2})?)?$")

        /**
         * A folder as the person chooses it: one that is sorted into folders of years and days, as a
         * library is, is a single choice, such as "DCIM/CameraManager/" for ".../2026/2026-10-08/".
         */
        fun groupOf(folder: String): String {
            val parts = folder.trimEnd('/').split('/')
            val dated = parts.indexOfFirst { DATED.matches(it) }
            if (dated < 0) return folder
            return parts.take(dated).joinToString("/") { "$it/" }.replace("//", "/")
        }
    }
}
