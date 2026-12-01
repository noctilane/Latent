package com.byeonggon.latent.raw

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.EOFException
import java.io.IOException

class JpegXlTest {
    private val file = JpegXlTest::class.java.getResourceAsStream("/raw/groups.jxl")!!.use { it.readBytes() }

    /** steps.py: several groups and one colour transform over the frame, as a Galaxy writes a strip. */
    private val steps = JpegXlTest::class.java.getResourceAsStream("/raw/steps.jxl")!!.use { it.readBytes() }

    private fun stepsSample(x: Int, y: Int, channel: Int) = when (channel) {
        0 -> (x / 16) * 300 + (y / 16) * 200
        1 -> (x / 32 + y / 8) * 150 + 77
        else -> 50000 - (x / 8) * 100 - (y / 64) * 1000
    }

    private fun decode(bytes: ByteArray): ShortArray {
        val into = ShortArray(WIDTH * HEIGHT * 3)
        JpegXl.decode(bytes, 0, bytes.size, into, WIDTH, HEIGHT, 0, 0, WIDTH, HEIGHT, channels = 3, bits = 16)
        return into
    }

    @Test
    fun readsASeveralGroupPictureSampleBySample() {
        val samples = decode(file)

        // The picture groups.py writes: smooth ramps and steps, in groups of their own.
        for ((x, y) in listOf(0 to 0, 599 to 519, 300 to 260, 17 to 411)) {
            val at = (y * WIDTH + x) * 3
            assertEquals("red at $x, $y", x * 5 + y * 3, samples[at].toInt())
            assertEquals("green at $x, $y", x * 2 + y * 7 + (x / 8) * (y / 8) % 50, samples[at + 1].toInt())
            assertEquals("blue at $x, $y", (x / 16 + y / 16) * 40, samples[at + 2].toInt())
        }
    }

    /** Cut short, the stream used to leave the decoder waiting for a group that never came; a limit makes that a failure. */
    @Test(timeout = 30_000)
    fun refusesAPictureCutShortInsteadOfWaitingForIt() {
        for (kept in listOf(file.size / 4, file.size * 2 / 3, file.size - 1)) {
            val error = assertThrows("kept $kept", IOException::class.java) { decode(file.copyOf(kept)) }
            assertEquals("Damaged JPEG XL data", error.message)
        }
    }

    /**
     * A Galaxy S26 stores the 24 megapixels of an Expert RAW picture in one strip: one frame, which jxlatte's own
     * decode holds whole three times over in 32-bit samples, more than a phone gives the app. By groups, no piece
     * is larger than a group, and the pieces are the picture once over.
     */
    @Test
    fun handsAPictureOverGroupByGroupInsteadOfHoldingItsFrame() {
        for ((stream, width, height) in listOf(Triple(file, WIDTH, HEIGHT), Triple(steps, STEPS_WIDTH, STEPS_HEIGHT))) {
            val given = IntArray(width * height)
            var pieces = 0
            val byGroups = JpegXl.decodeGroups(stream, 0, stream.size) { top, left, samples ->
                pieces++
                assertEquals(3, samples.size)
                for (plane in samples) {
                    assertTrue("a piece of ${plane.size} rows", plane.size in 1..GROUP)
                    for (row in plane) assertTrue("a piece ${row.size} across", row.size in 1..GROUP && row.size == samples[0][0].size)
                    assertEquals(samples[0].size, plane.size)
                }
                for (y in samples[0].indices) for (x in samples[0][y].indices) given[(top + y) * width + left + x]++
            }

            assertTrue(byGroups)
            assertEquals(((width + GROUP - 1) / GROUP) * ((height + GROUP - 1) / GROUP), pieces)
            assertTrue("every pixel once", given.all { it == 1 })
        }
    }

    /**
     * vast.py: 134 megapixels of one colour in 71 kB. Held whole by the codec, as every frame was, it needs more
     * than the 2 GB these tests are given (app/build.gradle.kts), as the 24 megapixels of a Galaxy S26's strip need
     * more than a phone's 512 MB; by groups the codec's memory does not grow with the picture. Read as a padded tile
     * of a small picture, so that the samples kept do not count.
     */
    @Test
    fun readsAPictureTooLargeToHoldAsOneFrame() {
        val vast = JpegXlTest::class.java.getResourceAsStream("/raw/vast.jxl")!!.use { it.readBytes() }
        val into = ShortArray(8 * 8 * 3)

        JpegXl.decode(vast, 0, vast.size, into, 8, 8, 0, 0, 16384, 8192, channels = 3, bits = 16)

        assertEquals(List(8 * 8) { listOf(1000, 2000, 50000) }.flatten(), into.map { it.toInt() and 0xFFFF })
    }

