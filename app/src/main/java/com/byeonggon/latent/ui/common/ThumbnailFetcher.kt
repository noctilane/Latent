package com.byeonggon.latent.ui.common

import coil3.ImageLoader
import coil3.asImage
import coil3.decode.DataSource
import coil3.decode.ImageSource
import coil3.fetch.FetchResult
import coil3.fetch.Fetcher
import coil3.fetch.ImageFetchResult
import coil3.fetch.SourceFetchResult
import coil3.request.Options
import coil3.size.pxOrElse
import com.byeonggon.latent.data.Thumbnails
import okio.Path.Companion.toOkioPath
import java.io.File
import java.io.IOException

/** A library photo as the grid shows it: [sizeBytes] and [edit] tell an edited photo from the one before; [applyEdit] applies [edit] on the fly when the file itself stays untouched. */
data class Thumbnail(
    val path: String,
    val sizeBytes: Long,
    val edit: String? = null,
    val applyEdit: Boolean = edit != null,
    val raw: Boolean = false,
)

/** Hands the image loader a photo's stored thumbnail, made on the way if need be, or else the photo. */
class ThumbnailFetcher(private val data: Thumbnail, private val options: Options, private val thumbnails: Thumbnails) : Fetcher {
    override suspend fun fetch(): FetchResult =
        source(data, thumbnails.of(File(data.path), data.sizeBytes, data.edit, data.applyEdit, data.raw), options)

    class Factory(private val thumbnails: Thumbnails) : Fetcher.Factory<Thumbnail> {
        override fun create(data: Thumbnail, options: Options, imageLoader: ImageLoader): Fetcher =
            ThumbnailFetcher(data, options, thumbnails)
    }
}

/**
 * [photo]'s thumbnail [rendered] for the image loader to read, or the photo itself where it has none. A photo
 * whose edit could not be rendered is not shown without it.
 */
private fun source(photo: Thumbnail, rendered: File?, options: Options): SourceFetchResult {
    if (rendered == null && photo.applyEdit && photo.edit != null) {
        throw IOException("Cannot render edited thumbnail for ${File(photo.path).name}")
    }
    val file = rendered ?: File(photo.path)
    return SourceFetchResult(
        source = ImageSource(file.toOkioPath(), options.fileSystem),
        mimeType = null,
        dataSource = DataSource.DISK,
    )
}

/**
 * A photo that is not shown as its file is (a raw file, or one whose edit is kept as settings), drawn for the size
 * of its place on the screen and kept nowhere: for where its thumbnail would be too small to tell photos apart by.
 */
data class Fitted(val photo: Thumbnail)

/**
 * Hands the image loader a photo drawn for the size the picture is asked for in ([Thumbnails.drawn]), or, where that
 * cannot be drawn, what [ThumbnailFetcher] has of it.
 */
class FittedFetcher(private val data: Fitted, private val options: Options, private val thumbnails: Thumbnails) : Fetcher {
    override suspend fun fetch(): FetchResult {
        val photo = data.photo
        // A place whose size is not known yet is taken for one of the largest.
        val side = minOf(options.size.width.pxOrElse { Thumbnails.MOST_DRAWN }, options.size.height.pxOrElse { Thumbnails.MOST_DRAWN })
        val file = File(photo.path)
        val drawn = thumbnails.drawn(file, photo.edit, photo.applyEdit, photo.raw, side, photo.sizeBytes) ?: run {
            // What could not be drawn is shown by its thumbnail, made now if need be. Handed over as a picture and
            // not as a file: the loader would keep a file's picture as all there is of the photo, and a larger
            // place, or this one later, would never ask for the photo again.
            val rendered = thumbnails.of(file, photo.sizeBytes, photo.edit, photo.applyEdit, photo.raw)
            rendered?.let { thumbnails.made(file, photo.sizeBytes, photo.edit) } ?: return source(photo, rendered, options)
        }
        // Sampled: asked for again for a larger place, it is drawn again.
        return ImageFetchResult(image = drawn.asImage(), isSampled = true, dataSource = DataSource.DISK)
    }

    class Factory(private val thumbnails: Thumbnails) : Fetcher.Factory<Fitted> {
        override fun create(data: Fitted, options: Options, imageLoader: ImageLoader): Fetcher = FittedFetcher(data, options, thumbnails)
    }
}
