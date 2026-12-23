package com.byeonggon.latent.ui.editor

import android.graphics.Bitmap
import androidx.exifinterface.media.ExifInterface
import com.byeonggon.latent.appContainer
import com.byeonggon.latent.data.db.MediaItemEntity
import com.byeonggon.latent.data.db.MediaKind
import com.byeonggon.latent.enhance.Adjustments
import com.byeonggon.latent.enhance.Filters
import com.byeonggon.latent.enhance.LinearImage
import com.byeonggon.latent.enhance.PhotoEdit
import com.byeonggon.latent.enhance.PhotoEnhancer
import com.byeonggon.latent.enhance.PictureRegion
import com.byeonggon.latent.forgetTheApplicationOfEarlierTests
import com.byeonggon.latent.grantLibraryAccess
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowEnvironment
import org.robolectric.shadows.ShadowLooper
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class EditorPerformanceTest {
    private val image = syntheticImage(128, 96)

    @Before
    fun resetApp() {
        forgetTheApplicationOfEarlierTests()
        ShadowEnvironment.addExternalDir("shared")
        grantLibraryAccess()
    }

    @Test
    fun detailOnlyAndClippingEditsReuseTonedPixelsWithBitIdenticalOutput() {
        val cached = EditorViewModel.Source(image, scale = 1f, region = { _, _ -> PictureRegion(image, 0, 0, image.width, image.height) })
        val base = PhotoEdit(Adjustments(exposure = 0.4f, contrast = 0.2f, shadows = 0.3f, clarity = 0.25f, vignette = -0.2f))

        cached.render(base, EditorView.PICTURE, 0.5f to 0.5f)
        assertEquals(1, cached.toneRenderCount)

        val detailEdits = listOf(
            base.copy(adjustments = base.adjustments.copy(sharpening = 0.6f)) to false,
            base.copy(adjustments = base.adjustments.copy(sharpening = 0.6f, sharpeningMasking = 0.75f)) to false,
            base.copy(adjustments = base.adjustments.copy(noiseReduction = 0.5f)) to false,
            base.copy(adjustments = base.adjustments.copy(colorNoiseReduction = 0.4f)) to false,
            base.copy(adjustments = base.adjustments.copy(texture = 0.35f)) to false,
            base.copy(adjustments = base.adjustments.copy(glow = 0.3f)) to false,
            base.copy(adjustments = base.adjustments.copy(sharpening = 0.6f, sharpeningMasking = 0.5f, texture = 0.2f)) to true,
            base.copy(adjustments = base.adjustments.copy(sharpening = 0.6f, sharpeningMasking = 0.5f, texture = 0.2f)) to false,
        )
        for ((edit, clipping) in detailEdits) {
            val actual = cached.render(edit, EditorView.PICTURE, 0.5f to 0.5f, clipping = clipping)
            val reference = EditorViewModel.Source(image, scale = 1f, region = { _, _ -> PictureRegion(image, 0, 0, image.width, image.height) })
                .render(edit, EditorView.PICTURE, 0.5f to 0.5f, clipping = clipping)
            assertEquals(1, cached.toneRenderCount)
            assertArrayEquals(pixelsOf(reference.bitmap), pixelsOf(actual.bitmap))
        }

        // Changing a tone slider invalidates the cache and re-runs ToneRenderer.
        cached.render(base.copy(adjustments = base.adjustments.copy(exposure = 0.8f)), EditorView.PICTURE, 0.5f to 0.5f)
        assertEquals(2, cached.toneRenderCount)
    }

    @Test
    fun detailViewReusesTonedPixelsAcrossDetailSliders() {
        var regionCalls = 0
        val cached = EditorViewModel.Source(image, scale = 0.5f, region = { x, y ->
            regionCalls++
            val left = (x * 32).toInt().coerceIn(0, image.width - 64)
            val top = (y * 16).toInt().coerceIn(0, image.height - 64)
            PictureRegion(syntheticImage(64, 64, seed = left + top), left, top, image.width, image.height)
        })
        val base = PhotoEdit(Adjustments(contrast = 0.15f, saturation = 0.1f))

        cached.render(base, EditorView.DETAIL, 0.5f to 0.5f)
        assertEquals(1, cached.toneRenderCount)
        assertEquals(1, regionCalls)

        val sharpened = base.copy(adjustments = base.adjustments.copy(sharpening = 0.8f, noiseReduction = 0.3f, colorNoiseReduction = 0.2f))
        val actual = cached.render(sharpened, EditorView.DETAIL, 0.5f to 0.5f)
        assertEquals(1, cached.toneRenderCount)
        assertEquals(1, regionCalls)

        val reference = EditorViewModel.Source(image, scale = 0.5f, region = { x, y ->
            val left = (x * 32).toInt().coerceIn(0, image.width - 64)
            val top = (y * 16).toInt().coerceIn(0, image.height - 64)
            PictureRegion(syntheticImage(64, 64, seed = left + top), left, top, image.width, image.height)
        }).render(sharpened, EditorView.DETAIL, 0.5f to 0.5f)
        assertArrayEquals(pixelsOf(reference.bitmap), pixelsOf(actual.bitmap))

        // Panning to a new detail centre fetches a new region and re-tones it.
        cached.render(sharpened, EditorView.DETAIL, 0.25f to 0.25f)
        assertEquals(2, cached.toneRenderCount)
        assertEquals(2, regionCalls)
    }

    @Test
    fun parallelFilterPreviewsPreserveOrderAndPixels() {
        val source = EditorViewModel.Source(image, scale = 1f, region = { _, _ -> PictureRegion(image, 0, 0, image.width, image.height) })
        val looks = Filters.BUILT_IN.take(8).associate { it.id to PhotoEdit().withLookOf(it.look) } + (EditorViewModel.NO_FILTER to PhotoEdit())

        val previews = source.previews(looks)

        assertEquals(looks.keys.toList(), previews.keys.toList())
        for ((key, look) in looks) {
            val expected = source.previews(mapOf(key to look)).getValue(key)
            assertArrayEquals("preview $key", pixelsOf(expected), pixelsOf(previews.getValue(key)))
        }
    }

    @Test
    fun loadWithLongSideMatchesLoadAndLongSideOf() {
        val folder = File(RuntimeEnvironment.getApplication().cacheDir, "perf-load").apply {
            deleteRecursively()
            mkdirs()
        }
        val photo = File(folder, "ROTATED.JPG")
        val bitmap = Bitmap.createBitmap(96, 64, Bitmap.Config.ARGB_8888)
        for (y in 0 until 64) for (x in 0 until 96) {
            bitmap.setPixel(x, y, (0xFF shl 24) or ((60 + x) shl 16) or ((80 + y) shl 8) or 120)
        }
        photo.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 95, it) }
        ExifInterface(photo).apply {
            setAttribute(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_ROTATE_90.toString())
            saveAttributes()
        }

        val loaded = PhotoEnhancer.loadWithLongSide(photo, maxEdge = 48)
        // Independent decode reference (inSampleSize=2 for 96 -> 48, rotated 90° clockwise per EXIF).
        val decoded = android.graphics.BitmapFactory.decodeFile(
            photo.path,
            android.graphics.BitmapFactory.Options().apply { inSampleSize = 2 },
        )!!
        val pixels = IntArray(decoded.width * decoded.height).also { decoded.getPixels(it, 0, decoded.width, 0, 0, decoded.width, decoded.height) }
        val expectedImage = LinearImage.fromArgb(pixels, decoded.width, decoded.height).downscaled(48).turned(1)

        assertEquals(96, loaded.originalLongSide)
        assertEquals(PhotoEnhancer.longSideOf(photo), loaded.originalLongSide)
        assertEquals(expectedImage.width to expectedImage.height, loaded.image.width to loaded.image.height)
        assertArrayEquals(expectedImage.red, loaded.image.red)
        assertArrayEquals(expectedImage.green, loaded.image.green)
        assertArrayEquals(expectedImage.blue, loaded.image.blue)
    }

    @Test
    fun filterPreviewsStayEmptyUntilRequested() {
        val app = RuntimeEnvironment.getApplication()
        val container = app.appContainer
        val folder = File(container.storage.root, "2026/2026-12-23").apply { mkdirs() }
        val photo = File(folder, "LAZY.JPG")
        val bitmap = Bitmap.createBitmap(64, 48, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFF6080A0.toInt()) }
        photo.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 95, it) }
        val id = runBlocking {
            container.database.mediaDao().insert(
                MediaItemEntity(
                    path = photo.absolutePath,
                    fileName = photo.name,
                    kind = MediaKind.PHOTO,
                    sizeBytes = photo.length(),
                    capturedAt = 10_000L,
                    importedAt = 10_000L,
                ),
            )
        }

        val vm = EditorViewModel(app)
        vm.open(id)
        val deadline = System.currentTimeMillis() + 10_000L
        while (vm.state.value.preview == null && System.currentTimeMillis() < deadline) {
            ShadowLooper.idleMainLooper()
            Thread.sleep(20)
        }
        assertNotNull(vm.state.value.preview)
        // Opening on the default tab must not eagerly render all filter tiles.
        assertTrue(vm.state.value.filterPreviews.isEmpty())

        vm.prepareFilterPreviews()
        val previewDeadline = System.currentTimeMillis() + 10_000L
        while (vm.state.value.filterPreviews.isEmpty() && System.currentTimeMillis() < previewDeadline) {
            ShadowLooper.idleMainLooper()
            Thread.sleep(20)
        }
        assertTrue(EditorViewModel.NO_FILTER in vm.state.value.filterPreviews)
        assertTrue(vm.state.value.filterPreviews.size > Filters.BUILT_IN.size)
        vm.close()
    }

    private fun syntheticImage(width: Int, height: Int, seed: Int = 0): LinearImage {
        val image = LinearImage(width, height)
        for (y in 0 until height) for (x in 0 until width) {
            val i = y * width + x
            image.red[i] = (((x * 97 + y * 53 + seed * 31) and 0x1FFF) + 2000).toShort()
            image.green[i] = (((x * 41 + y * 113 + seed * 17) and 0x1FFF) + 2500).toShort()
            image.blue[i] = (((x * 67 + y * 29 + seed * 13) and 0x1FFF) + 1800).toShort()
        }
        return image
    }

    private fun pixelsOf(bitmap: Bitmap): IntArray =
        IntArray(bitmap.width * bitmap.height).also { bitmap.getPixels(it, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height) }
}
