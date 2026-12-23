package com.byeonggon.latent.ui.editor

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import com.byeonggon.latent.enhance.Adjustments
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
class GestureDynamicControlsTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun swipingVignetteAndGrainAcrossZeroKeepsGestureAliveAndSelectionStable() {
        var tab by mutableStateOf(EditorTab.EFFECTS)
        var adjustments by mutableStateOf(Adjustments())
        var doneCount by mutableIntStateOf(0)

        compose.setContent {
            Box(Modifier.size(400.dp, 400.dp).testTag("surface")) {
                GestureLayer(
                    active = true,
                    controls = tab.controlsFor(adjustments),
                    adjustments = adjustments,
                    enabled = true,
                    onAdjust = { control, value -> adjustments = control.setting.set(adjustments, value) },
                    onDone = { doneCount++ },
                ) {
                    Box(Modifier.fillMaxSize())
                }
            }
        }

        val surface = compose.onNodeWithTag("surface")
        compose.onNodeWithText("Texture").assertIsDisplayed()

        // Step vertically down 3 places: Texture (0) -> Clarity (1) -> Dehaze (2) -> Vignette (3).
        surface.performTouchInput {
            down(center)
            // First cross 2 * touchSlop vertically so vertical = true, then move 3 * 40dp down.
            moveBy(Offset(0f, 36f))
            repeat(3) { moveBy(Offset(0f, 40.dp.toPx())) }
            up()
        }
        assertTrue(compose.onAllNodesWithText("Vignette").fetchSemanticsNodes().isNotEmpty())
        assertEquals(0, doneCount)

        // One continuous horizontal swipe left across half the width moves Vignette well past 0f,
        // even though Vignette midpoint and Vignette feather enter the controls list mid-gesture.
        surface.performTouchInput {
            down(center)
            repeat(10) { moveBy(Offset(-width * 0.05f, 0f)) }
            up()
        }
        assertTrue("Expected full horizontal Vignette drag, got ${adjustments.vignette}", adjustments.vignette < -0.4f)
        assertEquals("Expected Texture to stay untouched", 0f, adjustments.texture, 0f)
        assertEquals("Expected onDone once at end of Vignette swipe", 1, doneCount)

        // Stepping down 1 place from Vignette now reaches the newly inserted Vignette midpoint.
        surface.performTouchInput {
            down(center)
            moveBy(Offset(0f, 36f))
            moveBy(Offset(0f, 40.dp.toPx()))
            up()
        }
        // Step down 2 more places: Vignette midpoint (4) -> Vignette feather (5) -> Grain (6).
        surface.performTouchInput {
            down(center)
            moveBy(Offset(0f, 36f))
            repeat(2) { moveBy(Offset(0f, 40.dp.toPx())) }
            up()
        }

        // Swipe Grain right off 0f (inserts Grain size mid-swipe).
        surface.performTouchInput {
            down(center)
            repeat(10) { moveBy(Offset(width * 0.05f, 0f)) }
            up()
        }
        assertTrue("Expected full horizontal Grain drag, got ${adjustments.grain}", adjustments.grain > 0.4f)
        assertEquals(2, doneCount)

        // Swipe Grain left back to 0f (removes Grain size mid-swipe) without resetting selection to Texture.
        surface.performTouchInput {
            down(center)
            repeat(12) { moveBy(Offset(-width * 0.05f, 0f)) }
            up()
        }
        assertEquals(0f, adjustments.grain, 0f)
        assertEquals(0f, adjustments.texture, 0f)
        assertEquals(3, doneCount)

        // A horizontal drag right immediately afterwards still adjusts Grain, not Texture.
        surface.performTouchInput {
            down(center)
            repeat(6) { moveBy(Offset(width * 0.05f, 0f)) }
            up()
        }
        assertTrue("Expected Grain to stay selected after returning to 0f, got ${adjustments.grain}", adjustments.grain > 0.2f)
        assertEquals(0f, adjustments.texture, 0f)
        assertEquals(4, doneCount)

        // Switching to another tool tab resets selection to that tab's first control (Exposure).
        tab = EditorTab.LIGHT
        compose.waitForIdle()
        assertTrue(compose.onAllNodesWithText("Exposure").fetchSemanticsNodes().isNotEmpty())
        surface.performTouchInput {
            down(center)
            repeat(6) { moveBy(Offset(width * 0.05f, 0f)) }
            up()
        }
        assertTrue("Expected Exposure to be adjusted after switching to LIGHT, got ${adjustments.exposure}", adjustments.exposure > 0.2f)
    }
}
