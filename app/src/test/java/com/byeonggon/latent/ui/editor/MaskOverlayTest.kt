package com.byeonggon.latent.ui.editor

import android.graphics.Bitmap
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.byeonggon.latent.appContainer
import com.byeonggon.latent.data.db.MediaItemEntity
import com.byeonggon.latent.data.db.MediaKind
import com.byeonggon.latent.enhance.Adjustments
import com.byeonggon.latent.enhance.LinearImage
import com.byeonggon.latent.enhance.LocalEdit
import com.byeonggon.latent.enhance.Mask
import com.byeonggon.latent.enhance.MaskShape
import com.byeonggon.latent.enhance.PhotoEdit
import com.byeonggon.latent.enhance.ToneRenderer
import com.byeonggon.latent.forgetTheApplicationOfEarlierTests
import com.byeonggon.latent.grantLibraryAccess
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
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
class MaskOverlayTest {
    @get:Rule
    val compose = createComposeRule()

    @Before
    fun resetApp() {
        forgetTheApplicationOfEarlierTests()
        ShadowEnvironment.addExternalDir("shared")
        grantLibraryAccess()
    }

    @Test
    fun linearMaskOverlayMarksCoveredRegionAndInvertsCleanly() {
        val image = solidImage(40, 40, red = 6000, green = 6000, blue = 6000)
        val mask = Mask(MaskShape.LINEAR, startX = 0.5f, startY = 0.25f, endX = 0.5f, endY = 0.75f)
        val normal = ToneRenderer(PhotoEdit(locals = listOf(LocalEdit(mask))), image).maskOverlay(image, 0)
        val inverted = ToneRenderer(PhotoEdit(locals = listOf(LocalEdit(mask.copy(inverted = true)))), image).maskOverlay(image, 0)

        val topIndex = 2 * 40 + 20
        val bottomIndex = 37 * 40 + 20

        assertEquals(110, normal[topIndex] ushr 24)
        assertEquals(0xFF3030, normal[topIndex] and 0xFFFFFF)
        assertEquals(0, normal[bottomIndex] ushr 24)

        assertEquals(0, inverted[topIndex] ushr 24)
        assertEquals(110, inverted[bottomIndex] ushr 24)
        assertEquals(0xFF3030, inverted[bottomIndex] and 0xFFFFFF)
    }

    @Test
    fun radialOverlayCombinesGeometryWithLuminanceRange() {
        // Left half dark, right half bright, radial mask centred in the middle covering both sides.
        val width = 40
        val height = 40
        val image = LinearImage(width, height)
        for (y in 0 until height) for (x in 0 until width) {
            val level: Short = if (x < width / 2) 200 else 12000
            val i = y * width + x
            image.red[i] = level
            image.green[i] = level
            image.blue[i] = level
        }
        val local = LocalEdit(
            mask = Mask(MaskShape.RADIAL, startX = 0.5f, startY = 0.5f, endX = 0.9f, endY = 0.9f, feather = 0.2f),
            darkest = 0.5f,
        )
        val overlay = ToneRenderer(PhotoEdit(locals = listOf(local)), image).maskOverlay(image, 0)

        val darkInside = overlay[20 * width + 14] ushr 24
        val brightInside = overlay[20 * width + 26] ushr 24
        val brightOutside = overlay[0 * width + 39] ushr 24

        assertEquals(0, darkInside)
        assertTrue("Expected bright pixel inside radial mask to be covered, alpha=$brightInside", brightInside > 90)
        assertEquals(0, brightOutside)
    }

    @Test
    fun colourRangeOverlayMarksOnlyMatchingHue() {
        val width = 30
        val height = 10
        val image = LinearImage(width, height)
        for (y in 0 until height) for (x in 0 until width) {
            val i = y * width + x
            when {
                x < 10 -> { // Vivid blue (240 deg)
                    image.red[i] = 400
                    image.green[i] = 800
                    image.blue[i] = 12000
                }
                x < 20 -> { // Vivid red (0 deg)
                    image.red[i] = 12000
                    image.green[i] = 600
                    image.blue[i] = 600
                }
                else -> { // Neutral gray
                    image.red[i] = 6000
                    image.green[i] = 6000
                    image.blue[i] = 6000
                }
            }
        }
        val local = LocalEdit(
            mask = Mask(MaskShape.EVERYWHERE, 0.5f, 0.5f, 0.5f, 0.5f),
            hue = 240f,
            hueSpread = 25f,
        )
        val overlay = ToneRenderer(PhotoEdit(locals = listOf(local)), image).maskOverlay(image, 0)

        assertTrue((overlay[5 * width + 5] ushr 24) > 90)
        assertEquals(0, overlay[5 * width + 15] ushr 24)
        assertEquals(0, overlay[5 * width + 25] ushr 24)
    }

