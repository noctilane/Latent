package com.byeonggon.latent.data

import com.byeonggon.latent.grantLibraryAccess
import android.content.Context
import java.time.OffsetDateTime
import com.byeonggon.latent.raw.SyntheticArw
import com.byeonggon.latent.raw.SyntheticDng
import com.byeonggon.latent.enhance.PhotoEdit
import androidx.exifinterface.media.ExifInterface
import android.graphics.Bitmap
import android.os.Environment
import androidx.room.Room
import com.byeonggon.latent.data.db.AppDatabase
import com.byeonggon.latent.data.db.GeoSource
import com.byeonggon.latent.data.db.MediaItemEntity
import com.byeonggon.latent.data.db.MediaKind
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.withLock
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowEnvironment
import java.io.File
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class LibraryIndexTest {
    private val context: Context = RuntimeEnvironment.getApplication()
    private lateinit var database: AppDatabase
    private lateinit var storage: LibraryStorage
    private lateinit var index: LibraryIndex

    @Before
    fun setUp() {
        ShadowEnvironment.addExternalDir("shared")
        grantLibraryAccess()
        ShadowEnvironment.setExternalStorageState(Environment.MEDIA_MOUNTED)
        database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        storage = LibraryStorage(context)
        index = LibraryIndex(storage, database)
    }

    @After
    fun tearDown() {
        database.close()
        storage.root.deleteRecursively()
    }

    private companion object {
        /** Long enough for a check that does not wait to have finished. */
        const val WAIT_MS = 300L
    }

    private suspend fun addToLibrary(name: String, onDisk: Boolean, edited: Boolean): File {
        val file = File(storage.root, "2026/2026-10-08/$name")
        file.parentFile!!.mkdirs()
        if (onDisk) file.writeText("edited picture")
        if (edited) storage.originalOf(file).apply { parentFile!!.mkdirs() }.writeText("original picture")
        database.mediaDao().insert(
            MediaItemEntity(path = file.path, fileName = name, kind = MediaKind.PHOTO, sizeBytes = 14, capturedAt = 1, importedAt = 2),
        )
        return file
    }

    @Test
    fun keepsOriginalsOutOfSightUnderTheSamePath() {
        val original = storage.originalOf(File(storage.root, "2026/2026-10-08/DSC00001.JPG"))

        assertEquals(File(storage.root, ".originals/2026/2026-10-08/DSC00001.JPG"), original)
    }

    @Test
    fun forgetsPhotosDeletedElsewhereTogetherWithTheirHiddenOriginals() = runBlocking {
        val deleted = addToLibrary("DSC00001.JPG", onDisk = false, edited = true)
        val kept = addToLibrary("DSC00002.JPG", onDisk = true, edited = true)

        index.forgetMissingFiles()

        assertEquals(listOf("DSC00002.JPG"), database.mediaDao().all().map { it.fileName })
        assertFalse(storage.originalOf(deleted).exists())
        assertTrue(storage.originalOf(kept).exists())
    }

    /**
     * A save the app did not live to finish, between keeping the original and putting the edited picture in its place:
     * no photo where the entry says, and the original the photo's only whole copy. It is no photo deleted elsewhere.
     */
    @Test
    fun aSaveCutShortGetsItsOriginalBackInsteadOfLosingIt() = runBlocking {
        val photo = addToLibrary("DSC00003.JPG", onDisk = false, edited = true)
        val unfinished = File(photo.parentFile, ".DSC00003-edited.JPG").apply { writeText("edited picture") }
        val id = database.mediaDao().all().single().id
        database.mediaDao().setEdit(id, PhotoEdit().toJson())

        index.forgetMissingFiles()

        assertEquals("original picture", photo.readText())
        assertFalse(unfinished.exists())
        assertFalse(storage.originalOf(photo).exists())
        val entry = database.mediaDao().byId(id)!!
        assertEquals(null, entry.edit)
        assertEquals(photo.length(), entry.sizeBytes)
    }

    /**
     * A photo the app did not live to finish throwing away is in the trash, with its original still kept and its entry
     * still saying it is in the library: nothing of it is forgotten, and the trash finishes the move.
     */
    @Test
    fun aPhotoOnItsWayToTheTrashIsTakenThereWithItsOriginal() = runBlocking {
        val photo = addToLibrary("DSC00004.JPG", onDisk = false, edited = true)
        val id = database.mediaDao().all().single().id
        database.mediaDao().setEdit(id, PhotoEdit().toJson())
        val kept = File(storage.trashRoot, "$id/DSC00004.JPG").apply { parentFile!!.mkdirs() }
        kept.writeText("edited picture")
        val place = File(photo.parentFile, "DSC00004.xmp").apply { writeText("<x/>") }

        index.forgetMissingFiles()

        assertEquals("original picture", storage.originalOf(photo).readText())
        assertEquals(photo.path, database.mediaDao().byId(id)!!.path)

        val trash = Trash(storage, database.mediaDao())
        // Not a photo found there without an entry: the one whose entry it is.
        assertEquals(0, trash.rediscover())
        val entry = database.mediaDao().byId(id)!!
        assertEquals(kept.path, entry.path)
        assertEquals(photo.path, entry.trashedFrom)
        assertEquals(PhotoEdit().toJson(), entry.edit)
        assertEquals("original picture", File(kept.parentFile, "original-DSC00004.JPG").readText())
        assertEquals("<x/>", File(kept.parentFile, "DSC00004.xmp").readText())
        assertFalse(place.exists())
        assertEquals(listOf(id), database.mediaDao().all().map { it.id })

        // Put back, it is the photo with its original again.
        trash.restore(listOf(entry))
        assertEquals("edited picture", photo.readText())
        assertEquals("original picture", storage.originalOf(photo).readText())
    }

    /**
     * What belongs to the photo may be unable to follow it (here: "original-" before a long name is a name no file can
     * have). The photo then goes back to its place, as when throwing it away fails: left in the trash under an entry
     * that says the library, it would be a photo without a picture there for good.
     */
    @Test
    fun aPhotoOnItsWayToTheTrashGoesBackWhenItsOriginalCannotFollow() = runBlocking {
        val name = "A".repeat(246) + ".JPG"
        val photo = addToLibrary(name, onDisk = false, edited = true)
        val id = database.mediaDao().all().single().id
        val kept = File(storage.trashRoot, "$id/$name").apply { parentFile!!.mkdirs() }
        kept.writeText("edited picture")
        val before = database.mediaDao().byId(id)

        index.forgetMissingFiles()
        assertEquals(0, Trash(storage, database.mediaDao()).rediscover())

        assertEquals(before, database.mediaDao().byId(id))
        assertEquals("edited picture", photo.readText())
        assertEquals("original picture", storage.originalOf(photo).readText())
        assertFalse(kept.parentFile!!.exists())
        // And it is a photo of the library like any other at the next look.
        index.forgetMissingFiles()
        assertEquals(listOf(id), database.mediaDao().all().map { it.id })
    }

    /**
     * The same of a photo whose own name begins as a kept original's does in the trash: it is found there by the
     * entry's name, where a file of such a name is otherwise never taken for a photo.
     */
    @Test
    fun aPhotoOnItsWayToTheTrashIsTakenThereThoughItIsNamedAsAnOriginalIs() = runBlocking {
        val photo = addToLibrary("original-DSC00004.JPG", onDisk = false, edited = true)
        val id = database.mediaDao().all().single().id
        val kept = File(storage.trashRoot, "$id/original-DSC00004.JPG").apply { parentFile!!.mkdirs() }
        kept.writeText("edited picture")

        index.forgetMissingFiles()
        assertEquals(0, Trash(storage, database.mediaDao()).rediscover())

        val entry = database.mediaDao().byId(id)!!
        assertEquals(kept.path, entry.path)
        assertEquals(photo.path, entry.trashedFrom)
        assertEquals("original picture", File(kept.parentFile, "original-original-DSC00004.JPG").readText())
    }

    /**
     * What had already followed the photo into the trash before the app was gone comes back with it, when the move
     * cannot be finished: left there without the photo, nothing would look for it again.
     */
    @Test
    fun whatHadFollowedAPhotoToTheTrashComesBackWithItWhenTheMoveCannotBeFinished() = runBlocking {
        val name = "B".repeat(246)
        val photo = addToLibrary("$name.JPG", onDisk = false, edited = true)
        val id = database.mediaDao().all().single().id
        val kept = File(storage.trashRoot, "$id/$name.JPG").apply { parentFile!!.mkdirs() }
        kept.writeText("edited picture")
        // The sidecar had gone along; the original is the one that cannot ("original-" before so long a name).
        File(kept.parentFile, "$name.xmp").writeText("<x/>")

        index.forgetMissingFiles()
        assertEquals(0, Trash(storage, database.mediaDao()).rediscover())

        assertEquals("edited picture", photo.readText())
        assertEquals("<x/>", File(photo.parentFile, "$name.xmp").readText())
        assertEquals("original picture", storage.originalOf(photo).readText())
        assertFalse(kept.parentFile!!.exists())
    }

    /** A folder of the trash that an entry speaks of holds that entry's photo, whatever its number and the name in it. */
    @Test
    fun aPhotoDeletedElsewhereIsForgottenThoughAnotherOfItsNameIsInTheTrash() = runBlocking {
        val deleted = addToLibrary("DSC00005.JPG", onDisk = false, edited = true)
        val id = database.mediaDao().all().single().id
        val others = File(storage.trashRoot, "$id/DSC00005.JPG").apply { parentFile!!.mkdirs() }
        others.writeText("another installation's")
        database.mediaDao().insert(
            MediaItemEntity(path = others.path, fileName = others.name, kind = MediaKind.PHOTO, sizeBytes = 1, capturedAt = 1, importedAt = 2, trashedAt = 5, trashedFrom = deleted.path),
        )

        index.forgetMissingFiles()

        assertEquals(listOf(others.path), database.mediaDao().all().map { it.path })
        assertFalse(storage.originalOf(deleted).exists())
        assertEquals("another installation's", others.readText())
    }

    @Test
    fun takesInFilesPutInItsFolderFromElsewhere() = runBlocking {
        val folder = File(storage.root, "2026/2026-10-09").apply { mkdirs() }
        val photo = File(folder, "DSC01543.JPG")
        photo.outputStream().use { Bitmap.createBitmap(48, 32, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.JPEG, 90, it) }
        ExifInterface(photo).apply {
            setAttribute(ExifInterface.TAG_DATETIME_ORIGINAL, "2026:10:09 15:42:00")
            setAttribute(ExifInterface.TAG_OFFSET_TIME_ORIGINAL, "+09:00")
            setLatLong(37.55, 126.92)
            saveAttributes()
        }
        File(folder, "DSC01543.ARW").writeBytes(SyntheticArw.file(red = 600, green = 900, blue = 700))
        val edited = File(folder, "DSC01544.JPG").apply { writeText("edited picture") }
        storage.originalOf(edited).apply { parentFile!!.mkdirs() }.writeText("original picture")
        // Not photos of the library: a sidecar, and a half-written edit.
        File(folder, "DSC01543.xmp").writeText("<x/>")
        File(folder, ".DSC01545-edited.JPG").writeText("partial")
        addToLibrary("DSC00002.JPG", onDisk = true, edited = false)

        assertEquals(3, index.adoptUnknownFiles())

        val byName = database.mediaDao().all().associateBy { it.fileName }
        assertEquals(setOf("DSC00002.JPG", "DSC01543.JPG", "DSC01543.ARW", "DSC01544.JPG"), byName.keys)
        val adopted = byName.getValue("DSC01543.JPG")
        assertEquals(OffsetDateTime.parse("2026-10-09T15:42:00+09:00").toInstant().toEpochMilli(), adopted.capturedAt)
        assertEquals(37.55, adopted.latitude!!, 1e-4)
        // The raw file was shot with the JPEG, at the same place.
        assertEquals(37.55, byName.getValue("DSC01543.ARW").latitude!!, 1e-4)
        assertEquals(MediaKind.RAW, byName.getValue("DSC01543.ARW").kind)
        // An edited photo can be put back to its original, though how it was edited is not known.
        assertEquals(PhotoEdit().toJson(), byName.getValue("DSC01544.JPG").edit)
        assertEquals(null, adopted.edit)

        assertEquals(0, index.adoptUnknownFiles())
    }

    @Test
    fun aPixelsRawFileTakesThePlaceOfItsCoverJpeg() = runBlocking {
        val folder = File(storage.root, "2026/2026-10-21").apply { mkdirs() }
        val cover = File(folder, "PXL_20261021_101500123.RAW-01.COVER.jpg")
        cover.outputStream().use { Bitmap.createBitmap(48, 32, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.JPEG, 90, it) }
        ExifInterface(cover).apply {
            setLatLong(37.55, 126.92)
            saveAttributes()
        }
        File(folder, "PXL_20261021_101500123.RAW-02.ORIGINAL.dng").writeBytes(SyntheticDng.file(200, 400, 300))

        assertEquals(2, index.adoptUnknownFiles())

        val raw = database.mediaDao().all().single { it.kind == MediaKind.RAW }
        assertEquals(37.55, raw.latitude!!, 1e-4)
    }

    @Test
    fun aRawFileWithAGpsBlockOfItsOwnThatIsDamagedIsNotGivenItsCoverJpegsPlace() = runBlocking {
        val folder = File(storage.root, "2026/2026-10-21").apply { mkdirs() }
        val cover = File(folder, "PXL_20261021_101500123.RAW-01.COVER.jpg")
        cover.outputStream().use { Bitmap.createBitmap(48, 32, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.JPEG, 90, it) }
        ExifInterface(cover).apply {
            setLatLong(37.55, 126.92)
            saveAttributes()
        }
        // A picture stands in for the raw file: what is read is its Exif, whatever the name says it is.
        val original = File(folder, "PXL_20261021_101500123.RAW-02.ORIGINAL.dng")
        original.outputStream().use { Bitmap.createBitmap(48, 32, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.JPEG, 90, it) }
        ExifInterface(original).apply {
            setAttribute(ExifInterface.TAG_GPS_LATITUDE, "200/1,0/1,0/1")
            setAttribute(ExifInterface.TAG_GPS_LATITUDE_REF, "N")
            setAttribute(ExifInterface.TAG_GPS_LONGITUDE, "127/1,0/1,0/1")
            setAttribute(ExifInterface.TAG_GPS_LONGITUDE_REF, "E")
            saveAttributes()
        }

        assertEquals(2, index.adoptUnknownFiles())

        val items = database.mediaDao().all()
        assertEquals(37.55, items.single { it.kind == MediaKind.PHOTO }.latitude!!, 1e-4)
        val raw = items.single { it.kind == MediaKind.RAW }
        assertEquals(null, raw.latitude)
        assertEquals(GeoSource.NONE, raw.geoSource)
    }

    @Test
    fun leavesAPhotoAloneWhileItIsBeingMoved() = runBlocking {
        // Saving an edit, or putting a photo in the trash, moves it aside for a moment before its entry says where it is.
        val moment = addToLibrary("DSC00004.JPG", onDisk = false, edited = true)

        val check = storage.moving.withLock {
            launch { index.forgetMissingFiles() }.also {
                delay(WAIT_MS)
                assertTrue("The check waits for the move to finish", it.isActive)
                moment.writeText("edited picture")
            }
        }
        check.join()

        assertEquals(listOf("DSC00004.JPG"), database.mediaDao().all().map { it.fileName })
        assertTrue(storage.originalOf(moment).exists())
    }

    @Test
    fun takesNoPhotoInTwiceThatIsBeingPutBackFromTheTrash() = runBlocking {
        val photo = addToLibrary("DSC00005.JPG", onDisk = false, edited = false)
        val id = database.mediaDao().all().single().id
        val trashed = File(storage.root, ".trash/$id/${photo.name}").apply { parentFile!!.mkdirs() }
        database.mediaDao().setPlace(id, trashed.path, 3, photo.path)

        // The photo is back in its place a moment before its entry says so.
        val adopting = storage.moving.withLock {
            photo.writeText("photo")
            async { index.adoptUnknownFiles() }.also {
                delay(WAIT_MS)
                assertTrue("Taking files in waits for the photo to be put back", it.isActive)
                database.mediaDao().setPlace(id, photo.path, null, null)
            }
        }

        assertEquals(0, adopting.await())
        assertEquals(listOf(id), database.mediaDao().all().map { it.id })
    }

    @Test
    fun touchesNothingWhileSharedStorageIsUnavailable() = runBlocking {
        val unreachable = addToLibrary("DSC00003.JPG", onDisk = false, edited = true)
        ShadowEnvironment.setExternalStorageState(Environment.MEDIA_UNMOUNTED)

        index.forgetMissingFiles()

        assertEquals(1, database.mediaDao().all().size)
        assertTrue(storage.originalOf(unreachable).exists())
    }

    private fun photoShotAt(name: String, wallClock: String, offset: String? = null): File {
        val photo = File(storage.root, "2026/2026-10-09/$name").apply { parentFile!!.mkdirs() }
        photo.outputStream().use { Bitmap.createBitmap(48, 32, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.JPEG, 90, it) }
        ExifInterface(photo).apply {
            setAttribute(ExifInterface.TAG_DATETIME_ORIGINAL, wallClock)
            if (offset != null) setAttribute(ExifInterface.TAG_OFFSET_TIME_ORIGINAL, offset)
            saveAttributes()
        }
        return photo
    }

    @Test
    fun readsATimeWithoutAZoneInTheCamerasZone() = runBlocking {
        val seoul = ZoneId.of("Asia/Seoul")
        val abroad = LibraryIndex(storage, database, cameraZone = { seoul })
        photoShotAt("DSC02001.JPG", "2026:10:09 15:42:00")
        photoShotAt("DSC02002.JPG", "2026:10:09 15:42:00", offset = "+02:00")

        abroad.adoptUnknownFiles()

        val byName = database.mediaDao().all().associateBy { it.fileName }
        assertEquals(OffsetDateTime.parse("2026-10-09T15:42:00+09:00").toInstant().toEpochMilli(), byName.getValue("DSC02001.JPG").capturedAt)
        // A photo that says its own zone is not second-guessed.
        assertEquals(OffsetDateTime.parse("2026-10-09T15:42:00+02:00").toInstant().toEpochMilli(), byName.getValue("DSC02002.JPG").capturedAt)
    }

    @Test
    fun readsTheTimesOfPhotosAlreadyInTheLibraryAgainAndCountsTheOnesThatChanged() = runBlocking {
        photoShotAt("DSC02003.JPG", "2026:10:09 15:42:00")
        photoShotAt("DSC02004.JPG", "2026:10:09 15:42:00", offset = "+09:00")
        // Read in the zone of the phone, wherever that is, as an earlier version did.
        LibraryIndex(storage, database, cameraZone = { ZoneId.of("Europe/Paris") }).adoptUnknownFiles()
        val parisAssumed = database.mediaDao().all().associateBy { it.fileName }.getValue("DSC02003.JPG").capturedAt

        val changed = index.rereadCaptureTimes(ZoneId.of("Asia/Seoul"))

        val byName = database.mediaDao().all().associateBy { it.fileName }
        val seoul = OffsetDateTime.parse("2026-10-09T15:42:00+09:00").toInstant().toEpochMilli()
        assertEquals(seoul, byName.getValue("DSC02003.JPG").capturedAt)
        assertEquals(seoul, byName.getValue("DSC02004.JPG").capturedAt)
        assertTrue(parisAssumed != seoul)
        assertEquals(1, changed)
        assertEquals(0, index.rereadCaptureTimes(ZoneId.of("Asia/Seoul")))
    }
}
