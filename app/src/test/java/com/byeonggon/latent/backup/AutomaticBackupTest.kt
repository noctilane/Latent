package com.byeonggon.latent.backup

import android.content.Context
import android.os.Environment
import android.provider.DocumentsContract
import com.byeonggon.latent.SystemFilesProvider
import com.byeonggon.latent.data.AppSettings
import com.byeonggon.latent.data.SettingsRepository
import com.byeonggon.latent.data.db.FilterEntity
import com.byeonggon.latent.enhance.LutStore
import com.byeonggon.latent.enhance.MaskStore
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowEnvironment
import java.io.File
import java.time.ZoneOffset

/**
 * The backups the app makes by itself: when one is due, that a file with a backup's name is a whole one, and that
 * nothing in the person's folder is deleted but the app's own old backups.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AutomaticBackupTest {
    @get:Rule
    val folders = TemporaryFolder()

    private val context: Context = RuntimeEnvironment.getApplication()
    private val settings = SettingsRepository(context)
    private val tree = DocumentsContract.buildTreeDocumentUri("com.android.externalstorage.documents", "primary:Backups")
    private lateinit var phone: TestPhone
    private lateinit var folder: File
    private var now = NOW

    @Before
    fun setUp() = runBlocking<Unit> {
        ShadowEnvironment.addExternalDir("shared")
        SystemFilesProvider.install()
        folder = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DCIM).parentFile, "Backups").apply { mkdirs() }
        settings.update { AppSettings(backupFolder = tree.toString()) }
        phone = TestPhone(context, folders.newFolder("phone"), user = 0, settings)
        phone.use()
        phone.database.filterDao().insert(FilterEntity(name = "Mine", look = "{\"exposure\":0.5}", createdAt = 1))
    }

    @After
    fun tearDown() = runBlocking<Unit> {
        phone.close()
        settings.update { AppSettings() }
        folder.deleteRecursively()
        LutStore.directory = null
        MaskStore.directory = null
    }

    private fun automatic(writer: BackupWriter = phone.writer()) =
        AutomaticBackup(context.contentResolver, settings, writer, clock = { now }, zone = { ZoneOffset.UTC })

    private fun names() = folder.list()!!.sorted()

    private fun put(name: String, text: String = "kept") = File(folder, name).apply { writeText(text) }

    private suspend fun lastAt() = settings.settings.first().automaticBackupAt

    @Test
    fun savesABackupThatRestoresAndNoOtherWithinAWeek() = runBlocking {
        val automatic = automatic()

        assertTrue(automatic.runIfDue())

        assertEquals(listOf(FIRST), names())
        assertEquals(1, phone.restorer().inspect(File(folder, FIRST)).filters)
        assertEquals(NOW, lastAt())
        assertNull(automatic.failure.value)

        now = NOW + AutomaticBackup.EVERY - 1
        assertFalse(automatic.runIfDue())
        assertEquals(listOf(FIRST), names())

        now = NOW + AutomaticBackup.EVERY
        assertTrue(automatic.runIfDue())
        assertEquals(listOf(FIRST, "latent-backup-auto-20251027-0846.zip"), names())
        assertEquals(now, lastAt())
    }

    @Test
    fun doesNothingWhileNoFolderIsChosen() = runBlocking {
        settings.update { AppSettings() }
        val automatic = automatic()

        assertFalse(automatic.runIfDue())

        assertEquals(emptyList<String>(), names())
        assertNull(automatic.failure.value)
        assertEquals(0L, lastAt())
    }

    @Test
    fun keepsTheNewestFourAndDeletesNothingThatIsNotItsOwn() = runBlocking {
        val old = listOf("20250901-0000", "20250908-0000", "20250915-0000", "20250922-0000", "20250929-0000").map { "latent-backup-auto-$it.zip" }
        old.forEach { put(it) }
        // What the person keeps beside them: a backup they saved, one of the app's they renamed or copied, a file of
        // another kind, and folders, one named as a backup is and one that holds one.
        val theirs = listOf(
            "latent-backup-20250101-0000.zip", "latent-backup-auto-20250101-0000 (1).zip", "latent-backup-auto-20250101-0000.zip.bak",
            "My latent-backup-auto-20250101-0000.zip", "notes.txt",
        )
        theirs.forEach { put(it) }
        File(folder, "latent-backup-auto-20240101-0000.zip").mkdirs()
        File(folder, "latent-backup-auto-20240101-0000.zip/inside.txt").writeText("kept")
        File(folder, "older").mkdirs()
        File(folder, "older/latent-backup-auto-20240101-0000.zip").writeText("kept")

        assertTrue(automatic().runIfDue())

        assertEquals((old.takeLast(3) + FIRST + theirs + "latent-backup-auto-20240101-0000.zip" + "older").sorted(), names())
        assertTrue(File(folder, "latent-backup-auto-20240101-0000.zip/inside.txt").exists())
        assertTrue(File(folder, "older/latent-backup-auto-20240101-0000.zip").exists())
        theirs.forEach { assertEquals(it, "kept", File(folder, it).readText()) }
    }

    @Test
    fun aNameFromTheFutureDoesNotCostTheBackupJustMade() = runBlocking {
        // Made while the phone's clock was years ahead.
        val ahead = listOf("20990101-0000", "20990108-0000", "20990115-0000", "20990122-0000").map { "latent-backup-auto-$it.zip" }
        ahead.forEach { put(it) }

        assertTrue(automatic().runIfDue())

        assertEquals((ahead.takeLast(3) + FIRST).sorted(), names())
        assertEquals(1, phone.restorer().inspect(File(folder, FIRST)).filters)
    }

    @Test
    fun aClockThatWasAheadDoesNotKeepTheNextBackupAway() = runBlocking {
        settings.update { it.copy(automaticBackupAt = NOW + 10 * 365 * 24 * 60 * 60 * 1000L) }

        assertTrue(automatic().runIfDue())

        assertEquals(listOf(FIRST), names())
        assertEquals(NOW, lastAt())
    }

    @Test
    fun clearsAwayWhatATryStoppedWithTheAppLeft() = runBlocking {
        put("latent-backup-auto-20251001-0000.zip.part", "half a backup")
        put("download.part")

        assertTrue(automatic().runIfDue())

        assertEquals(listOf("download.part", FIRST), names())
    }

    @Test
    fun aBackupOfThisVeryMinuteStandsForTheNewOne() = runBlocking {
        put(FIRST, "made a moment ago")

        assertTrue(automatic().runIfDue())

        assertEquals(listOf(FIRST), names())
        assertEquals("made a moment ago", File(folder, FIRST).readText())
        assertEquals(NOW, lastAt())
    }

    @Test
    fun leavesNothingBehindWhenTheBackupCannotBeWritten() = runBlocking {
        put("latent-backup-auto-20250929-0000.zip")
        val tooLarge = BackupWriter(phone.database, settings, phone.library, AppIdentity("p", "v", 1), mostEntries = 1, phoneRelativePath = { it })
        val automatic = automatic(tooLarge)

        assertFalse(automatic.runIfDue())

        assertEquals(AutomaticBackupFailure.TOO_LARGE, automatic.failure.value)
        assertEquals(listOf("latent-backup-auto-20250929-0000.zip"), names())
        assertEquals(0L, lastAt())
        assertFalse(automatic.writing.value)
    }

    @Test
    fun saysWhenTheFolderIsGoneAndBacksUpOnceItIsBack() = runBlocking {
        folder.deleteRecursively()
        val automatic = automatic()

        assertFalse(automatic.runIfDue())
        assertEquals(AutomaticBackupFailure.FOLDER_GONE, automatic.failure.value)
        assertNull(automatic.folderName(tree.toString()))
        assertEquals(0L, lastAt())

        folder.mkdirs()
        assertEquals("Backups", automatic.folderName(tree.toString()))
        assertTrue(automatic.runIfDue())
        assertNull(automatic.failure.value)
        assertEquals(listOf(FIRST), names())
    }

    @Test
    fun saysWhenTheBackupCannotBeGivenItsNameAndLeavesNoneUnderAnother() = runBlocking {
        // A folder has the name the backup is to get, and the one it has while it is written.
        File(folder, FIRST).mkdirs()
        File(folder, "$FIRST.part").mkdirs()
        val automatic = automatic()

        assertFalse(automatic.runIfDue())

        assertEquals(AutomaticBackupFailure.NOT_WRITTEN, automatic.failure.value)
        assertEquals(listOf(FIRST, "$FIRST.part"), names())
        assertTrue(File(folder, FIRST).isDirectory && File(folder, "$FIRST.part").isDirectory)
        assertEquals(0L, lastAt())
    }

    @Test
    fun aBackupCancelledPartWayLeavesNoFile() = runBlocking {
        lateinit var job: Job
        // Cancelled while the writer is at work: it reads the clock for the manifest.
        val writer = BackupWriter(phone.database, settings, phone.library, AppIdentity("p", "v", 1), phoneRelativePath = { it }, clock = {
            job.cancel()
            now
        })
        val automatic = automatic(writer)
        job = launch(start = CoroutineStart.LAZY) { automatic.runIfDue() }

        job.join()

        assertTrue(job.isCancelled)
        assertEquals(emptyList<String>(), names())
        assertEquals(0L, lastAt())
        assertFalse(automatic.writing.value)
    }

    @Test
    fun theTimeIsNotTakenForAFolderGivenUpMeanwhile() = runBlocking {
        // The person turns the backups off while one is written.
        val writer = BackupWriter(phone.database, settings, phone.library, AppIdentity("p", "v", 1), phoneRelativePath = { it }, clock = {
            runBlocking { settings.update { it.copy(backupFolder = null) } }
            now
        })

        automatic(writer).runIfDue()

        assertEquals(0L, lastAt())
    }

    private companion object {
        /** 2025-10-20 08:46:40 UTC. */
        const val NOW = 1_760_950_000_000L
        const val FIRST = "latent-backup-auto-20251020-0846.zip"
    }
}
