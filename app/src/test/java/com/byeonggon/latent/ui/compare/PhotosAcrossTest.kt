package com.byeonggon.latent.ui.compare

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PhotosAcrossTest {
    @Test
    fun twoStandSideBySideOnlyWhereTheWindowIsWide() {
        assertEquals(1, photosAcross(1, wide = false))
        assertEquals(1, photosAcross(2, wide = false))
        assertEquals(2, photosAcross(2, wide = true))
        assertEquals(2, photosAcross(4, wide = false))
        assertEquals(2, photosAcross(4, wide = true))
    }

    @Test
    fun aSurveyFitsItsWindowInAtMostFourRows() {
        for (count in 1..MOST_SURVEYED) {
            for (wide in listOf(false, true)) {
                val across = photosAcross(count, wide)
                val rows = (count + across - 1) / across
                assertTrue("$count photos, wide $wide: $across across in $rows rows", rows <= if (wide) 3 else 4)
                // No row more than needed: one photo fewer across would not fit the same rows.
                assertTrue("$count photos, wide $wide", across == 1 || (count + across - 2) / (across - 1) > rows || count <= across)
            }
        }
        assertEquals(3, photosAcross(MOST_SURVEYED, wide = false))
        assertEquals(4, photosAcross(MOST_SURVEYED, wide = true))
    }
}
