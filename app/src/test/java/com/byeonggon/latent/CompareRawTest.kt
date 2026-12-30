package com.byeonggon.latent

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import coil3.EventListener
import coil3.annotation.DelicateCoilApi
import coil3.SingletonImageLoader
import coil3.fetch.FetchResult
import coil3.fetch.Fetcher
import coil3.fetch.ImageFetchResult
import coil3.fetch.SourceFetchResult
import coil3.request.ImageRequest
import coil3.request.Options
import com.byeonggon.latent.data.db.MediaItemEntity
import com.byeonggon.latent.data.db.MediaKind
import com.byeonggon.latent.ui.compare.COMPARE_THUMBNAIL
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowEnvironment
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Raw files side by side are there to be told apart by their detail, as other photos are: each is drawn for the
 * size of its place, not shown by the small thumbnail that the library's grid has of it.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "ko-rKR-w411dp-h891dp-420dpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@OptIn(DelicateCoilApi::class)
class CompareRawTest {
    private val container get() = RuntimeEnvironment.getApplication().appContainer

    /** The short side, in pixels, of every picture the image loader has drawn of each file. */
    private val drawn = CopyOnWriteArrayList<Pair<String, Int>>()

    @get:Rule(order = 0)
    val library = object : ExternalResource() {
        override fun before() {
            forgetTheApplicationOfEarlierTests()
            ShadowEnvironment.addExternalDir("shared")
            grantLibraryAccess()
            val application = RuntimeEnvironment.getApplication() as LatentApp
            // What the loader fetched, not what it then decoded: off a phone its decoder for files does not work.
            val listener = object : EventListener() {
                override fun fetchEnd(request: ImageRequest, fetcher: Fetcher, options: Options, result: FetchResult?) {
                    val name = NAMES.firstOrNull { it in request.data.toString() } ?: return
                    drawn += name to when (result) {
                        is ImageFetchResult -> minOf(result.image.width, result.image.height)
                        is SourceFetchResult -> BitmapFactory.Options().apply { inJustDecodeBounds = true }
                            .also { BitmapFactory.decodeFile(result.source.file().toFile().path, it) }
                            .let { minOf(it.outWidth, it.outHeight) }
                        else -> return
                    }
                }
            }
            SingletonImageLoader.setUnsafe(application.newImageLoader(application).newBuilder().eventListener(listener).build())
            val folder = File(container.storage.root, "2026/2026-10-08").apply { mkdirs() }
            NAMES.forEachIndexed { index, name ->
                // What the phone decodes of a raw file is the picture the camera put inside it: here the file is that picture.
                val raw = File(folder, name)
                val bitmap = Bitmap.createBitmap(2400, 1600, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFF405060.toInt() + index * 0x202020) }
                raw.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it) }
                runBlocking {
                    container.database.mediaDao().insert(
                        MediaItemEntity(path = raw.absolutePath, fileName = raw.name, kind = MediaKind.RAW, sizeBytes = raw.length(), capturedAt = 10_000L - index, importedAt = 1),
                    )
                }
            }
        }

        override fun after() = SingletonImageLoader.reset()
    }

    @get:Rule(order = 1)
    val compose = createAndroidComposeRule<MainActivity>()

    @Test
    fun drawsRawFilesForTheSizeOfTheirPlaces() {
        compose.waitUntil(timeoutMillis = 15_000) { NAMES.all { compose.onAllNodesWithContentDescription(it).fetchSemanticsNodes().isNotEmpty() } }
        compose.onNodeWithContentDescription(NAMES[0]).performTouchInput { longClick() }
        compose.onNodeWithContentDescription(NAMES[1]).performClick()
        compose.waitUntil(timeoutMillis = 15_000) {
            compose.waitForIdle()
            compose.onAllNodesWithText("비교").fetchSemanticsNodes().singleOrNull()?.config?.getOrNull(SemanticsProperties.Disabled) == null
        }
        compose.onNodeWithText("비교").performClick()

        // One above the other on a phone held upright: each place is as wide as the window, 1079 pixels, and no less
        // than 1000 tall. The grid's thumbnail has 400 on its short side.
        // Waited for, and then said with what was drawn instead if it never comes.
        runCatching {
            compose.waitUntil(timeoutMillis = 15_000) {
                compose.waitForIdle()
                NAMES.all { name -> drawn.any { (of, side) -> of == name && side >= 1000 } }
            }
        }
        assertTrue(drawn.toString(), NAMES.all { name -> drawn.any { (of, side) -> of == name && side >= 1000 } })
    }

    @Test
    fun letsTheThumbnailGoOnceThePhotoIsDrawnOverIt() {
        compose.waitUntil(timeoutMillis = 15_000) { NAMES.all { compose.onAllNodesWithContentDescription(it).fetchSemanticsNodes().isNotEmpty() } }
        // The library has made both thumbnails: Compare shows them at once, under the photos to come.
        for (item in runBlocking { container.database.mediaDao().all() }) {
            runBlocking { container.thumbnails.of(File(item.path), item.sizeBytes, raw = true) }
        }
        compose.onNodeWithContentDescription(NAMES[0]).performTouchInput { longClick() }
        compose.onNodeWithContentDescription(NAMES[1]).performClick()
        compose.waitUntil(timeoutMillis = 15_000) {
            compose.waitForIdle()
            compose.onAllNodesWithText("비교").fetchSemanticsNodes().singleOrNull()?.config?.getOrNull(SemanticsProperties.Disabled) == null
        }
        compose.onNodeWithText("비교").performClick()
        compose.waitUntil(timeoutMillis = 15_000) {
            compose.waitForIdle()
            NAMES.all { name -> drawn.any { (of, side) -> of == name && side >= 1000 } }
        }

        // Cut and shrunk from another size, a thumbnail left under its photo could show beside it.
        runCatching {
            compose.waitUntil(timeoutMillis = 15_000) {
                compose.waitForIdle()
                compose.onAllNodesWithTag(COMPARE_THUMBNAIL).fetchSemanticsNodes().isEmpty()
            }
        }
        assertEquals(0, compose.onAllNodesWithTag(COMPARE_THUMBNAIL).fetchSemanticsNodes().size)
        assertEquals(NAMES.size, NAMES.sumOf { compose.onAllNodesWithContentDescription(it).fetchSemanticsNodes().size })
    }

    private companion object {
        val NAMES = listOf("DSC00001.ARW", "DSC00002.ARW")
    }
}
