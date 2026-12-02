package com.byeonggon.latent.ui.viewer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A long side typed in for a shared copy: a whole number in the field's range, or nothing to share yet. The dialog
 * itself is not shown here: a text field in a dialog never lets Robolectric's Compose rule see the screen idle.
 */
class ShareSizeTest {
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

    /** What the field takes is what is parsed: an edit with anything but digits, or too long, leaves it as it was. */
    @Test
    fun refusesAnEditWholeRatherThanCuttingItDown() {
        for (text in listOf("", "1", "1600", "20000", "99999")) assertTrue("\"$text\"", ShareSize.fieldTakes(text))
        // Pasted, these would have become 165 and 12345 (Codex's review of PR 68).
        for (text in listOf("16.5", "123456", "1,600", "1600px", " 1600", "-1")) assertFalse("\"$text\"", ShareSize.fieldTakes(text))
    }
}
