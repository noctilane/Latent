package com.byeonggon.latent.enhance

import com.byeonggon.latent.raw.ArwImage
import com.byeonggon.latent.raw.LensCorrection
import com.byeonggon.latent.raw.LensProfile
import com.byeonggon.latent.raw.RawDeveloper
import com.byeonggon.latent.raw.SonyArw
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.lang.management.ManagementFactory
import java.util.Random
import java.util.zip.CRC32

/**
 * How long each step of a 24-megapixel picture's way takes on this computer's processor, how much it allocates, and
 * a checksum of what it makes: for a change that is to make a step faster or smaller and no pixel different. Prints
 * `TIME step milliseconds megabytes` (the best of three) and `SUM step checksum`; compare two runs.
 *
 * Not a phone's times, and the GPU's work is left to the processor. Run with `LATENT_PIPELINE_TIMING` set:
 * `LATENT_PIPELINE_TIMING=1 ./gradlew testDebugUnitTest --tests '*PipelineTimingTest' -i | grep -E 'TIME|SUM'`.
 */
class PipelineTimingTest {
    // Asked for only when measuring: not every JVM has this bean.
    private val threads by lazy { ManagementFactory.getThreadMXBean() as com.sun.management.ThreadMXBean }

    /** What every thread has allocated so far: the row bands' work is on the pool's threads. */
    private fun allocated(): Long = threads.getThreadAllocatedBytes(threads.allThreadIds).filter { it > 0 }.sum()

    private fun <T> timed(step: String, runs: Int = 3, work: () -> T): T = timed(step, runs, {}) { work() }

    /** Times [work] on what [fresh] makes before each run, outside the time: for work that changes what it is given. */
    private fun <S, T> timed(step: String, runs: Int = 3, fresh: () -> S, work: (S) -> T): T {
        var best = Long.MAX_VALUE
        var bytes = 0L
        var made: T? = null
        repeat(runs) {
            made = null
            val given = fresh()
            System.gc()
            val before = allocated()
            val started = System.nanoTime()
            made = work(given)
            best = minOf(best, System.nanoTime() - started)
            bytes = allocated() - before
        }
        println("TIME %-34s %6d ms %8.1f MB".format(step, best / 1_000_000, bytes / 1048576.0))
        return made!!
    }

    private fun sum(step: String, vararg planes: ShortArray) {
        val sum = CRC32()
        for (plane in planes) for (value in plane) {
            sum.update(value.toInt() and 0xFF)
            sum.update(value.toInt() shr 8 and 0xFF)
        }
        println("SUM %s %d".format(step, sum.value))
    }

    private fun sum(step: String, image: LinearImage) = sum(step, image.red, image.green, image.blue)

    private fun sum(step: String, pixels: IntArray) {
        val sum = CRC32()
        for (pixel in pixels) {
            sum.update(pixel and 0xFF)
            sum.update(pixel shr 8 and 0xFF)
            sum.update(pixel shr 16 and 0xFF)
        }
        println("SUM %s %d".format(step, sum.value))
    }

    /** A sensor's picture of slopes, checks and noise, held on its side, with a lens to straighten. */
    private fun scene(width: Int, height: Int): ArwImage {
        val sensor = ShortArray(width * height)
        var seed = 12345L
        for (y in 0 until height) for (x in 0 until width) {
            seed = seed * 6364136223846793005L + 1442695040888963407L
            val noise = ((seed ushr 40) and 0xFF).toInt() - 128
            val check = if ((x / 97 + y / 61) % 2 == 0) 2500 else 0
            val shade = 600 + (x * 9000L / width).toInt() + check + (y * 3000L / height).toInt()
            val colour = when ((y and 1) * 2 + (x and 1)) {
                0 -> 0.55f
                3 -> 0.7f
                else -> 1f
            }
            sensor[y * width + x] = (512 + shade * colour + noise).toInt().coerceIn(0, 16383).toShort()
        }
        return ArwImage(
            width, height, 12, 12, width - 24, height - 24, 512, 16383, floatArrayOf(2.1f, 1f, 1.6f),
            floatArrayOf(1.6f, -0.45f, -0.15f, -0.2f, 1.5f, -0.3f, 0.02f, -0.5f, 1.48f), 1.1f,
            LensProfile(IntArray(16) { -it * it * 3 }, IntArray(16) { it * 40 }, IntArray(16) { -it * 30 }), 6, sensor,
        )
    }

