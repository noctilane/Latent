package com.byeonggon.latent.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.core.graphics.scale
import com.byeonggon.latent.data.db.MediaKind
import com.byeonggon.latent.enhance.Developed
import com.byeonggon.latent.enhance.Healing
import com.byeonggon.latent.enhance.PhotoEdit
import com.byeonggon.latent.enhance.PhotoEnhancer
import com.byeonggon.latent.enhance.framedAs
import com.byeonggon.latent.enhance.renderedBitmap
import com.byeonggon.latent.raw.RawCache
import com.byeonggon.latent.raw.RawRenderer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.util.UUID
import java.util.concurrent.Executors
import kotlin.math.max
import kotlin.math.min

/**
 * Small copies of the library's photos for the grid, kept in the app's cache. Filling a cell from a
 * 24-megapixel JPEG takes about a fifth of a second on the phone, more than a scrolling grid can
 * wait; a stored thumbnail takes a few milliseconds. A camera JPEG's own preview makes the thumbnail
 * almost as quickly; any other photo is decoded at a fraction of its size, once.
 */
class Thumbnails(
    context: Context,
    private val rawCache: RawCache = RawCache(),
) {
    private val folder = File(context.cacheDir, "thumbnails")

    // Thumbnails are made on one thread of low priority, so that making them never takes more than a
    // core from the grid and the editor. It loads classes the way the app's own code does.
    private val maker = Executors.newSingleThreadExecutor { work ->
        Thread(work, "thumbnails").apply {
            isDaemon = true
            priority = Thread.MIN_PRIORITY
            contextClassLoader = Thumbnails::class.java.classLoader
        }
    }.asCoroutineDispatcher()

    /**
     * Where the thumbnail of the photo at [path] goes; a photo replaced by an edit changes size, and so
     * name. Including [edit] in the cache key also prevents stale thumbnails when an edit produces an
     * identical file size or is stored solely as settings.
     */
    fun fileFor(path: String, sizeBytes: Long, edit: String? = null): File =
        File(folder, UUID.nameUUIDFromBytes("$path#$sizeBytes${edit?.let { "#$it" } ?: ""}".toByteArray()).toString() + ".jpg")

    /**
     * The thumbnail of [photo], made first if there is none yet; null if the photo cannot be decoded.
     * When [applyEdit] is true and [edit] is non-null, renders with the edit settings applied and
     * never falls back to caching an unedited thumbnail under the edited key.
     */
    suspend fun of(
        photo: File,
        sizeBytes: Long,
        edit: String? = null,
        applyEdit: Boolean = edit != null,
        raw: Boolean = false,
    ): File? {
        val thumbnail = fileFor(photo.path, sizeBytes, edit)
        if (thumbnail.exists()) return thumbnail
        val parsed = if (applyEdit) PhotoEdit.fromJson(edit) else null
        if (applyEdit && edit != null && parsed == null) return null
        val job = currentCoroutineContext()[Job]
        val checkCancelled: () -> Unit = { job?.ensureActive() }
        return withContext(maker) { make(photo, thumbnail, parsed, raw, checkCancelled) }
    }

    // One at a time: a raw file being developed takes much of the app's memory, and a screen asks for several at once.
    private val drawing = Mutex()

    /**
     * The photo drawn for a place on the screen whose short side is [shortSide] pixels: from the same picture as its
     * thumbnail (what the camera put inside a raw file, or the photo with [edit] applied) but as large as the place,
     * up to [MOST_DRAWN], and kept nowhere. For a photo that is not shown as its file is, where photos are set side
     * by side to be told apart by their detail. Null if it cannot be drawn.
     *
     * Not on the thumbnails' thread, which is slow on purpose and has the library's thumbnails to make: what the
     * person is looking at does not wait for those.
     *
     * A place no larger than a thumbnail is given the thumbnail the library has made of the photo, if [sizeBytes]
     * says which that is: drawn again, the photo would be the same picture, after the same wait as the first time.
     */
    suspend fun drawn(photo: File, edit: String?, applyEdit: Boolean, raw: Boolean, shortSide: Int, sizeBytes: Long? = null): Bitmap? {
        val parsed = if (applyEdit) PhotoEdit.fromJson(edit) else null
        if (applyEdit && edit != null && parsed == null) return null
        val side = shortSide.coerceIn(SHORT_SIDE, MOST_DRAWN)
        val job = currentCoroutineContext()[Job]
        val checkCancelled: () -> Unit = { job?.ensureActive() }
        return withContext(Dispatchers.Default) {
            // Before its turn: reading a small file waits for no other photo's development.
            if (side == SHORT_SIDE && sizeBytes != null) made(photo, sizeBytes, edit)?.let { return@withContext it }
            drawing.withLock {
                // The place may be gone by the time its turn comes.
                checkCancelled()
                try {
                    // An edited photo comes larger than asked for, as its thumbnail does: here that is much to keep.
                    if (parsed != null) edited(photo, parsed, raw, checkCancelled, side)?.let { shrunk(it, side) } else decode(photo, raw, checkCancelled, side)
                } catch (e: OutOfMemoryError) {
                    // Larger than a thumbnail, it may not fit where the thumbnail does: the thumbnail is shown then.
                    null
                }
            }
        }
    }

    /**
     * The thumbnail the library has made of [photo], as a picture; null if it has made none, or it cannot be read.
     * None is made here.
     */
    fun made(photo: File, sizeBytes: Long, edit: String?): Bitmap? {
        val thumbnail = fileFor(photo.path, sizeBytes, edit)
        if (!thumbnail.exists()) return null
        return try {
            BitmapFactory.decodeFile(thumbnail.path)
        } catch (e: OutOfMemoryError) {
            null
        }
    }

    private fun make(
        photo: File,
        thumbnail: File,
        edit: PhotoEdit?,
        raw: Boolean,
        checkCancelled: () -> Unit,
    ): File? {
        // Another request for the same photo may have made it while this one waited its turn.
        if (thumbnail.exists()) return thumbnail
        val bitmap = if (edit != null) edited(photo, edit, raw, checkCancelled) else decode(photo, raw, checkCancelled)
        if (bitmap == null) return null
        try {
            folder.mkdirs()
            // Made under a name of its own: the grid may ask for the same photo twice at once.
            val part = File.createTempFile("thumbnail", ".part", folder)
            try {
                part.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, QUALITY, it) }
                if (!part.renameTo(thumbnail) && !thumbnail.exists()) return null
            } finally {
                part.delete()
            }
        } catch (e: IOException) {
            return null
        } finally {
            bitmap.recycle()
        }
        return thumbnail
    }

    /** The photo edited as [edit] says, with about [shortSide] pixels on its short side; null if that cannot be drawn. */
    private fun edited(photo: File, edit: PhotoEdit, raw: Boolean, checkCancelled: () -> Unit, shortSide: Int = SHORT_SIDE): Bitmap? = try {
        if (raw) {
            renderRaw(photo, edit, checkCancelled, shortSide)
        } else {
            PhotoEnhancer.preview(photo, edit, shortSide * 2)
        }
    } catch (e: IOException) {
        null
    } catch (e: OutOfMemoryError) {
        null
    }

    /** Drops the thumbnails of photos that are no longer as they were, given the files that should have one. */
    fun keepOnly(wanted: Collection<File>) {
        val names = wanted.mapTo(HashSet()) { it.name }
        folder.listFiles()?.forEach { if (it.name !in names) it.delete() }
    }

    private fun decode(photo: File, raw: Boolean, checkCancelled: () -> Unit, shortSide: Int = SHORT_SIDE): Bitmap? {
        val preview = MpfPreview.of(photo)
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        val boundsOk = try {
            if (preview != null) BitmapFactory.decodeByteArray(preview, 0, preview.size, bounds) else BitmapFactory.decodeFile(photo.path, bounds)
            bounds.outWidth > 0 && bounds.outHeight > 0
        } catch (_: RuntimeException) {
            false
        }
        if (!boundsOk) {
            return if (raw || MediaKind.fromFile(photo) == MediaKind.RAW) {
                renderRaw(photo, PhotoEdit(), checkCancelled, shortSide)
            } else {
                null
            }
        }
        var sample = 1
        while (min(bounds.outWidth, bounds.outHeight) / (sample * 2) >= shortSide) sample *= 2
        val options = BitmapFactory.Options().apply { inSampleSize = sample }
        val decoded = try {
            if (preview != null) BitmapFactory.decodeByteArray(preview, 0, preview.size, options) else BitmapFactory.decodeFile(photo.path, options)
        } catch (_: RuntimeException) {
            null
        } ?: return if (raw || MediaKind.fromFile(photo) == MediaKind.RAW) renderRaw(photo, PhotoEdit(), checkCancelled, shortSide) else null
        // Turned the way the camera was held: the thumbnail has no Exif to say so.
        return PhotoEnhancer.upright(shrunk(decoded, shortSide), photo)
    }

    private fun renderRaw(photo: File, edit: PhotoEdit, checkCancelled: () -> Unit, shortSide: Int): Bitmap? = try {
        val image = rawCache.read(photo, checkCancelled)
        // A quarter of the sensor's size where that is enough for the short side asked for, half of it otherwise.
        val cells = if (
            min(image.cropWidth, image.cropHeight) >= shortSide * 4 &&
            min(edit.framing.width, edit.framing.height) > 0.5f
        ) 2 else 1
        val rendered = renderedBitmap(edit, scale = 1f / (2 * cells)) {
            RawRenderer.proxy(image, cells = cells, edit.lensCorrection)
                .also { Healing.heal(it, edit.spots) }
                .framedAs(edit.framing)
                .let(::Developed)
        }
        shrunk(rendered, shortSide)
    } catch (e: IOException) {
        null
    } catch (e: OutOfMemoryError) {
        null
    }

    /** No larger than needed for its short side to be [shortSide] pixels, which fills a cell of the grid. */
    private fun shrunk(bitmap: Bitmap, shortSide: Int): Bitmap {
        val scale = shortSide.toFloat() / min(bitmap.width, bitmap.height)
        if (scale >= 1f) return bitmap
        val width = max(1, (bitmap.width * scale).toInt())
        val height = max(1, (bitmap.height * scale).toInt())
        return bitmap.scale(width, height).also { if (it !== bitmap) bitmap.recycle() }
    }

    companion object {
        /** Enough for the largest cell, 160dp on a dense screen, to be filled without enlarging much. */
        private const val SHORT_SIDE = 400

        /**
         * The largest short side a photo is drawn with for a place on the screen: with the long side of a picture
         * of the camera's shape about what the viewer draws a photo with (its `PREVIEW_EDGE`, 2400).
         */
        const val MOST_DRAWN = 1600
        private const val QUALITY = 85
    }
}
