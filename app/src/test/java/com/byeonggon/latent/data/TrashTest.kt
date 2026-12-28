package com.byeonggon.latent.data

import com.byeonggon.latent.grantLibraryAccess
import android.os.Environment
import com.byeonggon.latent.appContainer
import com.byeonggon.latent.data.db.MediaItemEntity
import com.byeonggon.latent.data.db.MediaKind
import com.byeonggon.latent.data.db.MediaOrigin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowEnvironment
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class TrashTest {
    private val container get() = RuntimeEnvironment.getApplication().appContainer
    private val mediaDao get() = container.database.mediaDao()
    private val trash get() = container.trash
    private lateinit var folder: File
    private lateinit var raw: File
    private lateinit var sidecar: File
    private var rawId = 0L

    @Before
    fun writeLibrary() {
        ShadowEnvironment.addExternalDir("shared")
        grantLibraryAccess()
        ShadowEnvironment.setExternalStorageState(Environment.MEDIA_MOUNTED)
        folder = File(container.storage.root, "2026/2026-10-08").apply { mkdirs() }
        raw = File(folder, "DSC00002.ARW").apply { writeText("raw") }
        sidecar = File(folder, "DSC00002.xmp").apply { writeText("<x/>") }
        rawId = runBlocking {
            mediaDao.insert(MediaItemEntity(path = raw.path, fileName = raw.name, kind = MediaKind.RAW, sizeBytes = 3, capturedAt = 1, importedAt = 1))
        }
    }

    private fun item() = runBlocking { mediaDao.byId(rawId)!! }

    @Test
    fun takesAPhotoOutOfTheLibraryWithWhatBelongsToIt() {
        runBlocking { trash.throwAway(listOf(item())) }

        assertFalse(raw.exists())
        assertFalse(sidecar.exists())
        val kept = File(item().path)
        assertEquals("raw", kept.readText())
        assertTrue(File(kept.parentFile, "DSC00002.xmp").exists())
        assertEquals(emptyList<MediaItemEntity>(), runBlocking { mediaDao.observeAll().first() })
        assertEquals(listOf(rawId), runBlocking { trash.items.first() }.map { it.id })
        // Gallery apps keep out of folders whose names start with a dot.
        assertTrue(kept.path.contains("/.trash/"))
    }

    @Test
    fun putsAPhotoBackWhereItWas() {
        runBlocking { trash.throwAway(listOf(item())) }

        runBlocking { trash.restore(listOf(item())) }

        assertEquals(raw.path, item().path)
        assertNull(item().trashedAt)
        assertEquals("raw", raw.readText())
        assertTrue(sidecar.exists())
        assertEquals(listOf(rawId), runBlocking { mediaDao.observeAll().first() }.map { it.id })
    }

    @Test
    fun putsAPhotoBesideItsOldPlaceIfThatIsTaken() {
        runBlocking { trash.throwAway(listOf(item())) }
        raw.writeText("another")

        runBlocking { trash.restore(listOf(item())) }

        assertEquals("DSC00002_1.ARW", File(item().path).name)
        assertEquals("another", raw.readText())
    }

    /**
     * A file's name is at most 255 bytes long, so "original-" before a long one is a name the trash cannot give: the
     * original cannot go along, after the photo and what says where it was taken have gone.
     */
    @Test
    fun aPhotoWhoseOriginalCannotGoAlongIsPutBackWithWhatBelongsToIt() {
        val name = "A".repeat(246)
        val photo = File(folder, "$name.JPG").apply { writeText("edited") }
        val place = File(folder, "$name.xmp").apply { writeText("<y/>") }
        val original = container.storage.originalOf(photo).apply { parentFile!!.mkdirs(); writeText("original") }
        val id = runBlocking {
            mediaDao.insert(MediaItemEntity(path = photo.path, fileName = photo.name, kind = MediaKind.PHOTO, sizeBytes = 6, capturedAt = 1, importedAt = 1))
        }
        val before = runBlocking { mediaDao.byId(id)!! }

        assertThrows(IOException::class.java) { runBlocking { trash.throwAway(listOf(before)) } }

        assertEquals(before, runBlocking { mediaDao.byId(id) })
        assertEquals("edited", photo.readText())
        assertEquals("<y/>", place.readText())
        assertEquals("original", original.readText())
        // Nothing of it stays in the trash, to be found there later as a photo thrown away.
        assertFalse(File(container.storage.root, ".trash/$id").exists())
        assertEquals(0, runBlocking { trash.rediscover() })
    }

    /** All three have moved when the entry cannot be written: each goes back, the original under its own name again. */
    @Test
    fun aPhotoWhoseEntryCannotBeWrittenIsPutBackWithItsOriginal() {
        val photo = File(folder, "DSC00009.JPG").apply { writeText("edited") }
        val place = File(folder, "DSC00009.xmp").apply { writeText("<y/>") }
        val original = container.storage.originalOf(photo).apply { parentFile!!.mkdirs(); writeText("original") }
        val id = runBlocking {
            mediaDao.insert(MediaItemEntity(path = photo.path, fileName = photo.name, kind = MediaKind.PHOTO, sizeBytes = 6, capturedAt = 1, importedAt = 1))
        }
        val before = runBlocking { mediaDao.byId(id)!! }
        val trash = trash
        container.database.close()

        assertThrows(Exception::class.java) { runBlocking { trash.throwAway(listOf(before)) } }

        assertEquals("edited", photo.readText())
        assertEquals("<y/>", place.readText())
        assertEquals("original", original.readText())
        assertEquals(listOf(original.name), original.parentFile!!.list()!!.toList())
        assertFalse(File(container.storage.root, ".trash/$id").exists())
    }

    @Test
    fun keepsAnEditedJpegsOriginalWithIt() {
        val photo = File(folder, "DSC00001.JPG").apply { writeText("edited") }
        val original = container.storage.originalOf(photo).apply { parentFile!!.mkdirs(); writeText("original") }
        val id = runBlocking {
            mediaDao.insert(MediaItemEntity(path = photo.path, fileName = photo.name, kind = MediaKind.PHOTO, sizeBytes = 6, capturedAt = 1, importedAt = 1))
        }

        runBlocking { trash.throwAway(listOf(mediaDao.byId(id)!!)) }
        assertFalse(original.exists())
        runBlocking { trash.restore(listOf(mediaDao.byId(id)!!)) }

        assertEquals("original", original.readText())
        assertEquals("edited", photo.readText())
    }

    @Test
    fun deletesForGoodOnlyWhatIsInTheTrash() {
        runBlocking { trash.deleteForever(listOf(item())) }
        assertTrue(raw.exists())

        runBlocking { trash.throwAway(listOf(item())) }
        val kept = File(item().path)
        runBlocking { trash.deleteForever(listOf(item())) }

        assertFalse(kept.exists())
        assertNull(runBlocking { mediaDao.byId(rawId) })
    }

    @Test
    fun emptiesItselfOfWhatHasBeenThereForAMonth() {
        runBlocking { trash.throwAway(listOf(item())) }
        val now = System.currentTimeMillis()

        runBlocking { trash.emptyExpired(now + TimeUnit.DAYS.toMillis(29)) }
        assertEquals(1, runBlocking { trash.items.first() }.size)
        runBlocking { trash.emptyExpired(now + TimeUnit.DAYS.toMillis(31)) }
        assertEquals(0, runBlocking { trash.items.first() }.size)
    }

    @Test
    fun keepsPhotosForAsManyDaysAsItIsTold() {
        runBlocking { trash.throwAway(listOf(item())) }
        val now = System.currentTimeMillis()

        runBlocking { trash.emptyExpired(now + TimeUnit.DAYS.toMillis(6), keptDays = 7) }
        assertEquals(1, runBlocking { trash.items.first() }.size)
        runBlocking { trash.emptyExpired(now + TimeUnit.DAYS.toMillis(8), keptDays = 7) }
        assertEquals(0, runBlocking { trash.items.first() }.size)
    }

    /**
     * A photo of another app in the trash is in the system's trash, among that app's other photos: the folder it is
     * in is no folder of the app's trash, and nothing of it is the app's to move or to delete.
     */
    @Test
    fun leavesWhatIsInTheSystemsTrashToTheSystem() {
        val camera = File(Environment.getExternalStorageDirectory(), "DCIM/Camera").apply { mkdirs() }
        val kept = File(camera, ".trashed-1800000000-A.jpg").apply { writeText("in the system's trash") }
        val beside = File(camera, "B.jpg").apply { writeText("another photo") }
        val long = System.currentTimeMillis() - TimeUnit.DAYS.toMillis(400)
        val id = runBlocking {
            mediaDao.insert(
                MediaItemEntity(
                    path = kept.path, fileName = "A.jpg", kind = MediaKind.PHOTO, sizeBytes = kept.length(), capturedAt = 1, importedAt = 1,
                    origin = MediaOrigin.PHONE, trashedAt = long, trashedFrom = File(camera, "A.jpg").path,
                ),
            )
        }
        val entry = runBlocking { mediaDao.byId(id)!! }

        runBlocking {
            trash.emptyExpired()
            trash.deleteForever(listOf(entry))
            trash.restore(listOf(entry))
        }

        assertTrue(kept.exists())
        assertTrue(beside.exists())
        assertEquals(entry, runBlocking { mediaDao.byId(id) })
    }
}
