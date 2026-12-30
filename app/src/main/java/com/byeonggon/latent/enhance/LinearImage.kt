package com.byeonggon.latent.enhance

import java.util.stream.IntStream
import kotlin.math.max
import kotlin.math.min

/**
 * A picture in linear light: for each colour, how bright every pixel is on a scale from 0 (black) to
 * [MAX_LEVEL] (as much as the sensor can take), row by row. Raw files are developed into this and
 * JPEGs are converted to it, so that both kinds of photo are corrected by the same code.
 */
class LinearImage(
    val width: Int,
    val height: Int,
    val red: ShortArray,
    val green: ShortArray,
    val blue: ShortArray,
) {
    constructor(width: Int, height: Int) :
        this(width, height, ShortArray(width * height), ShortArray(width * height), ShortArray(width * height))

    fun copy() = LinearImage(width, height, red.copyOf(), green.copyOf(), blue.copyOf())

    /**
     * This picture itself where it is no larger than [maxEdge] on its long side, and [downscaled] to it otherwise:
     * for a picture that nothing else holds, which needs no copy of its own to be changed.
     */
    fun shrunkTo(maxEdge: Int): LinearImage = if (max(width, height) <= maxEdge) this else downscaled(maxEdge)

    /** A copy no larger than [maxEdge] on its long side, each of its pixels the average of a block of this one's. */
    fun downscaled(maxEdge: Int): LinearImage {
        val block = (max(width, height) + maxEdge - 1) / maxEdge
        if (block <= 1) return LinearImage(width, height, red.copyOf(), green.copyOf(), blue.copyOf())
        val small = LinearImage(max(1, width / block), max(1, height / block))
        val columns = min(block, width)
        val rows = min(block, height)
        forRowBands(small.height) { first, last ->
            for (y in first until last) for (x in 0 until small.width) {
                var sumRed = 0
                var sumGreen = 0
                var sumBlue = 0
                for (row in 0 until rows) {
                    var index = (y * block + row) * width + x * block
                    repeat(columns) {
                        sumRed += red[index]
                        sumGreen += green[index]
                        sumBlue += blue[index]
                        index++
                    }
                }
                val count = rows * columns
                val at = y * small.width + x
                small.red[at] = (sumRed / count).toShort()
                small.green[at] = (sumGreen / count).toShort()
                small.blue[at] = (sumBlue / count).toShort()
            }
        }
        return small
    }

    /** The picture as it is seen when it is stored with [orientation]: mirrored and turned upright, or itself. */
    fun oriented(orientation: Orientation): LinearImage =
        (if (orientation.mirrored) mirrored() else this).turned(orientation.quarterTurns)

    /** A copy mirrored left to right. */
    fun mirrored(): LinearImage {
        val result = LinearImage(width, height)
        forRowBands(height) { first, last ->
            for (y in first until last) {
                val row = y * width
                for (x in 0 until width) {
                    val from = row + width - 1 - x
                    result.red[row + x] = red[from]
                    result.green[row + x] = green[from]
                    result.blue[row + x] = blue[from]
                }
            }
        }
        return result
    }

    /** A copy turned clockwise by [quarterTurns] quarter turns. */
    fun turned(quarterTurns: Int): LinearImage {
        val turns = quarterTurns.mod(4)
        if (turns == 0) return this
        val sideways = turns % 2 == 1
        val result = LinearImage(if (sideways) height else width, if (sideways) width else height)
        // Every picture a camera held upright goes through here: on all cores, and a square of the result at a time.
        // A row of a picture turned on its side comes from a column of this one, a pixel from each of its rows: within
        // a square, those rows are still at hand for the next row of the result.
        forRowBands(result.height) { first, last ->
            forSquares(first, last, result.width) { top, bottom, left, right ->
                for (y in top until bottom) {
                    // Where the result's row begins here, and how far on the next pixel lies.
                    val start: Int
                    val step: Int
                    when (turns) {
                        1 -> { start = (height - 1) * width + y; step = -width }
                        2 -> { start = (height - 1 - y) * width + width - 1; step = -1 }
                        else -> { start = width - 1 - y; step = width }
                    }
                    var from = start + left * step
                    var to = y * result.width + left
                    repeat(right - left) {
                        result.red[to] = red[from]
                        result.green[to] = green[from]
                        result.blue[to] = blue[from]
                        to++
                        from += step
                    }
                }
            }
        }
        return result
    }

    /**
     * Sets [count] pixels from index [at] on from the first [count] of [pixels], as [fromArgb] reads them: a large
     * picture is taken over strip by strip, without all of its pixels held a second time.
     */
    fun setFromArgb(pixels: IntArray, count: Int, at: Int) {
        val level = CameraCurve.levelOfDisplay
        for (index in 0 until count) {
            val pixel = pixels[index]
            red[at + index] = level[(pixel ushr 16) and 0xFF]
            green[at + index] = level[(pixel ushr 8) and 0xFF]
            blue[at + index] = level[pixel and 0xFF]
        }
    }

    companion object {
        const val LEVELS = 1 shl 14
        const val MAX_LEVEL = LEVELS - 1

        /**
         * Takes finished sRGB pixels back to the light they were made from, assuming the camera's
         * rendering. Rendering the result unchanged gives exactly the same pixels again.
         */
        fun fromArgb(pixels: IntArray, width: Int, height: Int): LinearImage =
            LinearImage(width, height).also { it.setFromArgb(pixels, width * height, at = 0) }
    }
}

/**
 * Runs [work] on bands of rows on all processor cores at once, and returns when every row is done.
 * Whole pictures are too much for one core to keep up with a moving slider.
 */
internal fun forRowBands(rows: Int, work: (from: Int, until: Int) -> Unit) {
    // More bands than cores, so that a slow core does not hold up the rest with its share.
    val bands = min(rows / MIN_ROWS_PER_BAND, Runtime.getRuntime().availableProcessors() * BANDS_PER_CORE)
    if (bands <= 1) {
        work(0, rows)
        return
    }
    IntStream.range(0, bands).parallel().forEach { band ->
        work((rows.toLong() * band / bands).toInt(), (rows.toLong() * (band + 1) / bands).toInt())
    }
}

/**
 * Visits the rows from [first] up to [last] of a picture [width] pixels wide in squares of [SQUARE] pixels: for work
 * that reads another picture across its rows, which the processor keeps at hand only so far.
 */
internal inline fun forSquares(first: Int, last: Int, width: Int, visit: (top: Int, bottom: Int, left: Int, right: Int) -> Unit) {
    var top = first
    while (top < last) {
        val bottom = min(last, top + SQUARE)
        var left = 0
        while (left < width) {
            val right = min(width, left + SQUARE)
            visit(top, bottom, left, right)
            left = right
        }
        top = bottom
    }
}

/** 64 by 64 pixels of three colours, read and written, are 48 kB: within the cache next to a core of any phone the app runs on. */
private const val SQUARE = 64
private const val MIN_ROWS_PER_BAND = 16
private const val BANDS_PER_CORE = 4
