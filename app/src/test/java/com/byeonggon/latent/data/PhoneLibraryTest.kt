package com.byeonggon.latent.data

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.os.CancellationSignal
import android.os.Environment
import android.provider.MediaStore
import androidx.exifinterface.media.ExifInterface
import com.byeonggon.latent.appContainer
import com.byeonggon.latent.data.db.GeoSource
import com.byeonggon.latent.data.db.MediaKind
import com.byeonggon.latent.data.db.MediaOrigin
import com.byeonggon.latent.enhance.Adjustments
import com.byeonggon.latent.enhance.PhotoEdit
import com.byeonggon.latent.grantLibraryAccess
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowEnvironment
import java.io.File

/** The photos of other apps, listed in the library from where they are, and edited without being touched. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PhoneLibraryTest {
    private val container get() = RuntimeEnvironment.getApplication().appContainer
    private val dao get() = container.database.mediaDao()
    private val application get() = RuntimeEnvironment.getApplication()

    /** A MediaStore with a few rows: answers every query with them, or those whose path was asked for. */
    class FakeMediaStore : ContentProvider() {
        override fun onCreate() = true

        override fun query(uri: Uri, projection: Array<String>?, selection: String?, selectionArgs: Array<String>?, sortOrder: String?): Cursor {
            val columns = projection ?: arrayOf("_id")
            val cursor = MatrixCursor(columns)
            for ((index, row) in rows.withIndex()) {
                // Row: path, relative path, display name, size, date taken, media type.
                if (selection?.contains("_data = ?") == true && row[0] != selectionArgs?.firstOrNull()) continue
                cursor.addRow(columns.map { column ->
                    when (column) {
                        "_data" -> row[0]
                        "relative_path" -> row[1]
                        "_display_name" -> row[2]
                        "_size" -> row[3]
                        "datetaken" -> row[4]
                        "media_type" -> row[5]
                        "_id" -> index + 1L
                        else -> null
                    }
                })
            }
            return cursor
        }

        /** Asked for what is in its trash, which it lists only then, it tells of that and of nothing else. */
        override fun query(uri: Uri, projection: Array<String>?, queryArgs: Bundle?, cancellationSignal: CancellationSignal?): Cursor? {
            if (queryArgs?.getInt(MediaStore.QUERY_ARG_MATCH_TRASHED) != MediaStore.MATCH_ONLY) return super.query(uri, projection, queryArgs, cancellationSignal)
            trashRefused?.let { throw it }
            val columns = projection ?: arrayOf("_id")
            return MatrixCursor(columns).apply { trash.forEach { path -> addRow(columns.map { if (it == "_data") path else null }) } }
        }

        override fun getType(uri: Uri): String? = null
        override fun insert(uri: Uri, values: ContentValues?): Uri? = null
        override fun delete(uri: Uri, selection: String?, selectionArgs: Array<String>?) = 0
        override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<String>?) = 0
    }

    private companion object {
        /** What MediaStore says is on the phone, as path, folder, name, size, date taken and media type; set by each test. */
        val rows = ArrayList<Array<Any?>>()

        /** The paths of what the system keeps in its trash, and what it answers with when it will not say. */
        val trash = ArrayList<String>()
        var trashRefused: Exception? = null
    }

    private lateinit var camera: File
    private lateinit var screenshots: File

    @Before
    fun setUp() {
        ShadowEnvironment.addExternalDir("shared")
        ShadowEnvironment.setExternalStorageState(Environment.MEDIA_MOUNTED)
        grantLibraryAccess()
        trash.clear()
        trashRefused = null
        Robolectric.buildContentProvider(FakeMediaStore::class.java).create("media")
        val storage = Environment.getExternalStorageDirectory()
        camera = File(storage, "DCIM/Camera").apply { mkdirs() }
        screenshots = File(storage, "Pictures/Screenshots").apply { mkdirs() }
    }

    private fun photo(folder: File, name: String, color: Int = 0xFF808080.toInt(), location: Pair<Double, Double>? = null): File =
        File(folder, name).also { file ->
            file.outputStream().use { Bitmap.createBitmap(120, 80, Bitmap.Config.ARGB_8888).apply { eraseColor(color) }.compress(Bitmap.CompressFormat.JPEG, 90, it) }
            if (location != null) ExifInterface(file).apply { setLatLong(location.first, location.second); saveAttributes() }
        }

    private fun list(vararg files: File) {
        rows.clear()
        for (file in files) {
            // The library's folder is where MediaStore says it is, wherever the test's storage puts it.
            val folder = if (file.path.startsWith(container.storage.root.path)) PhoneLibrary.LIBRARY_FOLDER + "2026/2026-10-08/" else PhoneLibrary.folderOf(file.path)
            val type = if (file.extension == "mp4") 3 else 1
            rows += arrayOf(file.path, folder, file.name, file.length(), 5_000L, type)
        }
    }

    @Test
    fun listsTheFoldersWithPhotosAndRawFilesAndLeavesOutTheLibrary() = runBlocking {
        val library = File(container.storage.root, "2026/2026-10-08").apply { mkdirs() }
        list(
            photo(camera, "A.jpg"), photo(camera, "B.jpg"), File(camera, "C.mp4").apply { writeBytes(ByteArray(10)) },
            File(camera, "D.dng").apply { writeBytes(ByteArray(10)) }, File(camera, "E.ARW").apply { writeBytes(ByteArray(10)) },
            photo(screenshots, "S.jpg"), photo(library, "DSC1.JPG"),
        )

        // A phone's DNG counts, like a camera's ARW.
        assertEquals(listOf(PhoneLibrary.Folder("DCIM/Camera/", 5), PhoneLibrary.Folder("Pictures/Screenshots/", 1)), container.phoneLibrary.folders())
    }

    @Test
    fun listsOnlyTheChosenFoldersAndOnlyOnce() = runBlocking {
        val taken = photo(camera, "A.jpg", location = 37.5 to 127.0)
        list(taken, photo(screenshots, "S.jpg"))

        assertEquals(1, container.phoneLibrary.refresh(setOf("DCIM/Camera/")))
        assertEquals(0, container.phoneLibrary.refresh(setOf("DCIM/Camera/")))

        val item = dao.all().single()
        assertEquals(MediaOrigin.PHONE, item.origin)
        assertEquals(MediaKind.PHOTO, item.kind)
        assertEquals(taken.path, item.path)
        // The time MediaStore gives, and the place the file has.
        assertEquals(5_000L, item.capturedAt)
        assertEquals(37.5, item.latitude!!, 1e-4)
    }

    @Test
    fun listsAPhotoWhosePlaceIsOffTheEarthWithoutAPlace() = runBlocking {
        val damaged = photo(camera, "A.jpg", location = 37.5 to 127.0)
        ExifInterface(damaged).apply {
            setAttribute(ExifInterface.TAG_GPS_LATITUDE, "200/1,0/1,0/1")
            saveAttributes()
        }
        list(damaged)

        assertEquals(1, container.phoneLibrary.refresh(setOf("DCIM/Camera/")))

        val item = dao.all().single()
        assertNull(item.latitude)
        assertNull(item.longitude)
        assertEquals(GeoSource.NONE, item.geoSource)
    }

    @Test
    fun forgetsWhatIsGoneAndWhatIsNoLongerChosenUnlessEdited() = runBlocking {
        val kept = photo(camera, "A.jpg")
        val removed = photo(camera, "B.jpg")
        val edited = photo(screenshots, "S.jpg")
        val plain = photo(screenshots, "T.jpg")
        list(kept, removed, edited, plain)
        container.phoneLibrary.refresh(setOf("DCIM/Camera/", "Pictures/Screenshots/"))
        dao.all().single { it.path == edited.path }.let { dao.setEdit(it.id, PhotoEdit(Adjustments(exposure = 1f)).toJson()) }

        removed.delete()
        list(kept, edited, plain)
        container.phoneLibrary.refresh(setOf("DCIM/Camera/"))

        // B is gone from the phone, T is in a folder no longer chosen; S is too, but it was edited.
        assertEquals(setOf(kept.path, edited.path), dao.all().map { it.path }.toSet())
    }

    /** As the system does it: the file stays in its folder under a hidden name that says when it goes for good. */
    private fun File.intoTheSystemsTrash(expires: Long = 1_800_000_000): File {
        val kept = File(parentFile, ".trashed-$expires-$name")
        assertTrue(renameTo(kept))
        rows.removeAll { it[0] == path }
        trash += kept.path
        return kept
    }

    private fun File.outOfTheSystemsTrash(to: File) {
        assertTrue(renameTo(to))
        trash -= path
        list(*(rows.map { File(it[0] as String) } + to).toTypedArray())
    }

    /**
     * A photo of another app that was deleted, here or anywhere, is in the system's trash. It is in the trash here
     * too, with what was done to it, and is not forgotten as a photo that is gone.
     */
    @Test
    fun aPhotoInTheSystemsTrashIsInTheTrashHereWithWhatWasDoneToIt() = runBlocking {
        val photo = photo(camera, "A.jpg")
        val other = photo(camera, "B.jpg")
        list(photo, other)
        container.phoneLibrary.refresh(setOf("DCIM/Camera/"))
        val listed = dao.all().single { it.path == photo.path }
        val edit = PhotoEdit(Adjustments(exposure = 1f)).toJson()
        dao.setEdit(listed.id, edit)
        dao.setRating(listed.id, 4)

        val kept = photo.intoTheSystemsTrash()
        container.phoneLibrary.refresh(setOf("DCIM/Camera/"))

        val entry = dao.byId(listed.id)!!
        assertNotNull(entry.trashedAt)
        assertEquals(photo.path, entry.trashedFrom)
        assertEquals(kept.path, entry.path)
        assertEquals(edit, entry.edit)
        assertEquals(4, entry.rating)
        assertEquals(listOf(listed.id), container.trash.items.first().map { it.id })
        assertNull(dao.all().single { it.path == other.path }.trashedAt)
    }

    @Test
    fun aPhotoBackOutOfTheSystemsTrashIsBackInTheLibraryAsItWas() = runBlocking {
        val photo = photo(camera, "A.jpg")
        list(photo)
        container.phoneLibrary.refresh(setOf("DCIM/Camera/"))
        val listed = dao.all().single()
        val edit = PhotoEdit(Adjustments(exposure = 1f)).toJson()
        dao.setEdit(listed.id, edit)
        val kept = photo.intoTheSystemsTrash()
        container.phoneLibrary.refresh(setOf("DCIM/Camera/"))

        // Put back by the system, at this app's asking or another's.
        kept.outOfTheSystemsTrash(photo)
        assertEquals(0, container.phoneLibrary.refresh(setOf("DCIM/Camera/")))

        val entry = dao.all().single()
        assertEquals(listed.id, entry.id)
        assertEquals(photo.path, entry.path)
        assertNull(entry.trashedAt)
        assertNull(entry.trashedFrom)
        assertEquals(edit, entry.edit)
    }

    @Test
    fun aPhotoTheSystemNoLongerKeepsInItsTrashIsForgotten() = runBlocking {
        val photo = photo(camera, "A.jpg")
        list(photo)
        container.phoneLibrary.refresh(setOf("DCIM/Camera/"))
        val kept = photo.intoTheSystemsTrash()
        container.phoneLibrary.refresh(setOf("DCIM/Camera/"))
        assertEquals(1, dao.all().size)

        // Its days are over, or the trash was emptied in another app.
        assertTrue(kept.delete())
        trash.clear()
        container.phoneLibrary.refresh(setOf("DCIM/Camera/"))

        assertEquals(emptyList<String>(), dao.all().map { it.path })
    }

    /** The system puts off the day a file goes by giving it another name in its trash: the entry follows it there. */
    @Test
    fun followsAFileThatTheSystemRenamesInItsTrash() = runBlocking {
        val photo = photo(camera, "A.jpg")
        list(photo)
        container.phoneLibrary.refresh(setOf("DCIM/Camera/"))
        val kept = photo.intoTheSystemsTrash(expires = 1_800_000_000)
        container.phoneLibrary.refresh(setOf("DCIM/Camera/"))
        val since = dao.all().single().trashedAt

        val later = File(camera, ".trashed-1800600000-A.jpg")
        assertTrue(kept.renameTo(later))
        trash.clear()
        trash += later.path
        container.phoneLibrary.refresh(setOf("DCIM/Camera/"))

        val entry = dao.all().single()
        assertEquals(later.path, entry.path)
        assertEquals(since, entry.trashedAt)
        assertEquals(photo.path, entry.trashedFrom)
    }

    /** A new file may take the name of one in the trash: it is a photo of its own, and stays when the trash is emptied. */
    @Test
    fun aFileThatTakesThePlaceOfOneInTheTrashIsAnotherPhoto() = runBlocking {
        val photo = photo(camera, "A.jpg")
        list(photo)
        container.phoneLibrary.refresh(setOf("DCIM/Camera/"))
        val first = dao.all().single().id
        val kept = photo.intoTheSystemsTrash()
        container.phoneLibrary.refresh(setOf("DCIM/Camera/"))

        list(photo(camera, "A.jpg", color = 0xFF204060.toInt()))
        assertEquals(1, container.phoneLibrary.refresh(setOf("DCIM/Camera/")))

        val (inTrash, inLibrary) = dao.all().partition { it.trashedAt != null }
        assertEquals(listOf(first), inTrash.map { it.id })
        assertEquals(listOf(photo.path), inLibrary.map { it.path })

        // The one in the trash is gone for good: the entry that was its goes, not the one whose file has its old name.
        assertTrue(kept.delete())
        trash.clear()
        container.phoneLibrary.refresh(setOf("DCIM/Camera/"))
        assertEquals(inLibrary.map { it.id }, dao.all().map { it.id })
    }

    /** Deleted twice under one name, the two are told apart by where each is kept in the trash. */
    @Test
    fun twoFilesOfOneNameInTheTrashAreTwoPhotosThere() = runBlocking {
        val photo = photo(camera, "A.jpg")
        list(photo)
        container.phoneLibrary.refresh(setOf("DCIM/Camera/"))
        val firstKept = photo.intoTheSystemsTrash(expires = 1_800_000_000)
        container.phoneLibrary.refresh(setOf("DCIM/Camera/"))
        list(photo(camera, "A.jpg", color = 0xFF204060.toInt()))
        container.phoneLibrary.refresh(setOf("DCIM/Camera/"))
        val secondKept = photo.intoTheSystemsTrash(expires = 1_800_000_500)
        container.phoneLibrary.refresh(setOf("DCIM/Camera/"))

        assertEquals(setOf(firstKept.path, secondKept.path), dao.all().map { it.path }.toSet())
        assertTrue(dao.all().all { it.trashedAt != null && it.trashedFrom == photo.path })

        // The first comes back: it is the first entry that is in the library again.
        val first = dao.all().single { it.path == firstKept.path }.id
        firstKept.outOfTheSystemsTrash(photo)
        container.phoneLibrary.refresh(setOf("DCIM/Camera/"))
        assertEquals(listOf(first), dao.all().filter { it.trashedAt == null }.map { it.id })
        assertEquals(listOf(secondKept.path), dao.all().filter { it.trashedAt != null }.map { it.path })
    }

    /** Where the system will not say what its trash holds, nothing is taken for gone from it or back from it. */
    @Test
    fun whatIsInTheTrashStaysThereWhileTheSystemWillNotSayWhatItKeeps() = runBlocking {
        val photo = photo(camera, "A.jpg")
        list(photo)
        container.phoneLibrary.refresh(setOf("DCIM/Camera/"))
        val kept = photo.intoTheSystemsTrash()
        container.phoneLibrary.refresh(setOf("DCIM/Camera/"))

        trashRefused = SecurityException("not this caller's to see")
        container.phoneLibrary.refresh(setOf("DCIM/Camera/"))

        val entry = dao.all().single()
        assertEquals(kept.path, entry.path)
        assertNotNull(entry.trashedAt)
    }

    /** As in the library: what lay in a folder no longer chosen is forgotten, unless it was edited. */
    @Test
    fun forgetsWhatIsInTheTrashFromAFolderNoLongerChosenUnlessEdited() = runBlocking {
        val edited = photo(screenshots, "S.jpg")
        val plain = photo(screenshots, "T.jpg")
        list(edited, plain)
        container.phoneLibrary.refresh(setOf("Pictures/Screenshots/"))
        dao.all().single { it.path == edited.path }.let { dao.setEdit(it.id, PhotoEdit(Adjustments(exposure = 1f)).toJson()) }
        edited.intoTheSystemsTrash()
        plain.intoTheSystemsTrash()
        container.phoneLibrary.refresh(setOf("Pictures/Screenshots/"))
        assertEquals(2, dao.all().count { it.trashedAt != null })

        container.phoneLibrary.refresh(setOf("DCIM/Camera/"))

        assertEquals(listOf(edited.path), dao.all().map { it.trashedFrom })
    }

    /** A card in a reader is out more often than in: its photos are away then, not deleted, and keep what was done to them. */
    @Test
    fun keepsWhatIsOnACardThatIsOutForNow() = runBlocking {
        val volume = File(Environment.getExternalStorageDirectory().parentFile, "1234-5678")
        val card = File(volume, "DCIM/100MSDCF").apply { mkdirs() }
        val edited = photo(card, "C.jpg")
        val plain = photo(card, "D.jpg")
        val onPhone = photo(camera, "A.jpg")
        // The card's folder as the app names it here; on a phone the volume's part of the path is left out of it.
        val chosen = setOf(PhoneLibrary.folderOf(edited.path), "DCIM/Camera/")
        list(edited, plain, onPhone)
        container.phoneLibrary.refresh(chosen)
        val edit = PhotoEdit(Adjustments(exposure = 1f)).toJson()
        dao.all().single { it.path == edited.path }.let { dao.setEdit(it.id, edit) }

        // Pulled out: the files are not there, and the system lists and knows the card no more.
        edited.delete()
        plain.delete()
        ShadowEnvironment.setExternalStorageState(volume, Environment.MEDIA_UNKNOWN)
        list(onPhone)
        container.phoneLibrary.refresh(chosen)

        assertEquals(setOf(edited.path, plain.path, onPhone.path), dao.all().map { it.path }.toSet())
        assertEquals(edit, dao.all().single { it.path == edited.path }.edit)

        // Back in with one photo deleted from it meanwhile: that one is gone now.
        photo(card, "C.jpg")
        ShadowEnvironment.setExternalStorageState(volume, Environment.MEDIA_MOUNTED)
        list(edited, onPhone)
        container.phoneLibrary.refresh(chosen)
        assertEquals(setOf(edited.path, onPhone.path), dao.all().map { it.path }.toSet())
    }

    /**
     * A card that never comes back (formatted in the camera, it is another card to the phone) would leave its photos
     * listed for good: its folder taken out of the chosen ones is the way to be rid of them, edited or not.
     */
    @Test
    fun forgetsWhatIsOnACardThatIsOutOnceItsFolderIsNoLongerChosen() = runBlocking {
        val volume = File(Environment.getExternalStorageDirectory().parentFile, "1234-5678")
        val card = File(volume, "DCIM/100MSDCF").apply { mkdirs() }
        val edited = photo(card, "C.jpg")
        val plain = photo(card, "D.jpg")
        val chosen = setOf(PhoneLibrary.folderOf(edited.path))
        list(edited, plain)
        container.phoneLibrary.refresh(chosen)
        dao.all().single { it.path == edited.path }.let { dao.setEdit(it.id, PhotoEdit(Adjustments(exposure = 1f)).toJson()) }
        edited.delete()
        plain.delete()
        ShadowEnvironment.setExternalStorageState(volume, Environment.MEDIA_UNKNOWN)
        list()

        container.phoneLibrary.refresh(setOf("DCIM/Camera/"))

        assertEquals(emptyList<String>(), dao.all().map { it.path })
    }

    @Test
    fun keepsAnEditAsSettingsAndNeverChangesThePhoto() = runBlocking {
        val original = photo(camera, "A.jpg", color = 0xFF606060.toInt())
        val bytes = original.readBytes()
        list(original)
        container.phoneLibrary.refresh(setOf("DCIM/Camera/"))
        val item = dao.all().single()
        val edits = container.libraryEdits

        edits.apply(item, PhotoEdit(Adjustments(exposure = 1f)))

        val stored = dao.byId(item.id)!!
        assertTrue(edits.isEdited(stored))
        assertEquals(1f, edits.editOf(stored)!!.adjustments.exposure, 0f)
        assertArrayEquals(bytes, original.readBytes())
        assertEquals(original.length(), stored.sizeBytes)

        // An edit that changes nothing is none.
        edits.apply(stored, PhotoEdit())
        assertNull(dao.byId(item.id)!!.edit)
        assertArrayEquals(bytes, original.readBytes())
    }

    @Test
    fun sharesAndSavesCopiesWithTheEditAppliedAndTheOriginalUntouched() = runBlocking {
        val original = photo(camera, "A.jpg", color = 0xFF404040.toInt(), location = 37.5 to 127.0)
        val bytes = original.readBytes()
        list(original)
        container.phoneLibrary.refresh(setOf("DCIM/Camera/"))
        val edits = container.libraryEdits
        edits.apply(dao.all().single(), PhotoEdit(Adjustments(exposure = 2f)))
        val item = dao.all().single()

        val shared = edits.shareCopy(item, longSide = null)
        assertTrue(shared.path != original.path)
        val brightness = { file: File -> android.graphics.BitmapFactory.decodeFile(file.path).getPixel(5, 5) and 0xFF }
        assertTrue("edited ${brightness(shared)} against ${brightness(original)}", brightness(shared) > brightness(original) + 20)

        val copy = edits.saveCopy(item)
        assertTrue(copy.path.startsWith(container.storage.root.path))
        val inLibrary = dao.all().single { it.path == copy.path }
        assertEquals(MediaOrigin.LIBRARY, inLibrary.origin)
        assertNull(inLibrary.edit)
        assertNotNull(ExifInterface(copy).latLong)
        assertArrayEquals(bytes, original.readBytes())
    }

    @Test
    fun placesAPhoneFileInTheFolderItIsIn() {
        val storage = Environment.getExternalStorageDirectory()
        assertEquals("DCIM/Camera/", PhoneLibrary.folderOf(File(storage, "DCIM/Camera/a.jpg").path))
        assertEquals("DCIM/Camera/", PhoneLibrary.folderOf("/storage/1234-ABCD/DCIM/Camera/a.jpg"))
        assertEquals("Pictures/", PhoneLibrary.folderOf("/storage/emulated/0/Pictures/a.jpg"))
        // A folder sorted into years and days counts as the one it is kept in.
        assertEquals("DCIM/CameraManager/", PhoneLibrary.folderOf("/storage/emulated/0/DCIM/CameraManager/2026/2026-10-08/a.jpg"))
        assertEquals("DCIM/CameraManager/", PhoneLibrary.groupOf("DCIM/CameraManager/2026/2026-10-08/"))
        assertEquals("Download/", PhoneLibrary.groupOf("Download/2025-11-02/"))
        assertEquals("Pictures/Trip 2024/", PhoneLibrary.groupOf("Pictures/Trip 2024/"))
    }
}