    @Test
    fun viewModelComputesMaskOverlayAndSkipsRecomputeOnLocalAdjustmentDrag() {
        val app = RuntimeEnvironment.getApplication()
        val container = app.appContainer
        val folder = File(container.storage.root, "2026/2026-12-23").apply { mkdirs() }
        val photo = File(folder, "MASK_OVERLAY.JPG")
        val bitmap = Bitmap.createBitmap(64, 48, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFF3060C0.toInt()) }
        photo.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 95, it) }
        val id = runBlocking {
            container.database.mediaDao().insert(
                MediaItemEntity(
                    path = photo.absolutePath,
                    fileName = photo.name,
                    kind = MediaKind.PHOTO,
                    sizeBytes = photo.length(),
                    capturedAt = 20_000L,
                    importedAt = 20_000L,
                ),
            )
        }

        val vm = EditorViewModel(app)
        vm.open(id)
        waitUntil { vm.state.value.preview != null }
        assertNull(vm.state.value.maskOverlay)

        val linear = LocalEdit(Mask(MaskShape.LINEAR, 0.5f, 0.2f, 0.5f, 0.8f))
        vm.setLocals(listOf(linear))
        vm.commit()
        vm.setMaskOverlayTarget(0)
        waitUntil { vm.state.value.maskOverlay != null }
        val firstOverlay = vm.state.value.maskOverlay!!
        assertNotNull(firstOverlay)
        assertEquals(0, firstOverlay.index)
        assertEquals(linear.mask, firstOverlay.mask)

        // Dragging local adjustments on mask 0 does not alter its coverage veil.
        vm.setLocals(listOf(linear.copy(adjustments = Adjustments(exposure = 0.5f, whites = 0.3f, blacks = -0.2f, vibrance = 0.4f))))
        vm.commit()
        ShadowLooper.idleMainLooper()
        Thread.sleep(60)
        ShadowLooper.idleMainLooper()
        assertSame(firstOverlay, vm.state.value.maskOverlay)

        // Turning overlay off clears it immediately.
        vm.setMaskOverlayTarget(null)
        waitUntil { vm.state.value.maskOverlay == null }
        assertNull(vm.state.value.maskOverlay)
        vm.close()
    }

    @Test
    fun combinedNegativeVibranceNeverInvertsMutedColoursToComplements() {
        // Muted warm pixel (R > G == B): global vibrance -1 + local vibrance -1 must desaturate to neutral, never invert to cyan.
        val image = solidImage(16, 16, red = 4500, green = 3600, blue = 3600)
        val edit = PhotoEdit(
            adjustments = Adjustments(vibrance = -1f),
            locals = listOf(
                LocalEdit(
                    mask = Mask(MaskShape.EVERYWHERE, 0.5f, 0.5f, 0.5f, 0.5f),
                    adjustments = Adjustments(vibrance = -1f),
                ),
            ),
        )
        val rendered = ToneRenderer(edit, image).render(image)
        val pixel = rendered[8 * 16 + 8]
        val r = (pixel ushr 16) and 0xFF
        val g = (pixel ushr 8) and 0xFF
        val b = pixel and 0xFF
        assertTrue("Expected red >= green/blue (no cyan inversion), got RGB($r, $g, $b)", r >= g && r >= b)
    }

    @Test
    fun monochromeColourRangeOverlayMatchesRendering() {
        // Subtle blue tint that global saturation = -1 would remove on colour edits, but monochrome stages skip saturation.
        val app = RuntimeEnvironment.getApplication()
        val container = app.appContainer
        val folder = File(container.storage.root, "2026/2026-12-23").apply { mkdirs() }
        val photo = File(folder, "MONO_MASK.JPG")
        val bitmap = Bitmap.createBitmap(64, 48, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFF4060B0.toInt()) }
        photo.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 98, it) }
        val id = runBlocking {
            container.database.mediaDao().insert(
                MediaItemEntity(
                    path = photo.absolutePath,
                    fileName = photo.name,
                    kind = MediaKind.PHOTO,
                    sizeBytes = photo.length(),
                    capturedAt = 21_000L,
                    importedAt = 21_000L,
                ),
            )
        }

        val vm = EditorViewModel(app)
        vm.open(id)
        waitUntil { vm.state.value.preview != null }

        vm.setMonochrome(true)
        vm.adjust { it.copy(saturation = -1f) }
        vm.commit()
        val blueMask = LocalEdit(
            mask = Mask(MaskShape.EVERYWHERE, 0.5f, 0.5f, 0.5f, 0.5f),
            hue = 220f,
            hueSpread = 40f,
        )
        vm.setLocals(listOf(blueMask))
        vm.commit()
        vm.setMaskOverlayTarget(0)
        waitUntil { vm.state.value.maskOverlay != null }
        val veil = vm.state.value.maskOverlay!!.bitmap
        val centerAlpha = veil.getPixel(veil.width / 2, veil.height / 2) ushr 24
        // Monochrome stages skip saturation, so the blue pixels still carry their hue into the colour-range mask.
        assertTrue("Expected monochrome colour-range veil to cover blue pixels, alpha=$centerAlpha", centerAlpha > 50)
        vm.close()
    }

    @Test
    fun localPanelSupportsOverlayToggleDuplicateResetAndNewSliders() {
        var locals by mutableStateOf(
            listOf(
                LocalEdit(
                    mask = Mask(MaskShape.LINEAR, 0.5f, 0.25f, 0.5f, 0.6f),
                    adjustments = Adjustments(exposure = 0.4f, whites = 0.2f, blacks = -0.1f, vibrance = 0.3f),
                ),
            ),
        )
        var selected by mutableIntStateOf(0)
        var showOverlay by mutableStateOf(true)

        compose.setContent {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                LocalPanel(
                    locals = locals,
                    selected = selected,
                    enabled = true,
                    onSelect = { selected = it },
                    onChange = { locals = it },
                    onDone = {},
                    showOverlay = showOverlay,
                    onShowOverlay = { showOverlay = it },
                )
            }
        }

        // Local Whites, Blacks, and Vibrance sliders are available.
        compose.onNodeWithText("Whites").performScrollTo().assertExists()
        compose.onNodeWithText("Blacks").performScrollTo().assertExists()
        compose.onNodeWithText("Vibrance").performScrollTo().assertExists()

        // Overlay toggle flips state.
        compose.onNodeWithText("Show overlay").performScrollTo().performClick()
        assertFalse(showOverlay)

        // Reset adjustments clears the selected mask's adjustments while keeping its shape.
        compose.onNodeWithText("Reset adjustments").performScrollTo().assertIsEnabled().performClick()
        assertEquals(Adjustments(), locals[0].adjustments)
        assertEquals(MaskShape.LINEAR, locals[0].mask.shape)
        compose.onNodeWithText("Reset adjustments").assertIsNotEnabled()

        // Duplicate appends a copy and selects it.
        compose.onNodeWithText("Duplicate").performScrollTo().performClick()
        assertEquals(2, locals.size)
        assertEquals(1, selected)
        assertEquals(locals[0], locals[1])
    }

    private fun solidImage(width: Int, height: Int, red: Int, green: Int, blue: Int): LinearImage {
        val image = LinearImage(width, height)
        image.red.fill(red.toShort())
        image.green.fill(green.toShort())
        image.blue.fill(blue.toShort())
        return image
    }

    private fun waitUntil(timeoutMs: Long = 10_000L, predicate: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (!predicate() && System.currentTimeMillis() < deadline) {
            ShadowLooper.idleMainLooper()
            Thread.sleep(20)
        }
        assertTrue("Condition timed out", predicate())
    }
}
