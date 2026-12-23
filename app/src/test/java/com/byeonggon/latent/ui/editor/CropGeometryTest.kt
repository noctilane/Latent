package com.byeonggon.latent.ui.editor

import android.graphics.Bitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.byeonggon.latent.appContainer
import com.byeonggon.latent.data.db.MediaItemEntity
import com.byeonggon.latent.data.db.MediaKind
import com.byeonggon.latent.enhance.Framing
import com.byeonggon.latent.enhance.LinearImage
import com.byeonggon.latent.enhance.framedAs
import com.byeonggon.latent.forgetTheApplicationOfEarlierTests
import com.byeonggon.latent.grantLibraryAccess
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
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
class CropGeometryTest {
    @get:Rule
    val compose = createComposeRule()

    @Before
    fun resetApp() {
        forgetTheApplicationOfEarlierTests()
        ShadowEnvironment.addExternalDir("shared")
        grantLibraryAccess()
    }

    @Test
    fun mirroredVerticallyFlipsRenderedPixelsTopToBottom() {
        val width = 24
        val height = 16
        val image = LinearImage(width, height)
        for (y in 0 until height) for (x in 0 until width) {
            val i = y * width + x
            image.red[i] = (x * 200 + 500).toShort()
            image.green[i] = (y * 300 + 500).toShort()
            image.blue[i] = ((x + y) * 150 + 500).toShort()
        }

        val framings = listOf(
            Framing(),
            Framing(quarterTurns = 1, left = 0.25f, top = 0.25f, right = 0.75f, bottom = 0.75f),
            Framing(quarterTurns = 0, flipped = true, angle = 4.5f, left = 0.25f, top = 0.25f, right = 0.75f, bottom = 0.75f, vertical = 0.2f, horizontal = -0.15f),
        )

        for (framing in framings) {
            assertTrue(framing.fits(width.toFloat(), height.toFloat()))
            val normal = image.framedAs(framing).image
            val flipped = image.framedAs(framing.mirroredVertically()).image
            assertEquals(normal.width, flipped.width)
            assertEquals(normal.height, flipped.height)
            for (y in 0 until normal.height) for (x in 0 until normal.width) {
                val src = y * normal.width + x
                val dst = (normal.height - 1 - y) * normal.width + x
                assertTrue(
                    "Mismatch at ($x, $y) for $framing: red ${normal.red[src]} vs ${flipped.red[dst]}",
                    kotlin.math.abs(normal.red[src].toInt() - flipped.red[dst].toInt()) <= 2,
                )
                assertTrue(
                    "Mismatch at ($x, $y) for $framing: green ${normal.green[src]} vs ${flipped.green[dst]}",
                    kotlin.math.abs(normal.green[src].toInt() - flipped.green[dst].toInt()) <= 2,
                )
                assertTrue(
                    "Mismatch at ($x, $y) for $framing: blue ${normal.blue[src]} vs ${flipped.blue[dst]}",
                    kotlin.math.abs(normal.blue[src].toInt() - flipped.blue[dst].toInt()) <= 2,
                )
            }
            // Involution: flipping vertically twice restores the original framing without -0.0f drift.
            val twice = framing.mirroredVertically().mirroredVertically()
            assertEquals(framing.quarterTurns, twice.quarterTurns)
            assertEquals(framing.flipped, twice.flipped)
            assertEquals(framing.left, twice.left, 1e-5f)
            assertEquals(framing.top, twice.top, 1e-5f)
            assertEquals(framing.right, twice.right, 1e-5f)
            assertEquals(framing.bottom, twice.bottom, 1e-5f)
            assertEquals(framing.angle, twice.angle, 1e-5f)
            assertEquals(framing.vertical, twice.vertical, 1e-5f)
            assertEquals(framing.horizontal, twice.horizontal, 1e-5f)
        }

        // Exact data-class equality on default Framing (no -0.0f in vertical/horizontal).
        val once = Framing().mirroredVertically()
        assertEquals(java.lang.Float.floatToRawIntBits(0f), java.lang.Float.floatToRawIntBits(once.vertical))
        assertEquals(java.lang.Float.floatToRawIntBits(0f), java.lang.Float.floatToRawIntBits(once.horizontal))
        assertEquals(Framing(), once.mirroredVertically())
    }

