package com.byeonggon.latent

import android.graphics.Bitmap
import coil3.decode.DataSource
import coil3.fetch.ImageFetchResult
import coil3.fetch.SourceFetchResult
import coil3.request.ImageRequest
import coil3.request.Options
import coil3.request.SuccessResult
import coil3.size.Precision
import coil3.size.Size
import com.byeonggon.latent.data.Thumbnails
import com.byeonggon.latent.ui.common.Fitted
import com.byeonggon.latent.ui.common.FittedFetcher
import com.byeonggon.latent.ui.common.Thumbnail
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.IOException

/** What the image loader is given of a photo drawn for its place, and when it asks for the photo again. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class FittedFetcherTest {
    @get:Rule
    val temporary = TemporaryFolder()

    private val application = RuntimeEnvironment.getApplication() as LatentApp
    private val thumbnails = Thumbnails(application)

    private fun photo(name: String): File = temporary.newFile(name).apply {
        val bitmap = Bitmap.createBitmap(2400, 1600, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFF406080.toInt()) }
        outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it) }
    }

    /** No picture any more, at the size it had: what the library made of it before is still its thumbnail. */
    private fun File.damaged() = writeBytes(ByteArray(length().toInt()))

    private fun fetched(photo: Thumbnail, place: Int) =
        runBlocking { FittedFetcher(Fitted(photo), Options(application, size = Size(place, place)), thumbnails).fetch() }

    /** As a picture on the screen asks: one that fills its place, which a larger picture than the place does too. */
    private fun request(photo: Thumbnail, place: Int) = ImageRequest.Builder(application)
        .data(Fitted(photo))
        .memoryCacheKey("fitted:${photo.path}")
        .size(place, place)
        .precision(Precision.INEXACT)
        .build()

    private fun shortSide(result: Any?) = (result as ImageFetchResult).let { minOf(it.image.width, it.image.height) }

    @Test
    fun drawsThePhotoForItsPlaceAndHoldsItAsSmallerThanThePhoto() {
        val file = photo("photo.jpg")

        val result = fetched(Thumbnail(file.path, file.length()), place = 1000)

        assertEquals(1000, shortSide(result))
        assertTrue((result as ImageFetchResult).isSampled)
    }

    @Test
    fun aPhotoThatCannotBeDrawnIsItsThumbnailHeldAsSmallerThanThePhoto() {
        val file = photo("photo.jpg")
        val size = file.length()
        runBlocking { thumbnails.of(file, size) }
        file.damaged()

        val result = fetched(Thumbnail(file.path, size), place = 1000)

        // As a picture that is smaller than was asked for, not as a file the loader would take for the whole photo.
        assertEquals(400, shortSide(result))
        assertTrue((result as ImageFetchResult).isSampled)
    }

    @Test
    fun aPhotoThatCannotBeDrawnAndHasNoThumbnailIsLeftToTheLoaderAsItsFile() {
        val file = photo("photo.jpg").apply { damaged() }

        val result = fetched(Thumbnail(file.path, file.length()), place = 1000)

        assertEquals(file.path, (result as SourceFetchResult).source.file().toFile().path)
    }

    @Test
    fun aPhotoWhoseEditCannotBeReadIsNotShownWithoutIt() {
        val file = photo("photo.jpg")
        val unreadable = Thumbnail(file.path, file.length(), edit = "{not an edit", applyEdit = true)

        assertThrows(IOException::class.java) { fetched(unreadable, place = 1000) }
        assertThrows(IOException::class.java) { fetched(unreadable, place = 300) }
    }

    @Test
    fun aLargerPlaceIsGivenThePhotoDrawnAgainAndASmallerOneThePictureThereIs() {
        val file = photo("photo.jpg")
        val loader = application.newImageLoader(application)
        fun loaded(place: Int) = runBlocking {
            loader.execute(
                request(Thumbnail(file.path, file.length()), place),
            )
        } as SuccessResult

        // A place among many, then one of two, then among many again.
        assertEquals(400, loaded(300).image.let { minOf(it.width, it.height) })
        val larger = loaded(1000)
        assertEquals(1000, minOf(larger.image.width, larger.image.height))
        assertNotEquals(DataSource.MEMORY_CACHE, larger.dataSource)
        assertEquals(DataSource.MEMORY_CACHE, loaded(300).dataSource)
    }

    @Test
    fun aThumbnailShownForAPhotoThatCouldNotBeDrawnDoesNotStandForThePhotoTheNextTime() {
        val file = photo("photo.jpg")
        val size = file.length()
        val whole = file.readBytes()
        runBlocking { thumbnails.of(file, size) }
        val loader = application.newImageLoader(application)
        fun loaded() = runBlocking { loader.execute(request(Thumbnail(file.path, size), place = 1000)) } as SuccessResult

        // It cannot be drawn the first time, as when there is no room for it, and can the next.
        file.damaged()
        assertEquals(400, loaded().image.let { minOf(it.width, it.height) })
        file.writeBytes(whole)

        val again = loaded()
        assertNotEquals(DataSource.MEMORY_CACHE, again.dataSource)
        assertEquals(1000, minOf(again.image.width, again.image.height))
    }
}
