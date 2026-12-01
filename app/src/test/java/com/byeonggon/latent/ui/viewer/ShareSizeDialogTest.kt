package com.byeonggon.latent.ui.viewer

import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** A long side typed in for a shared copy: a whole number in the field's range, or nothing to share yet. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "en-w411dp-h891dp-420dpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ShareSizeDialogTest {
    @get:Rule
    val compose = createComposeRule()

    private val shared = ArrayList<Int>()
    private var dismissed = 0

    private fun show() {
        // The text field's cursor blinks for as long as it has focus: held, the clock lets the test see the dialog idle.
        compose.mainClock.autoAdvance = false
        compose.setContent { ShareSizeDialog(onShare = { shared += it }, onDismiss = { dismissed++ }) }
        compose.mainClock.advanceTimeBy(500)
    }

    @Test
    fun takesOnlyAWholeNumberWithinTheField() {
        assertEquals(1600, ShareSize.parse("1600"))
        assertEquals(1600, ShareSize.parse(" 1600 "))
        assertEquals(ShareSize.MIN, ShareSize.parse(ShareSize.MIN.toString()))
        assertEquals(ShareSize.MAX, ShareSize.parse(ShareSize.MAX.toString()))
        for (text in listOf("", " ", "99", "20001", "0", "-1600", "16.5", "1,600", "1600px", "99999999999999999999")) {
            assertNull("\"$text\"", ShareSize.parse(text))
        }
    }

    @Test
    fun sharesTheSideTypedInKeepingOnlyItsDigits() {
        show()
        compose.onNodeWithText("Share").assertIsNotEnabled()

        compose.onNodeWithTag("share_size").performTextInput("16a00")

        compose.onNodeWithTag("share_size").assertTextContains("1600")
        compose.onNodeWithText("Share").assertIsEnabled().performClick()
        assertEquals(listOf(1600), shared)
    }

    @Test
    fun sharesNothingBelowTheField() {
        show()

        compose.onNodeWithTag("share_size").performTextInput("50")

        compose.onNodeWithText("Share").assertIsNotEnabled()
        compose.onNodeWithText("Cancel").performClick()
        assertEquals(emptyList<Int>(), shared)
        assertEquals(1, dismissed)
    }
}
