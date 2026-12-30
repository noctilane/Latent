package com.byeonggon.latent.data

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.exifinterface.media.ExifInterface
import com.byeonggon.latent.enhance.Adjustments
import com.byeonggon.latent.enhance.PhotoEdit
import com.byeonggon.latent.raw.RawCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.CancellationException
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import kotlin.concurrent.thread

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ThumbnailsTest {
    @get:Rule
    val temporary = TemporaryFolder()

    private val thumbnails = Thumbnails(RuntimeEnvironment.getApplication())

    private fun jpeg(width: Int, height: Int, color: Int): ByteArray {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply { eraseColor(color) }
        return ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it) }.toByteArray()
    }

    /**
     * A JPEG as a camera writes it: [primary] with an MPF block listing [preview], which follows it,
     * as an image of [previewType].
     */
    private fun withMpf(primary: ByteArray, preview: ByteArray, previewType: Int = 0x010001): ByteArray {
        // SOI, then APP2: marker, length, "MPF\0", and a little-endian TIFF block with one IFD entry.
        val tiffBytes = 8 + 2 + 12 + 4 + 32
        val segmentLength = 2 + 4 + tiffBytes
        val tiffStart = 2 + 2 + 2 + 4
        val previewStart = primary.size + 2 + segmentLength
        val tiff = ByteBuffer.allocate(tiffBytes).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("II".toByteArray()); putShort(42); putInt(8)
            putShort(1)
            putShort(0xB002.toShort()); putShort(7); putInt(32); putInt(8 + 2 + 12 + 4)
            putInt(0)
            // The photo itself, then the preview, its place counted from the TIFF block.
            putInt(0x20030000); putInt(primary.size + 2 + segmentLength); putInt(0); putInt(0)
            putInt(previewType); putInt(preview.size); putInt(previewStart - tiffStart); putInt(0)
        }.array()
        val segment = ByteArrayOutputStream().apply {
            write(0xFF); write(0xE2); write(segmentLength shr 8); write(segmentLength and 0xFF)
            write("MPF\u0000".toByteArray(Charsets.ISO_8859_1)); write(tiff)
        }.toByteArray()
        return primary.copyOfRange(0, 2) + segment + primary.copyOfRange(2, primary.size) + preview
    }

    private fun file(name: String, bytes: ByteArray) = temporary.newFile(name).apply { writeBytes(bytes) }

    @Test
    fun findsTheCamerasPreviewInsideAJpeg() {
        val preview = jpeg(64, 48, 0xFF2040C0.toInt())
        val photo = file("camera.jpg", withMpf(jpeg(320, 240, 0xFFC04020.toInt()), preview))

        assertArrayEquals(preview, MpfPreview.of(photo))
    }

    @Test
    fun takesNeitherAGainMapNorAPlainJpegForAPreview() {
        // An HDR photo lists its gain map in the same block, as an image of no particular type.
        val hdr = file("hdr.jpg", withMpf(jpeg(320, 240, 0xFFC04020.toInt()), jpeg(64, 48, 0xFF808080.toInt()), previewType = 0))
        val plain = file("plain.jpg", jpeg(320, 240, 0xFFC04020.toInt()))

        assertNull(MpfPreview.of(hdr))
        assertNull(MpfPreview.of(plain))
    }

    @Test
    fun makesAThumbnailFromThePreviewOnce() {
        // The preview has a colour of its own, which shows which picture the thumbnail came from.
        val photo = file("camera.jpg", withMpf(jpeg(1200, 800, 0xFFC04020.toInt()), jpeg(900, 600, 0xFF2040C0.toInt())))

        val thumbnail = runBlocking { thumbnails.of(photo, photo.length()) }!!
        val made = thumbnail.lastModified()
        val bitmap = BitmapFactory.decodeFile(thumbnail.path)
        assertEquals(400, minOf(bitmap.width, bitmap.height))
        assertTrue("from the preview", (bitmap.getPixel(10, 10) and 0xFF) > 0x80)

        assertEquals(thumbnail, runBlocking { thumbnails.of(photo, photo.length()) })
        assertEquals(made, thumbnail.lastModified())
    }

    @Test
    fun turnsAThumbnailTheWayTheCameraWasHeld() {
        val photo = file("portrait.jpg", jpeg(1200, 800, 0xFF406080.toInt()))
        ExifInterface(photo).apply {
            setAttribute(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_ROTATE_90.toString())
            saveAttributes()
        }

        val bitmap = BitmapFactory.decodeFile(runBlocking { thumbnails.of(photo, photo.length()) }!!.path)
        assertTrue("${bitmap.width}x${bitmap.height}", bitmap.height > bitmap.width)
    }

    @Test
    fun dropsTheThumbnailsOfPhotosThatChanged() {
        val photo = file("photo.jpg", jpeg(800, 600, 0xFF406080.toInt()))
        val before = runBlocking { thumbnails.of(photo, photo.length()) }!!
        photo.writeBytes(jpeg(800, 600, 0xFF804060.toInt()) + ByteArray(10))
        val after = runBlocking { thumbnails.of(photo, photo.length()) }!!

        thumbnails.keepOnly(listOf(thumbnails.fileFor(photo.path, photo.length())))

        assertFalse(before.exists())
        assertTrue(after.exists())
    }

    @Test
    fun drawsAPhotoAsLargeAsThePlaceItIsFor() {
        val photo = file("photo.jpg", jpeg(3000, 2000, 0xFF406080.toInt()))
        fun shortSideFor(place: Int) = runBlocking { thumbnails.drawn(photo, edit = null, applyEdit = false, raw = false, shortSide = place) }!!
            .let { minOf(it.width, it.height) }

        assertEquals(1000, shortSideFor(1000))
        // No smaller than the thumbnail, which is what is shown until it is drawn.
        assertEquals(400, shortSideFor(120))
        // No larger than is drawn at most, however large the place.
        assertEquals(Thumbnails.MOST_DRAWN, shortSideFor(4000))
        // Kept nowhere: the thumbnail of the grid is another picture.
        assertFalse(thumbnails.fileFor(photo.path, photo.length()).exists())
    }

    @Test
    fun drawsAPhotoForItsPlaceTurnedTheWayTheCameraWasHeldAndWithItsEdit() {
        val photo = file("portrait.jpg", jpeg(1200, 800, 0xFF406080.toInt()))
        ExifInterface(photo).apply {
            setAttribute(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_ROTATE_90.toString())
            saveAttributes()
        }
        val brighter = PhotoEdit(Adjustments(exposure = 1.5f)).toJson()

        val asItIs = runBlocking { thumbnails.drawn(photo, edit = null, applyEdit = false, raw = false, shortSide = 600) }!!
        val edited = runBlocking { thumbnails.drawn(photo, brighter, applyEdit = true, raw = false, shortSide = 600) }!!

        assertTrue("${asItIs.width}x${asItIs.height}", asItIs.height > asItIs.width)
        assertTrue("${edited.width}x${edited.height}", edited.height > edited.width)
        assertEquals(600, edited.width)
        val green = { bitmap: Bitmap -> bitmap.getPixel(bitmap.width / 2, bitmap.height / 2) shr 8 and 0xFF }
        assertTrue("${green(asItIs)} to ${green(edited)}", green(edited) > green(asItIs) + 40)
    }

    @Test
    fun drawsNothingOfAPhotoWhoseEditCannotBeRead() {
        // Without its edit it would be another picture than the one the person made of it.
        val photo = file("photo.jpg", jpeg(1200, 800, 0xFF406080.toInt()))
        assertNull(runBlocking { thumbnails.drawn(photo, edit = "{not an edit", applyEdit = true, raw = false, shortSide = 600) })
    }

    @Test
    fun drawsAPhotoForItsPlaceWhileTheThumbnailsThreadIsBusy() {
        // The thread that makes thumbnails is held up by a raw file that takes long to read, as it is by a library of
        // photos whose thumbnails are still to be made.
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        val slow = Thumbnails(RuntimeEnvironment.getApplication(), RawCache { _, _ ->
            started.countDown()
            release.await()
            throw IOException("not a raw file")
        })
        val raw = file("slow.dng.tiff", ByteArray(64))
        val photo = file("photo.jpg", jpeg(1200, 800, 0xFF406080.toInt()))
        val waiting = thread { runBlocking { slow.of(raw, raw.length(), raw = true) } }
        try {
            assertTrue(started.await(10, TimeUnit.SECONDS))

            // On a thread of its own: one that waited for the thumbnails' thread would not come back to be told so.
            val drawing = CompletableFuture.supplyAsync {
                runBlocking { slow.drawn(photo, edit = null, applyEdit = false, raw = false, shortSide = 600) }
            }
            val drawn = try {
                drawing.get(10, TimeUnit.SECONDS)
            } catch (_: TimeoutException) {
                null
            }

            assertEquals(600, drawn?.let { minOf(it.width, it.height) })
        } finally {
            release.countDown()
            waiting.join()
        }
    }

    @Test
    fun aPlaceNoLargerThanAThumbnailIsGivenTheThumbnailTheLibraryHasMade() {
        val photo = file("photo.jpg", jpeg(1200, 800, 0xFF406080.toInt()))
        val size = photo.length()
        runBlocking { thumbnails.of(photo, size) }
        // The photo is no picture any more, at the same size: whatever is shown of it now was not drawn from it.
        photo.writeBytes(ByteArray(size.toInt()))

        val small = runBlocking { thumbnails.drawn(photo, edit = null, applyEdit = false, raw = false, shortSide = 300, sizeBytes = size) }
        assertEquals(400, small?.let { minOf(it.width, it.height) })
        // A larger place is not filled by the thumbnail, and neither is one that does not say which photo it is of.
        assertNull(runBlocking { thumbnails.drawn(photo, edit = null, applyEdit = false, raw = false, shortSide = 600, sizeBytes = size) })
        assertNull(runBlocking { thumbnails.drawn(photo, edit = null, applyEdit = false, raw = false, shortSide = 300) })
    }

    @Test
    fun aSmallPlaceWithoutAThumbnailIsDrawnAndNoThumbnailIsMadeOfIt() {
        val photo = file("photo.jpg", jpeg(1200, 800, 0xFF406080.toInt()))

        val small = runBlocking { thumbnails.drawn(photo, edit = null, applyEdit = false, raw = false, shortSide = 300, sizeBytes = photo.length()) }

        assertEquals(400, small?.let { minOf(it.width, it.height) })
        assertFalse(thumbnails.fileFor(photo.path, photo.length()).exists())
        assertNull(thumbnails.made(photo, photo.length(), edit = null))
    }

    @Test
    fun aThumbnailOfAnEditThatCannotBeReadIsNotGivenToASmallPlaceEither() {
        val photo = file("photo.jpg", jpeg(1200, 800, 0xFF406080.toInt()))
        val unreadable = "{not an edit"
        // A file where the thumbnail of that edit would be, as a damaged cache might hold one.
        thumbnails.fileFor(photo.path, photo.length(), unreadable).apply { parentFile!!.mkdirs() }.writeBytes(jpeg(600, 400, 0xFF406080.toInt()))

        assertNull(runBlocking { thumbnails.drawn(photo, unreadable, applyEdit = true, raw = false, shortSide = 300, sizeBytes = photo.length()) })
    }

    @Test
    fun aPlaceGoneWhileItWaitsItsTurnIsNotDrawnAndLeavesTheTurnToTheNext() {
        // A raw file that takes long to read holds the turn.
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        val slow = Thumbnails(RuntimeEnvironment.getApplication(), RawCache { _, _ ->
            started.countDown()
            release.await()
            throw IOException("not a raw file")
        })
        val raw = file("slow.dng.tiff", ByteArray(64))
        val photo = file("photo.jpg", jpeg(1200, 800, 0xFF406080.toInt()))
        val first = CompletableFuture.supplyAsync { runBlocking { slow.drawn(raw, edit = null, applyEdit = false, raw = true, shortSide = 600) } }
        try {
            assertTrue(started.await(10, TimeUnit.SECONDS))
            val waiting = CompletableFuture.supplyAsync {
                runCatching { runBlocking { withTimeout(300) { slow.drawn(photo, edit = null, applyEdit = false, raw = false, shortSide = 600) } } }
            }
            // Its place is gone (the time it is given is up) while the raw file is still read.
            val gone = waiting.get(10, TimeUnit.SECONDS)
            assertTrue("$gone", gone.exceptionOrNull() is CancellationException)
            assertEquals(1L, release.count)

            release.countDown()
            assertNull(first.get(10, TimeUnit.SECONDS))
            val next = CompletableFuture.supplyAsync { runBlocking { slow.drawn(photo, edit = null, applyEdit = false, raw = false, shortSide = 600) } }
            assertEquals(600, next.get(10, TimeUnit.SECONDS)?.let { minOf(it.width, it.height) })
        } finally {
            release.countDown()
        }
    }

    @Test
    fun aPlaceGoneWhileItsRawFileIsReadStopsTheReadingAndLeavesTheTurnToTheNext() {
        val started = CountDownLatch(1)
        val never = CountDownLatch(1)
        val stoppable = Thumbnails(RuntimeEnvironment.getApplication(), RawCache { _, checkCancelled ->
            started.countDown()
            // Reading goes on for as long as nobody says otherwise, asking between rows as a decoder does.
            while (!never.await(1, TimeUnit.MILLISECONDS)) checkCancelled?.invoke()
            throw IOException("not a raw file")
        })
        val raw = file("slow.dng.tiff", ByteArray(64))
        val photo = file("photo.jpg", jpeg(1200, 800, 0xFF406080.toInt()))
        try {
            val reading = CompletableFuture.supplyAsync {
                runCatching {
                    runBlocking {
                        val drawing = async(Dispatchers.IO) { stoppable.drawn(raw, edit = null, applyEdit = false, raw = true, shortSide = 600) }
                        assertTrue(started.await(10, TimeUnit.SECONDS))
                        drawing.cancel()
                        drawing.await()
                    }
                }
            }
            val gone = reading.get(10, TimeUnit.SECONDS)
            assertTrue("$gone", gone.exceptionOrNull() is CancellationException)

            val next = CompletableFuture.supplyAsync { runBlocking { stoppable.drawn(photo, edit = null, applyEdit = false, raw = false, shortSide = 600) } }
            assertEquals(600, next.get(10, TimeUnit.SECONDS)?.let { minOf(it.width, it.height) })
        } finally {
            never.countDown()
        }
    }
}