    @Test
    fun readsAPictureWhoseColoursAreTransformedForTheWholeFrame() {
        val into = ShortArray(STEPS_WIDTH * STEPS_HEIGHT * 3)
        JpegXl.decode(steps, 0, steps.size, into, STEPS_WIDTH, STEPS_HEIGHT, 0, 0, STEPS_WIDTH, STEPS_HEIGHT, channels = 3, bits = 16)

        // Every sample, those above a signed short's range included: the groups meet at 256, and the blue runs from 50000 down.
        for (y in 0 until STEPS_HEIGHT) for (x in 0 until STEPS_WIDTH) for (channel in 0 until 3) {
            val stored = into[(y * STEPS_WIDTH + x) * 3 + channel].toInt() and 0xFFFF
            if (stored != stepsSample(x, y, channel)) assertEquals("channel $channel at $x, $y", stepsSample(x, y, channel), stored)
        }
    }

    @Test
    fun putsATileReadByGroupsWhereItBelongsInThePicture() {
        // The second of two tiles side by side, the picture ending 20 pixels and 10 rows short of the tile.
        val width = 2 * STEPS_WIDTH - 20
        val height = STEPS_HEIGHT - 10
        val into = ShortArray(width * height * 3)
        JpegXl.decode(steps, 0, steps.size, into, width, height, STEPS_WIDTH, 0, STEPS_WIDTH, STEPS_HEIGHT, channels = 3, bits = 16)

        for (y in 0 until height) for (x in 0 until width) for (channel in 0 until 3) {
            val stored = into[(y * width + x) * 3 + channel].toInt() and 0xFFFF
            val expected = if (x < STEPS_WIDTH) 0 else stepsSample(x - STEPS_WIDTH, y, channel)
            if (stored != expected) assertEquals("channel $channel at $x, $y", expected, stored)
        }
    }

    /** What is not a picture in several lossless groups is read as before, whole: here one group, as the smallest tiles are. */
    @Test
    fun leavesAPictureOfOneGroupToTheWholeDecode() {
        val small = JpegXlTest::class.java.getResourceAsStream("/raw/linear-192-380-264.jxl")!!.use { it.readBytes() }
        var pieces = 0

        assertFalse(JpegXl.decodeGroups(small, 0, small.size) { _, _, _ -> pieces++ })
        assertEquals(0, pieces)

        val into = ShortArray(32 * 24 * 3)
        JpegXl.decode(small, 0, small.size, into, 32, 24, 0, 0, 32, 24, channels = 3, bits = 16)
        // linear-192-380-264.py: the levels of the active area, away from its gradient.
        assertEquals(listOf(192 + 64, 380 + 72, 264 + 80), into.slice((12 * 32 + 20) * 3 until (12 * 32 + 20) * 3 + 3).map { it.toInt() })
    }

    @Test(timeout = 30_000)
    fun refusesAPictureOfTransformedGroupsCutShort() {
        for (kept in listOf(100, steps.size / 2, steps.size - 1)) {
            val into = ShortArray(STEPS_WIDTH * STEPS_HEIGHT * 3)
            val error = assertThrows("kept $kept", IOException::class.java) {
                JpegXl.decode(steps.copyOf(kept), 0, kept, into, STEPS_WIDTH, STEPS_HEIGHT, 0, 0, STEPS_WIDTH, STEPS_HEIGHT, channels = 3, bits = 16)
            }
            assertEquals("Damaged JPEG XL data", error.message)
        }
    }

    /**
     * profile.py: steps.jxl's picture behind a header that embeds an ICC profile. The samples do not use the profile,
     * so the groups are read as without one; but with one bit of the profile's commands flipped, which libjxl and
     * jxlatte's whole decode refuse ("Illegal ICC Tag Code") while the groups still decode, the stream is refused.
     */
    @Test
    fun readsAPictureWithAnEmbeddedProfileByGroupsButRefusesADamagedProfile() {
        val profile = JpegXlTest::class.java.getResourceAsStream("/raw/profile.jxl")!!.use { it.readBytes() }
        var pieces = 0
        assertTrue(JpegXl.decodeGroups(profile, 0, profile.size) { _, _, _ -> pieces++ })
        assertEquals(((STEPS_WIDTH + GROUP - 1) / GROUP) * ((STEPS_HEIGHT + GROUP - 1) / GROUP), pieces)
        val into = ShortArray(STEPS_WIDTH * STEPS_HEIGHT * 3)
        JpegXl.decode(profile, 0, profile.size, into, STEPS_WIDTH, STEPS_HEIGHT, 0, 0, STEPS_WIDTH, STEPS_HEIGHT, channels = 3, bits = 16)
        for (y in 0 until STEPS_HEIGHT) for (x in 0 until STEPS_WIDTH) for (channel in 0 until 3) {
            val stored = into[(y * STEPS_WIDTH + x) * 3 + channel].toInt() and 0xFFFF
            if (stored != stepsSample(x, y, channel)) assertEquals("channel $channel at $x, $y", stepsSample(x, y, channel), stored)
        }

        val damaged = profile.copyOf().also { it[50] = (it[50].toInt() xor 0x80).toByte() }
        assertThrows(IOException::class.java) { JpegXl.decodeGroups(damaged, 0, damaged.size) { _, _, _ -> } }
        val error = assertThrows(IOException::class.java) {
            JpegXl.decode(damaged, 0, damaged.size, ShortArray(STEPS_WIDTH * STEPS_HEIGHT * 3), STEPS_WIDTH, STEPS_HEIGHT, 0, 0, STEPS_WIDTH, STEPS_HEIGHT, channels = 3, bits = 16)
        }
        assertEquals("Damaged JPEG XL data", error.message)
    }

