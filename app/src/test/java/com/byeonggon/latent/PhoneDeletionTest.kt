package com.byeonggon.latent

import android.app.Activity
import android.app.PendingIntent
import android.content.ClipData
import android.content.ContentProvider
import android.content.ContentResolver
import android.content.ContentValues
import android.content.Intent
import android.content.pm.ProviderInfo
import android.database.Cursor
import android.database.MatrixCursor
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.os.CancellationSignal
import android.os.Environment
import android.provider.MediaStore
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import com.byeonggon.latent.data.AppSettings
import com.byeonggon.latent.data.db.MediaItemEntity
import com.byeonggon.latent.data.db.MediaKind
import com.byeonggon.latent.data.db.MediaOrigin
import com.byeonggon.latent.enhance.Adjustments
import com.byeonggon.latent.enhance.PhotoEdit
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowEnvironment
import java.io.File

/**
 * A photo another app made is deleted from the viewer by the system, which asks the person first: the app never deletes
 * the file itself, and the viewer stays on the photo when the person says no, and moves on once the system has done it.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "ko-rKR-w411dp-h891dp-420dpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PhoneDeletionTest {
    private lateinit var first: File
    private lateinit var second: File
    private lateinit var own: File
    private val ids = LongArray(3)
    private val container get() = RuntimeEnvironment.getApplication().appContainer
    private val mediaDao get() = container.database.mediaDao()

    @get:Rule(order = 0)
    val library = object : ExternalResource() {
        override fun before() {
            forgetTheApplicationOfEarlierTests()
            ShadowEnvironment.addExternalDir("shared")
            ShadowEnvironment.setExternalStorageState(Environment.MEDIA_MOUNTED)
            grantLibraryAccess()
            FakeMediaStore.asked.clear()
            FakeMediaStore.values.clear()
            FakeMediaStore.trash.clear()
            FakeMediaStore.unknown.clear()
            FakeMediaStore.refuses = null
            FakeMediaStore.types.clear()
            FakeMediaStore.install()
            val folder = File(Environment.getExternalStorageDirectory(), "DCIM/Camera").apply { mkdirs() }
            first = File(folder, "20261010_120000.jpg")
            second = File(folder, "20261010_110000.jpg")
            runBlocking {
                // The folder is one the person chose, or the library would not keep the photos.
                container.settings.update { it.copy(phoneFolders = setOf("DCIM/Camera/")) }
                listOf(first, second).forEachIndexed { index, photo ->
                    photo.outputStream().use { Bitmap.createBitmap(48, 32, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.JPEG, 90, it) }
                    ids[index] = mediaDao.insert(
                        MediaItemEntity(
                            path = photo.absolutePath, fileName = photo.name, kind = MediaKind.PHOTO, sizeBytes = photo.length(),
                            capturedAt = 5_000L - index, importedAt = 1, origin = MediaOrigin.PHONE,
                        ),
                    )
                }
                // And one photo of the library's own, older than both.
                own = File(container.storage.root, "2026/2026-10-09/DSC00001.JPG").apply { parentFile!!.mkdirs() }
                own.outputStream().use { Bitmap.createBitmap(48, 32, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.JPEG, 90, it) }
                ids[2] = mediaDao.insert(
                    MediaItemEntity(path = own.absolutePath, fileName = own.name, kind = MediaKind.PHOTO, sizeBytes = own.length(), capturedAt = 1_000L, importedAt = 1),
                )
            }
        }
    }

    @get:Rule(order = 1)
    val compose = createAndroidComposeRule<MainActivity>()

    @get:Rule(order = 2)
    val cleanUp = object : ExternalResource() {
        // The settings live in one store for the whole test run.
        override fun after() = runBlocking { container.settings.update { AppSettings() } }
    }

    private fun waitForText(text: String) = compose.waitUntil(timeoutMillis = 10_000) {
        compose.waitForIdle()
        compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
    }

    private fun open(fileName: String) {
        compose.waitUntil(timeoutMillis = 10_000) { compose.onAllNodesWithContentDescription(fileName).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithContentDescription(fileName).performClick()
        waitForText("편집")
    }

    /** Taps Delete and waits for the system's question, which the test answers. */
    private fun deleteAndAnswer(answer: Int, beforeAnswering: () -> Unit = {}) {
        compose.onNodeWithText("삭제").performClick()
        compose.waitUntil(timeoutMillis = 10_000) { compose.waitForIdle(); shadowOf(compose.activity).lastIntentSenderRequest != null }
        val asked = shadowOf(compose.activity).lastIntentSenderRequest
        assertEquals(FakeMediaStore.request.intentSender, asked.intentSender)
        beforeAnswering()
        shadowOf(compose.activity).callOnActivityResult(asked.requestCode, answer, null)
        compose.waitForIdle()
    }

    @Test
    fun asksTheSystemAndStaysOnThePhotoWhenThePersonSaysNo() {
        open(first.name)

        deleteAndAnswer(Activity.RESULT_CANCELED)

        assertEquals(listOf("create_trash_request" to listOf(FakeMediaStore.uriOf(first))), FakeMediaStore.asked)
        assertTrue(first.exists())
        assertNotNull(runBlocking { mediaDao.byId(ids[0]) })
        // Still on the photo, not moved on to the next.
        compose.onNodeWithText(first.name).assertExists()
        assertEquals(0, compose.onAllNodesWithText(second.name).fetchSemanticsNodes().size)
    }

    @Test
    fun movesOnOnceTheSystemHasDeletedThePhoto() {
        open(first.name)

        // The system puts the file in its own trash, then answers.
        deleteAndAnswer(Activity.RESULT_OK) { first.delete() }

        compose.waitUntil(timeoutMillis = 10_000) { compose.waitForIdle(); runBlocking { mediaDao.byId(ids[0]) } == null }
        assertTrue(second.exists())
        assertNotNull(runBlocking { mediaDao.byId(ids[1]) })
        // On to the next photo.
        waitForText(second.name)
    }

    /** As the system does at the person's yes: the file stays in its folder, under the name of the system's trash. */
    private fun File.intoTheSystemsTrash(): File {
        val kept = File(parentFile, ".trashed-1800000000-$name")
        assertTrue(renameTo(kept))
        FakeMediaStore.trash += kept.path
        return kept
    }

    /** Answers the system's next question, the one after [questions] others, once it is put. */
    private fun answerQuestion(questions: Int, answer: Int, beforeAnswering: () -> Unit = {}) {
        val before = shadowOf(compose.activity).lastIntentSenderRequest
        compose.waitUntil(timeoutMillis = 10_000) {
            compose.waitForIdle()
            FakeMediaStore.asked.size > questions && shadowOf(compose.activity).lastIntentSenderRequest.let { it != null && it !== before }
        }
        beforeAnswering()
        shadowOf(compose.activity).callOnActivityResult(shadowOf(compose.activity).lastIntentSenderRequest.requestCode, answer, null)
        compose.waitForIdle()
    }

    /** Deletes [first] from the library with the system's yes, and opens the trash, where it then is. */
    private fun deleteFirstAndOpenTheTrash(): File {
        waitForPhotos()
        compose.onNodeWithContentDescription(first.name).performTouchInput { longClick() }
        compose.selectionAction("삭제").performClick()
        lateinit var kept: File
        answerQuestion(questions = 0, Activity.RESULT_OK) { kept = first.intoTheSystemsTrash() }
        waitForText("1장을 휴지통으로 옮겼습니다.")
        compose.onNodeWithContentDescription("보관함 메뉴").performClick()
        waitForText("휴지통 1")
        compose.onNodeWithText("휴지통 1").performClick()
        compose.waitUntil(timeoutMillis = 10_000) { compose.onAllNodesWithContentDescription(first.name).fetchSemanticsNodes().isNotEmpty() }
        return kept
    }

    /**
     * What the system put in its trash is in the trash here too, with what was done to the photo, and the viewer says
     * so as of a photo of the library's own: deleted here, it is to be found here.
     */
    @Test
    fun aPhotoTheSystemPutInItsTrashIsInTheTrashHere() {
        val edit = PhotoEdit(Adjustments(exposure = 1f)).toJson()
        runBlocking {
            mediaDao.setEdit(ids[0], edit)
            mediaDao.setRating(ids[0], 3)
        }
        open(first.name)

        lateinit var kept: File
        deleteAndAnswer(Activity.RESULT_OK) { kept = first.intoTheSystemsTrash() }

        compose.waitUntil(timeoutMillis = 10_000) { compose.waitForIdle(); runBlocking { mediaDao.byId(ids[0]) }?.trashedAt != null }
        val entry = runBlocking { mediaDao.byId(ids[0])!! }
        assertEquals(kept.absolutePath, entry.path)
        assertEquals(first.absolutePath, entry.trashedFrom)
        assertEquals(edit, entry.edit)
        assertEquals(3, entry.rating)
        waitForText("휴지통으로 옮겼습니다.")
        // On to the next photo.
        waitForText(second.name)
    }

    /** From the trash it is the system again that puts the photo back, after asking: the app only says what it wants. */
    @Test
    fun putsAPhotoOfThePhoneBackFromTheTrashThroughTheSystem() {
        val edit = PhotoEdit(Adjustments(exposure = 1f)).toJson()
        runBlocking { mediaDao.setEdit(ids[0], edit) }
        val kept = deleteFirstAndOpenTheTrash()
        // What the system has there is told by a note of its own.
        compose.onNodeWithText("다른 앱의 사진은", substring = true).assertExists()

        compose.onNodeWithContentDescription(first.name).performClick()
        compose.onNodeWithText("되돌리기").performClick()
        answerQuestion(questions = 1, Activity.RESULT_OK) {
            assertTrue(kept.renameTo(first))
            FakeMediaStore.trash.clear()
        }

        // Asked to take it out of the trash, by the address it has there.
        assertEquals("create_trash_request" to listOf(FakeMediaStore.uriOf(first)), FakeMediaStore.asked[1])
        assertEquals(listOf(1, 0), FakeMediaStore.values)
        waitForText("1장을 되돌렸습니다.")
        val entry = runBlocking { mediaDao.byId(ids[0])!! }
        assertNull(entry.trashedAt)
        assertEquals(first.absolutePath, entry.path)
        assertEquals(edit, entry.edit)
    }

    @Test
    fun aPhotoOfThePhoneStaysInTheTrashWhenThePersonSaysNoToPuttingItBack() {
        val kept = deleteFirstAndOpenTheTrash()

        compose.onNodeWithContentDescription(first.name).performClick()
        compose.onNodeWithText("되돌리기").performClick()
        answerQuestion(questions = 1, Activity.RESULT_CANCELED)

        compose.mainClock.advanceTimeBy(1_000)
        assertTrue(kept.exists())
        assertEquals(kept.absolutePath, runBlocking { mediaDao.byId(ids[0])!! }.path)
        assertEquals(0, compose.onAllNodesWithText("되돌렸습니다", substring = true).fetchSemanticsNodes().size)
    }

    /** Deleting for good is the system's too, by its own question after the app's: the app deletes no file of another app. */
    @Test
    fun deletesAPhotoOfThePhoneForGoodThroughTheSystem() {
        val kept = deleteFirstAndOpenTheTrash()

        compose.onNodeWithContentDescription(first.name).performClick()
        compose.onNodeWithText("완전히 삭제").performClick()
        compose.onNodeWithText("삭제").performClick()
        answerQuestion(questions = 1, Activity.RESULT_OK) {
            assertTrue(kept.delete())
            FakeMediaStore.trash.clear()
        }

        assertEquals("create_delete_request" to listOf(FakeMediaStore.uriOf(first)), FakeMediaStore.asked[1])
        waitForText("1장을 완전히 삭제했습니다.")
        assertNull(runBlocking { mediaDao.byId(ids[0]) })
        assertTrue(second.exists())
    }

    /** Emptying the trash deletes the library's own at once and asks the system about the rest. */
    @Test
    fun emptyingTheTrashAsksTheSystemAboutThePhotosOfThePhone() {
        runBlocking { container.trash.throwAway(listOf(mediaDao.byId(ids[2])!!)) }
        compose.waitUntil(timeoutMillis = 10_000) { listOf(first, second).all { compose.onAllNodesWithContentDescription(it.name).fetchSemanticsNodes().isNotEmpty() } }
        compose.onNodeWithContentDescription(first.name).performTouchInput { longClick() }
        compose.selectionAction("삭제").performClick()
        lateinit var kept: File
        answerQuestion(questions = 0, Activity.RESULT_OK) { kept = first.intoTheSystemsTrash() }
        waitForText("1장을 휴지통으로 옮겼습니다.")
        compose.onNodeWithContentDescription("보관함 메뉴").performClick()
        waitForText("휴지통 2")
        compose.onNodeWithText("휴지통 2").performClick()

        compose.onNodeWithText("비우기").performClick()
        compose.onNodeWithText("삭제").performClick()
        answerQuestion(questions = 1, Activity.RESULT_OK) {
            // The library's own is gone before the system is answered.
            assertNull(runBlocking { mediaDao.byId(ids[2]) })
            assertTrue(kept.delete())
            FakeMediaStore.trash.clear()
        }

        assertEquals("create_delete_request" to listOf(FakeMediaStore.uriOf(first)), FakeMediaStore.asked[1])
        compose.waitUntil(timeoutMillis = 10_000) { compose.waitForIdle(); runBlocking { mediaDao.byId(ids[0]) } == null }
        assertTrue(second.exists())
    }

    private fun waitForPhotos() = compose.waitUntil(timeoutMillis = 10_000) {
        listOf(first, second, own).all { compose.onAllNodesWithContentDescription(it.name).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test
    fun trashesTheLibrarysOwnAndLeavesThePhonesToTheSystemsQuestion() {
        waitForPhotos()
        compose.onNodeWithContentDescription(first.name).performTouchInput { longClick() }
        compose.onNodeWithContentDescription(own.name).performClick()
        compose.selectionAction("삭제").performClick()

        compose.waitUntil(timeoutMillis = 10_000) { compose.waitForIdle(); shadowOf(compose.activity).lastIntentSenderRequest != null }
        assertEquals(listOf("create_trash_request" to listOf(FakeMediaStore.uriOf(first))), FakeMediaStore.asked)
        compose.waitUntil(timeoutMillis = 10_000) { runBlocking { mediaDao.byId(ids[2])!!.trashedAt } != null }
        // Only what the app put in its trash is said to be there: the phone's photo waits for the person's answer.
        waitForText("1장을 휴지통으로 옮겼습니다.")

        val asked = shadowOf(compose.activity).lastIntentSenderRequest
        shadowOf(compose.activity).callOnActivityResult(asked.requestCode, Activity.RESULT_CANCELED, null)
        compose.waitForIdle()
        assertTrue(first.exists())
        assertNotNull(runBlocking { mediaDao.byId(ids[0]) })
    }

    @Test
    fun saysNothingIsInTheTrashWhileOnlyTheSystemHasBeenAsked() {
        waitForPhotos()
        compose.onNodeWithContentDescription(first.name).performTouchInput { longClick() }
        compose.selectionAction("삭제").performClick()

        compose.waitUntil(timeoutMillis = 10_000) { compose.waitForIdle(); shadowOf(compose.activity).lastIntentSenderRequest != null }
        compose.mainClock.advanceTimeBy(1_000)
        assertEquals(0, compose.onAllNodesWithText("휴지통으로 옮겼습니다", substring = true).fetchSemanticsNodes().size)
        assertEquals(0, compose.onAllNodesWithText("휴지통으로 옮기지 못했습니다.").fetchSemanticsNodes().size)
    }

    /**
     * The system takes a request for pictures, videos and sound by their own addresses only, and refuses with an
     * exception what it will not ask about: that is a photo not put in the trash, in the viewer and in the library.
     */
    @Test
    fun saysSoWhenTheSystemWillNotAsk() {
        FakeMediaStore.refuses = IllegalArgumentException("All requested items must be Media items")
        open(first.name)
        compose.onNodeWithText("삭제").performClick()

        waitForText("휴지통으로 옮기지 못했습니다.")
        assertNull(shadowOf(compose.activity).lastIntentSenderRequest)
        assertTrue(first.exists())
        assertNotNull(runBlocking { mediaDao.byId(ids[0]) })
    }

    @Test
    fun saysSoInTheLibraryWhenTheSystemWillNotAsk() {
        FakeMediaStore.refuses = SecurityException("not this caller's")
        waitForPhotos()
        compose.onNodeWithContentDescription(second.name).performTouchInput { longClick() }
        compose.selectionAction("삭제").performClick()

        waitForText("휴지통으로 옮기지 못했습니다.")
        assertNull(shadowOf(compose.activity).lastIntentSenderRequest)
        assertTrue(second.exists())
        assertNotNull(runBlocking { mediaDao.byId(ids[1]) })
    }

    /** One file the system takes for neither picture nor video would have it refuse the whole request: the rest is asked about without it. */
    @Test
    fun asksAboutTheRestWhenOneIsNoPictureToTheSystem() {
        FakeMediaStore.types[second.absolutePath] = MediaStore.Files.FileColumns.MEDIA_TYPE_NONE
        waitForPhotos()
        compose.onNodeWithContentDescription(first.name).performTouchInput { longClick() }
        compose.onNodeWithContentDescription(second.name).performClick()
        compose.selectionAction("삭제").performClick()

        waitForText("휴지통으로 옮기지 못했습니다.")
        assertEquals(listOf("create_trash_request" to listOf(FakeMediaStore.uriOf(first))), FakeMediaStore.asked)
    }

    /** In the viewer too: the raw file of a pair that the system will not be asked about is said not to have gone with its picture. */
    @Test
    fun saysInTheViewerWhenOneOfAPairIsLeftOutOfTheQuestion() {
        val raw = File(first.parentFile, first.nameWithoutExtension + ".dng").apply { writeText("raw") }
        runBlocking {
            mediaDao.insert(
                MediaItemEntity(
                    path = raw.absolutePath, fileName = raw.name, kind = MediaKind.RAW, sizeBytes = raw.length(),
                    capturedAt = 5_000L, importedAt = 1, origin = MediaOrigin.PHONE,
                ),
            )
        }
        FakeMediaStore.types[raw.absolutePath] = MediaStore.Files.FileColumns.MEDIA_TYPE_NONE
        open(first.name)
        compose.onNodeWithText("삭제").performClick()

        waitForText("휴지통으로 옮기지 못했습니다.")
        assertEquals(listOf("create_trash_request" to listOf(FakeMediaStore.uriOf(first))), FakeMediaStore.asked)
        assertTrue(raw.exists())
    }

    @Test
    fun saysSoWhenTheSystemDoesNotKnowAPhotoOfThePhone() {
        FakeMediaStore.unknown += second.absolutePath
        waitForPhotos()
        compose.onNodeWithContentDescription(second.name).performTouchInput { longClick() }
        compose.selectionAction("삭제").performClick()

        waitForText("휴지통으로 옮기지 못했습니다.")
        assertNull(shadowOf(compose.activity).lastIntentSenderRequest)
        assertTrue(second.exists())
        assertNotNull(runBlocking { mediaDao.byId(ids[1]) })
        assertEquals(0, compose.onAllNodesWithText("1장을 휴지통으로 옮겼습니다.").fetchSemanticsNodes().size)
    }
}

/** Stands in for the system's MediaStore: knows the phone's photos by path, and makes a request to put them in its trash. */
internal class FakeMediaStore : ContentProvider() {
    override fun onCreate() = true

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor {
        val columns = projection ?: arrayOf(MediaStore.MediaColumns._ID)
        val cursor = MatrixCursor(columns)
        // Asked for one file by its path: its id. Listing the phone's photos finds nothing new.
        val path = selectionArgs?.singleOrNull()
        if (selection?.contains(MediaStore.MediaColumns.DATA) == true && path != null && path !in unknown && File(path).exists()) {
            cursor.addRow(columns.map { if (it == MediaStore.MediaColumns._ID) idOf(path) else types[path] ?: MediaStore.Files.FileColumns.MEDIA_TYPE_IMAGE })
        }
        return cursor
    }

    /** What is in its trash it lists only when asked for that, as the system does; then by the path it has there. */
    override fun query(uri: Uri, projection: Array<out String>?, queryArgs: Bundle?, cancellationSignal: CancellationSignal?): Cursor? {
        if (queryArgs?.getInt(MediaStore.QUERY_ARG_MATCH_TRASHED) != MediaStore.MATCH_ONLY) return super.query(uri, projection, queryArgs, cancellationSignal)
        val columns = projection ?: arrayOf(MediaStore.MediaColumns._ID)
        val wanted = queryArgs.getStringArray(ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS)?.singleOrNull()
        return MatrixCursor(columns).apply {
            for (path in trash) {
                if (wanted != null && wanted != path) continue
                addRow(columns.map {
                    when (it) {
                        MediaStore.MediaColumns._ID -> idOf(path)
                        MediaStore.MediaColumns.DATA -> path
                        else -> MediaStore.Files.FileColumns.MEDIA_TYPE_IMAGE
                    }
                })
            }
        }
    }

    override fun call(authority: String, method: String, arg: String?, extras: Bundle?): Bundle {
        refuses?.let { throw it }
        val clip = extras!!.getParcelable("clip_data", ClipData::class.java)!!
        asked += method to List(clip.itemCount) { clip.getItemAt(it).uri }
        extras.getParcelable("content_values", ContentValues::class.java)?.getAsInteger(MediaStore.MediaColumns.IS_TRASHED)?.let { values += it }
        return Bundle().apply { putParcelable("result", request) }
    }

    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = throw AssertionError("The app deleted $uri itself")
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = throw AssertionError("The app changed $uri itself")

    companion object {
        val asked = ArrayList<Pair<String, List<Uri>>>()

        /** Whether each request about the trash was to put its files in (1) or to take them out (0). */
        val values = ArrayList<Int>()

        /** The paths of the files the system keeps in its trash. */
        val trash = HashSet<String>()

        /** Paths of files the system has not taken in yet, or no longer knows. */
        val unknown = HashSet<String>()

        /** What the system takes a file for, by its path, where that is no picture. */
        val types = HashMap<String, Int>()

        /** What the system answers a request with instead of its question, when it will not ask. */
        var refuses: Exception? = null
        val request: PendingIntent by lazy {
            PendingIntent.getActivity(RuntimeEnvironment.getApplication(), 0, Intent("test.SYSTEM_TRASH_QUESTION"), PendingIntent.FLAG_IMMUTABLE)
        }

        /** A file keeps its number in the trash, under the name it has there. */
        private fun idOf(path: String) = path.replace(Regex("/\\.trashed-\\d+-"), "/").hashCode().toLong() and 0xFFFFFF

        /** A picture's own address: the system asks about pictures, videos and sound by theirs, not by that of any file. */
        fun uriOf(file: File): Uri =
            Uri.withAppendedPath(MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL), idOf(file.absolutePath).toString())

        fun install() {
            Robolectric.buildContentProvider(FakeMediaStore::class.java).create(ProviderInfo().apply { authority = MediaStore.AUTHORITY })
        }
    }
}
