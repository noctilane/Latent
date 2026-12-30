package com.byeonggon.latent.enhance

import org.junit.Assert.assertArrayEquals
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.util.Random
import java.util.concurrent.CancellationException
import java.util.concurrent.atomic.AtomicBoolean

class LinearImageTest {
    /** A picture whose red levels count up along the rows; green and blue are left black. */
    private fun counting(width: Int, height: Int) =
        LinearImage(width, height, ShortArray(width * height) { it.toShort() }, ShortArray(width * height), ShortArray(width * height))

    @Test
    fun shrinksByAveragingBlocksOfPixels() {
        val small = counting(4, 4).downscaled(maxEdge = 2)

        assertEquals(2 to 2, small.width to small.height)
        // The top left block holds 0, 1, 4 and 5.
        assertArrayEquals(shortArrayOf(2, 4, 10, 12), small.red)
    }

    @Test
    fun keepsItsSizeWhenItIsSmallEnoughAlready() {
        val copy = counting(3, 2).downscaled(maxEdge = 8)

        assertEquals(3 to 2, copy.width to copy.height)
        assertArrayEquals(shortArrayOf(0, 1, 2, 3, 4, 5), copy.red)
    }

    @Test
    fun turnsClockwiseByQuarterTurns() {
        // 0 1 2
        // 3 4 5
        val picture = counting(3, 2)

        val once = picture.turned(1)
        assertEquals(2 to 3, once.width to once.height)
        assertArrayEquals(shortArrayOf(3, 0, 4, 1, 5, 2), once.red)
        assertArrayEquals(shortArrayOf(5, 4, 3, 2, 1, 0), picture.turned(2).red)
        assertArrayEquals(shortArrayOf(2, 5, 1, 4, 0, 3), picture.turned(3).red)
        assertArrayEquals(picture.red, picture.turned(4).red)
        assertArrayEquals(picture.red, once.turned(-1).red)
    }

    @Test
    fun aCancelledCoroutineStopsTheRowBandsFromTheOtherCores() {
        // A raw decode asks between bands whether its screen is still there; here only the pool's threads ask.
        val job = Job().apply { cancel() }
        val caller = Thread.currentThread()
        val askedElsewhere = AtomicBoolean()
        val thrown = runCatching {
            forRowBands(4096) { _, _ ->
                // The calling thread takes its time, so that the pool's threads take bands too.
                if (Thread.currentThread() === caller) Thread.sleep(2) else askedElsewhere.set(true).also { job.ensureActive() }
            }
        }.exceptionOrNull()

        assumeTrue("every band ran on the calling thread (one core)", askedElsewhere.get())
        assertTrue("$thrown", thrown is CancellationException)
    }

    @Test
    fun readsEachColourOfFinishedPixels() {
        val picture = LinearImage.fromArgb(intArrayOf(0xFF000000.toInt(), 0xFFFF8000.toInt()), 2, 1)

        assertEquals(0, picture.red[0].toInt())
        assertEquals(LinearImage.MAX_LEVEL, picture.red[1].toInt())
        assertEquals(CameraCurve.levelOfDisplay[0x80], picture.green[1])
        assertEquals(0, picture.blue[1].toInt())
    }

    /** A picture of [width] by [height] pixels with a level of its own in each colour of each, as large as several row bands. */
    private fun scattered(width: Int, height: Int): LinearImage {
        val random = Random(width * 31L + height)
        fun plane() = ShortArray(width * height) { random.nextInt(LinearImage.LEVELS).toShort() }
        return LinearImage(width, height, plane(), plane(), plane())
    }

    private fun LinearImage.at(x: Int, y: Int) = Triple(red[y * width + x], green[y * width + x], blue[y * width + x])

    @Test
    fun turnsAndMirrorsALargePictureOnAllCoresPixelForPixel() {
        // More rows and columns than a band or a square holds, and neither a multiple of them.
        val picture = scattered(301, 203)

        val once = picture.turned(1)
        val twice = picture.turned(2)
        val thrice = picture.turned(3)
        val mirrored = picture.mirrored()
        assertEquals(203 to 301, once.width to once.height)
        assertEquals(203 to 301, thrice.width to thrice.height)
        for (y in 0 until picture.height) for (x in 0 until picture.width) {
            val pixel = picture.at(x, y)
            // Clockwise, what was at the top is on the right.
            if (once.at(picture.height - 1 - y, x) != pixel) fail("once at $x, $y")
            if (twice.at(picture.width - 1 - x, picture.height - 1 - y) != pixel) fail("twice at $x, $y")
            if (thrice.at(y, picture.width - 1 - x) != pixel) fail("thrice at $x, $y")
            if (mirrored.at(picture.width - 1 - x, y) != pixel) fail("mirrored at $x, $y")
        }
    }

    @Test
    fun shrinksALargePictureOnAllCoresAsItDoesOnOne() {
        val picture = scattered(1203, 803)

        val small = picture.downscaled(maxEdge = 300)

        // Five pixels each way to a block, and what is left over at the right and the bottom is not counted.
        assertEquals(240 to 160, small.width to small.height)
        for (y in 0 until small.height) for (x in 0 until small.width) {
            var sum = 0
            for (row in 0 until 5) for (column in 0 until 5) sum += picture.green[(y * 5 + row) * picture.width + x * 5 + column]
            if (small.green[y * small.width + x].toInt() != sum / 25) fail("at $x, $y")
        }
    }

    @Test
    fun aPictureNoLargerThanAskedForIsItselfAndALargerOneIsShrunk() {
        val picture = counting(4, 4)

        assertSame(picture, picture.shrunkTo(maxEdge = 4))
        assertSame(picture, picture.shrunkTo(maxEdge = 9))
        assertArrayEquals(picture.downscaled(maxEdge = 2).red, picture.shrunkTo(maxEdge = 2).red)
        assertArrayEquals(picture.downscaled(maxEdge = 3).red, picture.shrunkTo(maxEdge = 3).red)
    }

    @Test
    fun takesFinishedPixelsOverStripByStripAsItDoesAllAtOnce() {
        val random = Random(5)
        val pixels = IntArray(7 * 5) { random.nextInt() }
        val whole = LinearImage.fromArgb(pixels, 7, 5)

        val byStrips = LinearImage(7, 5)
        // Two rows at a time, and the one that is left.
        for (top in 0 until 5 step 2) {
            val rows = minOf(2, 5 - top)
            byStrips.setFromArgb(pixels.copyOfRange(top * 7, (top + rows) * 7) + IntArray(3), count = rows * 7, at = top * 7)
        }

        assertArrayEquals(whole.red, byStrips.red)
        assertArrayEquals(whole.green, byStrips.green)
        assertArrayEquals(whole.blue, byStrips.blue)
    }
}
