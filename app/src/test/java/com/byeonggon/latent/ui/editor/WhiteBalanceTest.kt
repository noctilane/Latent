package com.byeonggon.latent.ui.editor

import android.graphics.Bitmap
import com.byeonggon.latent.appContainer
import com.byeonggon.latent.data.db.MediaItemEntity
import com.byeonggon.latent.data.db.MediaKind
import com.byeonggon.latent.enhance.Adjustments
import com.byeonggon.latent.enhance.LinearImage
import com.byeonggon.latent.enhance.PhotoEdit
import com.byeonggon.latent.enhance.ToneRenderer
import com.byeonggon.latent.enhance.WhiteEstimate
import com.byeonggon.latent.forgetTheApplicationOfEarlierTests
import com.byeonggon.latent.grantLibraryAccess
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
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
import kotlin.math.abs

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WhiteBalanceTest {
    @Before
    fun resetApp() {
        forgetTheApplicationOfEarlierTests()
        ShadowEnvironment.addExternalDir("shared")
        grantLibraryAccess()
    }

    @Test
    fun neutralFromPatchBalancesWarmGreenCastToAchromatic() {
        // Warm + slight green cast in linear light.
        val image = solidImage(32, 32, red = 7200, green = 6400, blue = 4800)
        val result = WhiteEstimate.neutralFromPatch(image, 0.5f, 0.5f)
        assertNotNull(result)
        val (temperature, tint) = result!!
        // Warm cast needs negative temperature (cooler); excess green needs positive tint (magenta).
        assertTrue("Expected cooler temperature, got $temperature", temperature < -0.2f)
        assertTrue("Expected positive tint, got $tint", tint > 0.1f)

        val rendered = ToneRenderer(PhotoEdit(Adjustments(temperature = temperature, tint = tint)), image).render(image)
        val pixel = rendered[16 * 32 + 16]
        val r = (pixel ushr 16) and 0xFF
        val g = (pixel ushr 8) and 0xFF
        val b = pixel and 0xFF
        assertTrue("Expected near-neutral RGB, got ($r, $g, $b)", abs(r - g) <= 3 && abs(g - b) <= 3 && abs(r - b) <= 3)
    }

    @Test
    fun neutralFromPatchRejectsClippedDarkAndInvalidCoordinates() {
        val clipped = solidImage(16, 16, red = LinearImage.MAX_LEVEL, green = LinearImage.MAX_LEVEL, blue = LinearImage.MAX_LEVEL)
        assertNull(WhiteEstimate.neutralFromPatch(clipped, 0.5f, 0.5f))

        val dark = solidImage(16, 16, red = 50, green = 50, blue = 50)
        assertNull(WhiteEstimate.neutralFromPatch(dark, 0.5f, 0.5f))

        val mid = solidImage(16, 16, red = 5000, green = 5000, blue = 5000)
        assertNull(WhiteEstimate.neutralFromPatch(mid, Float.NaN, 0.5f))
        assertNull(WhiteEstimate.neutralFromPatch(mid, -0.1f, 0.5f))
        assertNull(WhiteEstimate.neutralFromPatch(mid, 0.5f, 1.2f))
    }

    @Test
    fun viewModelWhiteBalanceEyedropperAppliesResetsAndCancelsCleanly() {
        val app = RuntimeEnvironment.getApplication()
        val container = app.appContainer
        val folder = File(container.storage.root, "2026/2026-12-23").apply { mkdirs() }
        val photo = File(folder, "WB_PICK.JPG")
        // Left half warm tint, right half blown white.
        val bitmap = Bitmap.createBitmap(64, 48, Bitmap.Config.ARGB_8888)
        for (y in 0 until 48) for (x in 0 until 64) {
            bitmap.setPixel(x, y, if (x < 32) 0xFFD0B890.toInt() else 0xFFFFFFFF.toInt())
        }
        photo.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 98, it) }
        val id = runBlocking {
            container.database.mediaDao().insert(
                MediaItemEntity(
                    path = photo.absolutePath,
                    fileName = photo.name,
                    kind = MediaKind.PHOTO,
                    sizeBytes = photo.length(),
                    capturedAt = 30_000L,
                    importedAt = 30_000L,
                ),
            )
        }

        val vm = EditorViewModel(app)
        vm.open(id)
        waitUntil { vm.state.value.preview != null }

        vm.beginWhiteBalancePick()
        waitUntil { vm.state.value.colourPicker?.preparing == false }
        assertEquals(PickerMode.WHITE_BALANCE, vm.state.value.colourPicker?.mode)
        assertFalse(vm.state.value.colourPicker!!.canApply)

        // Pick warm neutral-ish left half -> valid negative temperature.
        vm.pickColour(0.25f, 0.5f)
        val picked = vm.state.value.colourPicker!!
        assertFalse(picked.invalid)
        assertTrue(picked.canApply)
        assertTrue(picked.temperature!! < 0f)

        // Pick clipped right half -> invalid, keeps prior valid reading.
        vm.pickColour(0.75f, 0.5f)
        val afterInvalid = vm.state.value.colourPicker!!
        assertTrue(afterInvalid.invalid)
        assertEquals(picked.temperature, afterInvalid.temperature)

        // Apply sets edit adjustments in one undo step.
        vm.applyColourPick()
        assertNull(vm.state.value.colourPicker)
        assertEquals(picked.temperature, vm.state.value.edit.adjustments.temperature)
        assertEquals(picked.tint, vm.state.value.edit.adjustments.tint)
        assertTrue(vm.state.value.canUndo)

        // Reset WB clears both in one undo step.
        vm.applyWhiteBalance(0f, 0f)
        assertEquals(0f, vm.state.value.edit.adjustments.temperature)
        assertEquals(0f, vm.state.value.edit.adjustments.tint)

        // Undo returns to the picked values, and another undo returns to As Shot.
        vm.undo()
        assertEquals(picked.temperature, vm.state.value.edit.adjustments.temperature)
        vm.undo()
        assertEquals(0f, vm.state.value.edit.adjustments.temperature)

        // Cancel leaves edit untouched.
        vm.beginWhiteBalancePick()
        waitUntil { vm.state.value.colourPicker?.preparing == false }
        vm.pickColour(0.25f, 0.5f)
        vm.cancelColourPick()
        assertNull(vm.state.value.colourPicker)
        assertEquals(0f, vm.state.value.edit.adjustments.temperature)
        vm.close()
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