    @Test
    fun timesTheStepsOfAFullSizePicture() {
        assumeTrue("LATENT_PIPELINE_TIMING is not set", System.getenv("LATENT_PIPELINE_TIMING") != null)
        val tone = ToneRenderer.useGraphicsProcessor
        val detail = DetailFilter.useGraphicsProcessor
        ToneRenderer.useGraphicsProcessor = false
        DetailFilter.useGraphicsProcessor = false
        try {
            val raw = scene(6024, 4024)
            // Once unmeasured, for the classes to be loaded.
            RawDeveloper.developPreview(raw, 2)

            // Any bytes are blocks of a Sony picture.
            val packed = ByteArray(6048 * 4024).also { Random(7).nextBytes(it) }
            val curve = SonyArw.toneCurve(intArrayOf(8000, 10400, 12900, 14100))
            sum("unpacked", timed("Sony ARW unpacked") { SonyArw.decode(packed, 0, 6048, 4024, curve) })

            val developed = timed("developed") { RawDeveloper.develop(raw) }
            sum("developed", developed)
            sum("developed small", timed("developed small") { RawDeveloper.developPreview(raw, 1) })
            // Straightened in place: each run is given the developed picture anew, and the steps after it one
            // that was straightened once.
            val full = timed("lens straightened", fresh = developed::copy) { picture ->
                picture.also { LensCorrection(raw.lens!!, it.width, it.height).straighten(it) }
            }
            sum("lens straightened", full)
            sum("turned", timed("turned upright") { full.oriented(Orientation.ofExif(6)) })
            sum("mirrored", timed("mirrored") { full.mirrored() })
            val cut = Framing(left = 0.1f, top = 0.1f, right = 0.9f, bottom = 0.9f)
            sum("cut", timed("cut") { full.framedAs(cut).image })
            sum("framed turned", timed("framed with a quarter turn") { full.framedAs(Framing(quarterTurns = 1)).image })
            val levelled = Framing(angle = 3f, left = 0.05f, top = 0.05f, right = 0.95f, bottom = 0.95f)
            sum("levelled", timed("levelled by 3 degrees") { full.framedAs(levelled).image })
            val overview = timed("shrunk to the overview") { full.downscaled(ToneRenderer.OVERVIEW_EDGE) }
            sum("overview", overview)
            sum("halved", timed("halved") { full.downscaled(maxOf(full.width, full.height) / 2) })
            timed("not shrunk, copied") { full.downscaled(100_000) }
            timed("not shrunk, itself") { full.shrunkTo(100_000) }

            val pixels = timed("tones, no adjustment") { ToneRenderer(PhotoEdit(), overview).render(full) }
            sum("tones", pixels)
            val adjusted = PhotoEdit(
                Adjustments(exposure = 0.3f, contrast = 0.2f, highlights = -0.5f, shadows = 0.4f, clarity = 0.3f, vibrance = 0.3f, vignette = -0.3f, grain = 0.2f),
            )
            sum("tones adjusted", timed("tones, adjusted") { ToneRenderer(adjusted, overview).render(full) })

            val sharpening = Adjustments(sharpening = 0.5f)
            sum("sharpened", timed("sharpened") { DetailFilter(sharpening, 1f).apply(pixels, full.width, full.height) })
            val cleaning = Adjustments(sharpening = 0.4f, noiseReduction = 0.5f, colorNoiseReduction = 0.5f, texture = 0.3f)
            sum("cleaned", timed("noise, colour noise, texture", runs = 2) { DetailFilter(cleaning, 1f).apply(pixels, full.width, full.height) })
            sum("glow", timed("glow", runs = 2) { DetailFilter(Adjustments(glow = 0.5f), 1f).apply(pixels, full.width, full.height) })
            sum("from pixels", timed("made linear from pixels") { LinearImage.fromArgb(pixels, full.width, full.height) })
        } finally {
            ToneRenderer.useGraphicsProcessor = tone
            DetailFilter.useGraphicsProcessor = detail
        }
    }
}
