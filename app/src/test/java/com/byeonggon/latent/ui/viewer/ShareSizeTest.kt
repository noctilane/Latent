package com.byeonggon.latent.ui.viewer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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
}