    @Test
    fun cropButtonsFlipSwapGridAndResetCropOnly() {
        val app = RuntimeEnvironment.getApplication()
        val container = app.appContainer
        val folder = File(container.storage.root, "2026/2026-12-23").apply { mkdirs() }
        val photo = File(folder, "CROP.JPG")
        val bitmap = Bitmap.createBitmap(120, 80, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFF406080.toInt()) }
        photo.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 95, it) }
        val id = runBlocking {
            container.database.mediaDao().insert(
                MediaItemEntity(
                    path = photo.absolutePath,
                    fileName = photo.name,
                    kind = MediaKind.PHOTO,
                    sizeBytes = photo.length(),
                    capturedAt = 50_000L,
                    importedAt = 50_000L,
                ),
            )
        }

        val vm = EditorViewModel(app)
        compose.setContent {
            EditorScreen(itemId = id, onClose = {}, viewModel = vm)
        }
        waitUntil { vm.state.value.preview != null && !vm.state.value.loading }

        // Open the Crop tab.
        compose.onNodeWithText("Crop").performScrollTo().performClick()
        waitUntil { vm.state.value.previewView == EditorView.WHOLE }

        // Flip vertically twice restores exact default Framing (no -0.0f) and leaves Reset crop disabled.
        compose.onNodeWithText("Flip vertically").performScrollTo().performClick()
        compose.onNodeWithText("Flip vertically").performScrollTo().performClick()
        assertEquals(Framing(), vm.state.value.edit.framing)
        compose.onNodeWithText("Reset crop").performScrollTo().assertIsNotEnabled()

        // Selecting Original and pressing Swap ratio produces 2:3 inside the picture and switches Original chip to Free.
        compose.onNodeWithText("Original").performScrollTo().performClick()
        compose.onNodeWithText("Original").assertIsSelected()
        compose.onNodeWithText("Swap ratio").performScrollTo().performClick()
        val swapped = vm.state.value.edit.framing
        val keptAfterSwap = swapped.width * 120f / (swapped.height * 80f)
        assertEquals(2f / 3f, keptAfterSwap, 0.01f)
        assertTrue(swapped.fits(120f, 80f))
        compose.onNodeWithText("Original").performScrollTo().assertIsNotSelected()
        compose.onNodeWithText("Free").performScrollTo().assertIsSelected()

        // Pressing the Grid chip cycles through every composition grid label cleanly.
        compose.onNodeWithText("Grid: Thirds").performScrollTo().performClick()
        compose.onNodeWithText("Grid: Golden").performScrollTo().assertIsDisplayed().performClick()
        compose.onNodeWithText("Grid: Diagonal").performScrollTo().assertIsDisplayed().performClick()
        compose.onNodeWithText("Grid: 6×6").performScrollTo().assertIsDisplayed().performClick()
        compose.onNodeWithText("Grid: Off").performScrollTo().assertIsDisplayed().performClick()
        compose.onNodeWithText("Grid: Thirds").performScrollTo().assertIsDisplayed()

        // Rotate 90°, crop to 1:1, then press Reset crop: rectangle returns to full frame while keeping the 90° turn in one undo step.
        compose.onNodeWithText("Rotate 90°").performScrollTo().performClick()
        compose.onNodeWithText("1:1").performScrollTo().performClick()
        val rotatedSquare = vm.state.value.edit.framing
        assertEquals(1, rotatedSquare.quarterTurns)
        assertTrue(rotatedSquare.top > 0.05f || rotatedSquare.left > 0.05f)

        compose.onNodeWithText("Reset crop").performScrollTo().performClick()
        val reset = vm.state.value.edit.framing
        assertEquals(1, reset.quarterTurns)
        assertEquals(0f, reset.left, 1e-4f)
        assertEquals(0f, reset.top, 1e-4f)
        assertEquals(1f, reset.right, 1e-4f)
        assertEquals(1f, reset.bottom, 1e-4f)
        compose.onNodeWithText("Reset crop").performScrollTo().assertIsNotEnabled()

        // Reset crop is a single undo step back to the 1:1 crop.
        vm.undo()
        assertEquals(rotatedSquare, vm.state.value.edit.framing)
        vm.close()
    }

    @Test
    fun cropGridCyclesThroughAllModesAndRendersCleanly() {
        var grid = CropGrid.THIRDS
        val visited = mutableListOf(grid)
        repeat(CropGrid.entries.size) {
            grid = grid.next()
            visited += grid
        }
        assertEquals(CropGrid.THIRDS, visited.last())
        assertEquals(CropGrid.entries.toSet(), visited.toSet())

        val bitmap = Bitmap.createBitmap(80, 60, Bitmap.Config.ARGB_8888).asImageBitmap()
        compose.setContent {
            CropFrame(
                picture = bitmap,
                framing = Framing().largestOf(5f / 4f, 80f, 60f),
                keepShape = true,
                onChange = {},
                onDone = {},
                grid = CropGrid.DIAGONAL,
            )
        }
        compose.waitForIdle()
    }

    private fun waitUntil(timeoutMs: Long = 10_000L, predicate: () -> Boolean) {
        compose.waitUntil(timeoutMs) {
            ShadowLooper.idleMainLooper()
            predicate()
        }
    }
}
