package com.byeonggon.latent.enhance

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The size a picture is shrunk to for a shared copy: the long side exactly as asked, the short one in proportion. */
class SmallerSizeTest {
    @Test
    fun givesTheLongSideExactlyAsAskedEitherWayRound() {
        // A scale in floating point made 3001.9998 of it, so 3001 (Codex's review of PR 68).
        assertEquals(3002 to 2001, smallerSize(6000, 4000, 3002))
        assertEquals(2001 to 3002, smallerSize(4000, 6000, 3002))
        for (side in 100..5999) {
            assertEquals("$side", side, smallerSize(6000, 4000, side)!!.first)
            assertEquals("$side", side, smallerSize(4000, 6000, side)!!.second)
        }
    }

    @Test
    fun keepsTheShortSideInProportionRoundedDown() {
        assertEquals(1080 to 720, smallerSize(3000, 2000, 1080))
        assertEquals(5 to 40, smallerSize(8, 56, 40))
        assertEquals(100 to 1, smallerSize(100_000, 2, 100))
    }

    @Test
    fun leavesAPictureNoLargerThanTheSideAsItIs() {
        assertNull(smallerSize(2048, 1365, 2048))
        assertNull(smallerSize(800, 600, 1080))
        assertEquals(1 to 1, smallerSize(10, 10, 0))
    }
}
