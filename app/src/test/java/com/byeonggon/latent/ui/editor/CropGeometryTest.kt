package com.byeonggon.latent.ui.editor

import android.graphics.Bitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.test.junit4.v2.createComposeRule
import com.byeonggon.latent.enhance.Framing
import com.byeonggon.latent.enhance.LinearImage
import com.byeonggon.latent.enhance.framedAs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CropGeometryTest {
    @get:Rule
    val compose = createComposeRule()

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
            // Involution: flipping vertically twice restores the original framing.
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
    }

    @Test
    fun swapRatioInvertsKeptAspectRatioCleanly() {
        val width = 120f
        val height = 80f
        // Start with 5:4 landscape crop on a 3:2 landscape photo.
        val landscape = Framing().largestOf(5f / 4f, width, height)
        val keptLandscape = landscape.width * width / (landscape.height * height)
        assertEquals(5f / 4f, keptLandscape, 0.01f)

        // Swapping ratio produces 4:5 portrait crop.
        val portrait = landscape.largestOf(1f / keptLandscape, width, height)
        val keptPortrait = portrait.width * width / (portrait.height * height)
        assertEquals(4f / 5f, keptPortrait, 0.01f)
        assertTrue(portrait.fits(width, height))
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
}