    /** A runtime exception of the group path alone does not lose a stream: it is read whole, to the same samples. */
    @Test
    fun readsAStreamWholeWhenTheGroupPathTripsOverIt() {
        val into = ShortArray(STEPS_WIDTH * STEPS_HEIGHT * 3)
        JpegXl.decode(steps, 0, steps.size, into, STEPS_WIDTH, STEPS_HEIGHT, 0, 0, STEPS_WIDTH, STEPS_HEIGHT, channels = 3, bits = 16) { _, _, _, sink ->
            sink.accept(0, 0, Array(3) { Array(4) { IntArray(4) { 7 } } })
            throw ArrayIndexOutOfBoundsException("a slip of the group path")
        }

        for (y in 0 until STEPS_HEIGHT) for (x in 0 until STEPS_WIDTH) for (channel in 0 until 3) {
            val stored = into[(y * STEPS_WIDTH + x) * 3 + channel].toInt() and 0xFFFF
            if (stored != stepsSample(x, y, channel)) assertEquals("channel $channel at $x, $y", stepsSample(x, y, channel), stored)
        }
    }

    /** A stream the group path finds damaged is not read a second time, whole, at twice the memory: it is refused. */
    @Test
    fun doesNotReadWholeAStreamTheGroupPathFindsDamaged() {
        val into = ShortArray(STEPS_WIDTH * STEPS_HEIGHT * 3)
        val error = assertThrows(IOException::class.java) {
            JpegXl.decode(steps, 0, steps.size, into, STEPS_WIDTH, STEPS_HEIGHT, 0, 0, STEPS_WIDTH, STEPS_HEIGHT, channels = 3, bits = 16) { _, _, _, _ ->
                throw EOFException("cut short")
            }
        }
        assertEquals("Damaged JPEG XL data", error.message)
        assertTrue("nothing read whole", into.all { it.toInt() == 0 })
    }

    @Test
    fun checksTheSameOrientedDimensionsAsTheCodecOutput() {
        // Header only: encoded 600x520, orientation 6, RGB16; no frame data is needed for preflight.
        val header = listOf(255, 10, 58, 16, 232, 74, 88, 248, 137, 9).map(Int::toByte).toByteArray()
        JpegXl.checkSize(header, 0, header.size, 520..520, 600..600, channels = 3)
    }

    @Test
    fun acceptsAnEdgeTileWithPaddedSamplesOutsideThePicture() {
        val into = ShortArray(590 * 510 * 3)
        JpegXl.decode(file, 0, file.size, into, 590, 510, 0, 0, 600, 520, channels = 3, bits = 16)
        val last = (590 * 510 - 1) * 3
        assertEquals(listOf(4472, 4790, 2680), into.slice(last until last + 3).map { it.toInt() })
    }

    @Test
    fun refusesAPictureLargerThanItsDngTile() {
        val into = ShortArray(32 * 24 * 3)
        assertThrows(IOException::class.java) {
            JpegXl.decode(file, 0, file.size, into, 32, 24, 0, 0, 32, 24, channels = 3, bits = 16)
        }
        assertTrue(into.all { it == 0.toShort() })
    }

    @Test
    fun refusesWhatIsNotJpegXl() {
        assertThrows(IOException::class.java) { decode(ByteArray(300) { it.toByte() }) }
    }

    private companion object {
        const val WIDTH = 600
        const val HEIGHT = 520
        const val STEPS_WIDTH = 300
        const val STEPS_HEIGHT = 260

        /** The side of a group in both pictures: jxlatte's FrameHeader.groupDim for group_size_shift 1, libjxl's default. */
        const val GROUP = 256
    }
}
