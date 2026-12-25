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
        SystemFilesProvider.openFails = null
        SystemFilesProvider.beforeRename = null
        SystemFilesProvider.afterRename = null
        SystemFilesProvider.ownColumns = false
        folder.deleteRecursively()
        LutStore.directory = null
        MaskStore.directory = null
    }

    private fun automatic(writer: BackupWriter = phone.writer()) =
        AutomaticBackup(context.contentResolver, settings, writer, clock = { now }, zone = { ZoneOffset.UTC })

    private fun names() = folder.list()!!.sorted()

    private fun put(name: String, text: String = "kept") = File(folder, name).apply { writeText(text) }

    private suspend fun lastAt() = settings.settings.first().automaticBackupAt

    /** Has the installation know [names], files of the folder as they are now, as backups it wrote into it itself. */
    private suspend fun wrote(names: List<String>) = settings.update { current ->
        current.copy(automaticBackupsFolder = tree.toString(), automaticBackups = names.associateWith { BackupMark.of(File(folder, it).readBytes()) })
    }

    private suspend fun own() = settings.settings.first().automaticBackups.keys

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
        wrote(old)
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
        assertEquals((old.takeLast(3) + FIRST).toSet(), own())
    }

    /** A provider may answer with other columns, in another order, than those asked for: they are read by name. */
    @Test
    fun readsAFolderWhoseProviderAnswersWithColumnsOfItsOwn() = runBlocking {
        val old = listOf("20250901-0000", "20250908-0000", "20250915-0000", "20250922-0000").map { "latent-backup-auto-$it.zip" }
        old.forEach { put(it) }
        wrote(old)
        put("notes.txt")
        SystemFilesProvider.ownColumns = true

        assertEquals("Backups", BackupFolder(context.contentResolver, tree).name())
        assertTrue(automatic().runIfDue())

        assertEquals((old.takeLast(3) + FIRST + "notes.txt").sorted(), names())
        assertEquals((old.takeLast(3) + FIRST).toSet(), own())
    }

    @Test
    fun neverDeletesABackupItDidNotWriteItself() = runBlocking {
        // The folder of the phone before this one, or of the app before it was installed again: chosen before the
        // restore, its backups are the ones that matter, and the new ones hold next to nothing.
        val before = listOf("20250901-0000", "20250908-0000", "20250915-0000", "20250922-0000", "20250929-0000").map { "latent-backup-auto-$it.zip" }
        before.forEach { put(it) }
        val automatic = automatic()

        val made = (0..5).map { week ->
            now = NOW + week * AutomaticBackup.EVERY
            assertTrue(automatic.runIfDue())
            (names() - before.toSet()).last()
        }

        // Of its own six the newest four are left; of the others, every one.
        assertEquals((before + made.takeLast(4)).sorted(), names())
        before.forEach { assertEquals(it, "kept", File(folder, it).readText()) }
        assertEquals(made.takeLast(4).toSet(), own())
    }

    /**
     * A backup it wrote is known by what is in it, not by its name alone: a file that took the name of one that is
     * gone (another phone's of that minute in a folder two share, a copy put back) is not its own to delete.
     */
    @Test
    fun aFileThatTookTheNameOfABackupThatIsGoneIsNotDeleted() = runBlocking {
        val automatic = automatic()
        assertTrue(automatic.runIfDue())
        assertTrue(File(folder, FIRST).delete())
        put(FIRST, "another phone's backup of that minute")

        val made = (1..4).map { week ->
            now = NOW + week * AutomaticBackup.EVERY
            assertTrue(automatic.runIfDue())
            (names() - FIRST).last()
        }

        assertEquals((made + FIRST).sorted(), names())
        assertEquals("another phone's backup of that minute", File(folder, FIRST).readText())
        // No longer counted as its own either, once it was looked at.
        assertEquals(made.toSet(), own())
    }

    /**
     * A file in the place of one of the newest is none of the four that stay: an older backup does not make way
     * for it, or the folder would hold fewer backups that can be restored than it is said to.
     */
    @Test
    fun aFileInThePlaceOfTheNewestBackupDoesNotCostAnOlderOne() = runBlocking {
        val automatic = automatic()
        val made = (0..3).map { week ->
            now = NOW + week * AutomaticBackup.EVERY
            assertTrue(automatic.runIfDue())
            names().last()
        }
        put(made.last(), "put in its place by another app")

        now = NOW + 4 * AutomaticBackup.EVERY
        assertTrue(automatic.runIfDue())

        val newest = (names() - made.toSet()).single()
        assertEquals((made + newest).sorted(), names())
        made.dropLast(1).forEach { assertEquals(it, 1, phone.restorer().inspect(File(folder, it)).filters) }
        assertEquals("put in its place by another app", File(folder, made.last()).readText())
        assertEquals((made.dropLast(1) + newest).toSet(), own())
    }

    /**
     * The backup just made is looked at too before anything makes way for it: a file another writer put in its place
     * as it got its name is no backup made, costs no older one, and is not this installation's to delete later.
     */
    @Test
    fun aFileInThePlaceOfTheBackupJustMadeIsNoBackupMadeAndCostsNoOlderOne() = runBlocking {
        val automatic = automatic()
        val made = (0..3).map { week ->
            now = NOW + week * AutomaticBackup.EVERY
            assertTrue(automatic.runIfDue())
            names().last()
        }
        now = NOW + 4 * AutomaticBackup.EVERY
        SystemFilesProvider.afterRename = { File(folder, (names() - made.toSet()).single()).writeText("another's, put in its place") }

        assertFalse(automatic.runIfDue())

        val newest = (names() - made.toSet()).single()
        assertEquals("another's, put in its place", File(folder, newest).readText())
        made.forEach { assertEquals(it, 1, phone.restorer().inspect(File(folder, it)).filters) }
        assertEquals(made.toSet(), own())
        assertEquals(NOW + 3 * AutomaticBackup.EVERY, lastAt())
        assertEquals(AutomaticBackupFailure.NOT_WRITTEN, automatic.failure.value)
    }

    /** One that cannot be read just then is taken as made, and nothing makes way until it can be. */
    @Test
    fun nothingMakesWayForABackupThatCannotBeReadJustThen() = runBlocking {
        val automatic = automatic()
        val made = (0..3).map { week ->
            now = NOW + week * AutomaticBackup.EVERY
            assertTrue(automatic.runIfDue())
            names().last()
        }
        now = NOW + 4 * AutomaticBackup.EVERY
        SystemFilesProvider.afterRename = { SystemFilesProvider.openFails = IllegalStateException("cannot be read now") }

        assertTrue(automatic.runIfDue())

        assertEquals(5, names().size)
        assertEquals(names().toSet(), own())
        assertTrue(names().containsAll(made))
    }

    /** The same of a file that only grew or shrank: it is not read to its end to be told from the backup. */
    @Test
    fun aBackupThatWasChangedSinceIsNotDeleted() = runBlocking {
        val automatic = automatic()
        assertTrue(automatic.runIfDue())
        File(folder, FIRST).appendText("added by another app")
        val changed = File(folder, FIRST).readBytes()

        repeat(4) { week ->
            now = NOW + (week + 1) * AutomaticBackup.EVERY
            assertTrue(automatic.runIfDue())
        }

        assertEquals(5, names().size)
        assertTrue(changed.contentEquals(File(folder, FIRST).readBytes()))
    }

    @Test
    fun knowsItsBackupsByTheFolderTheyAreIn() = runBlocking {
        val automatic = automatic()
        assertTrue(automatic.runIfDue())
        assertEquals(setOf(FIRST), own())

        // Turned off and on again, the folder's backups are still its own, and a backup is made at once.
        automatic.useFolder(null)
        assertNull(settings.settings.first().backupFolder)
        assertEquals(setOf(FIRST), own())
        now = NOW + 60_000
        assertFalse(automatic.runIfDue())
        automatic.useFolder(tree.toString())
        assertTrue(automatic.runIfDue())
        assertEquals(setOf(FIRST, "latent-backup-auto-20251020-0847.zip"), own())

        // Another folder starts with none: what is in the first is no longer deleted from here.
        val other = DocumentsContract.buildTreeDocumentUri("com.android.externalstorage.documents", "primary:Elsewhere")
        File(folder.parentFile, "Elsewhere").mkdirs()
        try {
            automatic.useFolder(other.toString())
            assertEquals(emptySet<String>(), own())
            assertTrue(automatic.runIfDue())
            assertEquals(setOf("latent-backup-auto-20251020-0847.zip"), own())
            assertEquals(listOf(FIRST, "latent-backup-auto-20251020-0847.zip"), names())
        } finally {
            File(folder.parentFile, "Elsewhere").deleteRecursively()
        }
    }

    @Test
    fun aNameFromTheFutureDoesNotCostTheBackupJustMade() = runBlocking {
        // Made while the phone's clock was years ahead.
        val ahead = listOf("20990101-0000", "20990108-0000", "20990115-0000", "20990122-0000").map { "latent-backup-auto-$it.zip" }
        ahead.forEach { put(it) }
        wrote(ahead)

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
    fun itsOwnBackupOfThisVeryMinuteStandsForTheNewOne() = runBlocking {
        // By a clock that went back within the minute.
        put(FIRST, "made a moment ago")
        wrote(listOf(FIRST))

        assertTrue(automatic().runIfDue())

        assertEquals(listOf(FIRST), names())
        assertEquals("made a moment ago", File(folder, FIRST).readText())
        assertEquals(NOW, lastAt())
        assertEquals(setOf(FIRST), own())
    }

    @Test
    fun aFileInThePlaceOfItsOwnOfThisVeryMinuteDoesNotStandForTheNewOne() = runBlocking {
        put(FIRST, "made a moment ago")
        wrote(listOf(FIRST))
        put(FIRST, "put in its place since")
        val automatic = automatic()

        assertFalse(automatic.runIfDue())

        assertEquals(AutomaticBackupFailure.NOT_WRITTEN, automatic.failure.value)
        assertEquals(0L, lastAt())
        assertEquals("put in its place since", File(folder, FIRST).readText())
    }

    @Test
    fun anothersFileOfThisVeryMinuteIsNoBackupOfThisLibrary() = runBlocking {
        // A second installation given the same folder, or a copy: not counted as made, not taken as its own, not touched.
        put(FIRST, "another library's")
        val automatic = automatic()

        assertFalse(automatic.runIfDue())

        assertEquals(AutomaticBackupFailure.NOT_WRITTEN, automatic.failure.value)
        assertEquals(0L, lastAt())
        assertEquals(emptySet<String>(), own())
        assertEquals("another library's", File(folder, FIRST).readText())

        // The next try has a name of its own.
        now = NOW + AutomaticBackup.RETRY_AFTER
        assertTrue(automatic.runIfDue())
        assertEquals(listOf(FIRST, "latent-backup-auto-20251020-0946.zip"), names())
        assertEquals(setOf("latent-backup-auto-20251020-0946.zip"), own())
        assertEquals("another library's", File(folder, FIRST).readText())
    }

    @Test
    fun backupsNamedByAClockThatWasAheadMakeWayBeforeTheTrueOnes() = runBlocking {
        val ahead = listOf("20990101-0000", "20990108-0000", "20990115-0000").map { "latent-backup-auto-$it.zip" }
        ahead.forEach { put(it) }
        wrote(ahead)
        val automatic = automatic()

        val made = (0..3).map { week ->
            now = NOW + week * AutomaticBackup.EVERY
            assertTrue(automatic.runIfDue())
            (names() - ahead.toSet()).last()
        }

        // Not the newest by name for ever: after four weeks the four are the four last made.
        assertEquals(made, names())
        assertEquals(made.toSet(), own())
    }

    @Test
    fun aRenameThatFailsOnceItIsDoneStillCountsTheBackup() = runBlocking {
        SystemFilesProvider.afterRename = { throw IllegalStateException("answered too late") }
        val automatic = automatic()

        assertTrue(automatic.runIfDue())

        assertEquals(listOf(FIRST), names())
        assertEquals(1, phone.restorer().inspect(File(folder, FIRST)).filters)
        assertEquals(setOf(FIRST), own())
        assertEquals(NOW, lastAt())
    }

    /**
     * A rename that failed with a file of the wanted name in the folder is the backup only if that file holds what
     * was just written: another's, put there while the backup was written, is not counted, not kept for later
     * deletion, and does not put the next backup off for a week.
     */
    @Test
    fun aRenameThatFailsBesideAnothersFileOfThatNameDoesNotTakeItForTheBackup() = runBlocking {
        SystemFilesProvider.beforeRename = {
            put(FIRST, "another's, put there meanwhile")
            throw IllegalStateException("cannot rename")
        }
        val automatic = automatic()

        assertFalse(automatic.runIfDue())

        assertEquals(AutomaticBackupFailure.NOT_WRITTEN, automatic.failure.value)
        assertEquals(listOf(FIRST), names())
        assertEquals("another's, put there meanwhile", File(folder, FIRST).readText())
        assertEquals(emptySet<String>(), own())
        assertEquals(0L, lastAt())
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

        // Not tried again each time the library comes back to the front: within the hour nothing in the folder is touched.
        val left = put("latent-backup-auto-20250929-0001.zip.part", "what a try would clear away")
        now = NOW + AutomaticBackup.RETRY_AFTER - 1
        assertFalse(automatic.runIfDue())
        assertTrue(left.exists())
        assertEquals(AutomaticBackupFailure.TOO_LARGE, automatic.failure.value)
        now = NOW + AutomaticBackup.RETRY_AFTER
        assertFalse(automatic.runIfDue())
        assertFalse(left.exists())
        // Choosing the folder again is asking for a try now.
        left.writeText("again")
        automatic.useFolder(tree.toString())
        assertNull(automatic.failure.value)
        assertFalse(automatic.runIfDue())
        assertFalse(left.exists())
    }

    @Test
    fun aProviderThatFailsInAWayOfItsOwnIsAFailureAndNoCrash() = runBlocking {
        val automatic = automatic()
        // Another app's provider: what it throws comes over as it is.
        for (thrown in listOf(IllegalStateException("closed"), IllegalArgumentException("mode wt"), UnsupportedOperationException(), SecurityException("revoked"))) {
            SystemFilesProvider.openFails = thrown
            automatic.useFolder(tree.toString())

            assertFalse(thrown.toString(), automatic.runIfDue())

            assertEquals(thrown.toString(), AutomaticBackupFailure.NOT_WRITTEN, automatic.failure.value)
            assertEquals(thrown.toString(), emptyList<String>(), names())
            assertEquals(0L, lastAt())
        }
        SystemFilesProvider.openFails = null
        automatic.useFolder(tree.toString())
        assertTrue(automatic.runIfDue())
        assertEquals(listOf(FIRST), names())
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
        // A folder has the name the backup is to get: the provider renames to a free name instead, "… (1).zip".
        File(folder, FIRST).mkdirs()
        val automatic = automatic()

        assertFalse(automatic.runIfDue())

        assertEquals(AutomaticBackupFailure.NOT_WRITTEN, automatic.failure.value)
        assertEquals(listOf(FIRST), names())
        assertTrue(File(folder, FIRST).isDirectory)
        assertEquals(0L, lastAt())
        assertEquals(emptySet<String>(), own())
    }

    @Test
    fun writesNothingUnderAnotherNameThanTheUnfinishedOne() = runBlocking {
        // A folder has the name the backup has while it is written: the provider makes "….zip (1).part" instead,
        // which no later try would know to clear away.
        File(folder, "$FIRST.part").mkdirs()
        val automatic = automatic()

        assertFalse(automatic.runIfDue())

        assertEquals(AutomaticBackupFailure.NOT_WRITTEN, automatic.failure.value)
        assertEquals(listOf("$FIRST.part"), names())
        assertTrue(File(folder, "$FIRST.part").isDirectory)
    }

    @Test
    fun aBackupThatIsWholeIsCountedThoughTheAppIsLeftJustThen() = runBlocking {
        lateinit var job: Job
        // Cancelled once the file is written, as it is about to get its name.
        SystemFilesProvider.beforeRename = { job.cancel() }
        val automatic = automatic()
        job = launch(start = CoroutineStart.LAZY) { automatic.runIfDue() }

        job.join()

        assertTrue(job.isCancelled)
        assertEquals(listOf(FIRST), names())
        assertEquals(1, phone.restorer().inspect(File(folder, FIRST)).filters)
        assertEquals(NOW, lastAt())
        assertEquals(setOf(FIRST), own())
        assertFalse(automatic.writing.value)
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
    fun turningTheBackupsOffStopsTheOneBeingWrittenAndLeavesNothing() = runBlocking {
        lateinit var automatic: AutomaticBackup
        // The person turns the backups off while one is written: the folder was a wrong one.
        val writer = BackupWriter(phone.database, settings, phone.library, AppIdentity("p", "v", 1), phoneRelativePath = { it }, clock = {
            runBlocking { automatic.useFolder(null) }
            now
        })
        automatic = automatic(writer)
        put("notes.txt")

        // Not a failure, and not this call's cancellation.
        assertFalse(automatic.runIfDue())

        assertEquals(listOf("notes.txt"), names())
        assertNull(automatic.failure.value)
        assertEquals(0L, lastAt())
        assertFalse(automatic.writing.value)
        assertNull(settings.settings.first().backupFolder)
    }

    @Test
    fun stoppingIsNotLeftToTheLookBeforeTheFileGetsItsName() = runBlocking {
        lateinit var automatic: AutomaticBackup
        // Turned off and on again while one is written: the folder is the one chosen once more by the time the file
        // would get its name, so only the stop itself keeps that file away.
        val writer = BackupWriter(phone.database, settings, phone.library, AppIdentity("p", "v", 1), phoneRelativePath = { it }, clock = {
            runBlocking {
                automatic.useFolder(null)
                automatic.useFolder(tree.toString())
            }
            now
        })
        automatic = automatic(writer)

        assertFalse(automatic.runIfDue())

        assertEquals(emptyList<String>(), names())
        assertEquals(0L, lastAt())
        assertNull(automatic.failure.value)
        assertEquals(tree.toString(), settings.settings.first().backupFolder)
    }

    /**
     * Turned off while the file is being given its name, after the last look at the settings: the backup, which holds
     * where the photos were taken, does not stay in a folder the person has just taken away, and is not said to be made.
     */
    @Test
    fun aFolderTurnedOffWhileTheFileGetsItsNameKeepsNoBackup() = runBlocking {
        lateinit var automatic: AutomaticBackup
        SystemFilesProvider.beforeRename = { runBlocking { automatic.useFolder(null) } }
        automatic = automatic()
        put("notes.txt")

        assertFalse(automatic.runIfDue())

        assertEquals(listOf("notes.txt"), names())
        assertNull(settings.settings.first().backupFolder)
        assertNull(automatic.failure.value)
        assertEquals(0L, lastAt())
        assertEquals(emptySet<String>(), own())
    }

    /**
     * What is deleted for a folder turned off is the backup this try wrote, and only that: a file another writer
     * put in its place in that moment is not this try's to delete.
     */
    @Test
    fun aFolderTurnedOffAsTheFileGotItsNameDoesNotCostAnothersFileOfThatName() = runBlocking {
        lateinit var automatic: AutomaticBackup
        SystemFilesProvider.afterRename = {
            put(FIRST, "another's, put in its place")
            runBlocking { automatic.useFolder(null) }
        }
        automatic = automatic()

        assertFalse(automatic.runIfDue())

        assertEquals(listOf(FIRST), names())
        assertEquals("another's, put in its place", File(folder, FIRST).readText())
        assertNull(automatic.failure.value)
        assertEquals(emptySet<String>(), own())
    }

    /** A backup that cannot be read just then cannot be told from another's file: it is left, and that is said. */
    @Test
    fun saysWhenABackupForAFolderTurnedOffMayStillBeThere() = runBlocking {
        lateinit var automatic: AutomaticBackup
        SystemFilesProvider.afterRename = {
            SystemFilesProvider.openFails = IllegalStateException("cannot be read now")
            runBlocking { automatic.useFolder(null) }
        }
        automatic = automatic()

        assertFalse(automatic.runIfDue())

        assertEquals(listOf(FIRST), names())
        assertEquals(AutomaticBackupFailure.LEFT_BEHIND, automatic.failure.value)
        assertNull(settings.settings.first().backupFolder)
        assertEquals(emptySet<String>(), own())
    }

    /**
     * The same when the provider gave the file its name and then failed to say so: a file of that name that cannot
     * be read may be the backup, and is not taken for another's that needs no word.
     */
    @Test
    fun saysWhenABackupWhoseRenameWasLostMayStillBeInAFolderTurnedOff() = runBlocking {
        lateinit var automatic: AutomaticBackup
        SystemFilesProvider.afterRename = {
            SystemFilesProvider.openFails = IllegalStateException("cannot be read now")
            runBlocking { automatic.useFolder(null) }
            throw IllegalStateException("lost response")
        }
        automatic = automatic()

        assertFalse(automatic.runIfDue())

        assertEquals(listOf(FIRST), names())
        assertEquals(AutomaticBackupFailure.LEFT_BEHIND, automatic.failure.value)
        assertNull(settings.settings.first().backupFolder)
    }

    @Test
    fun aFolderGivenUpByAnotherWayGetsNoFileEither() = runBlocking {
        // The setting changed under a write that was not told: it is looked at once more before the file gets its name.
        val writer = BackupWriter(phone.database, settings, phone.library, AppIdentity("p", "v", 1), phoneRelativePath = { it }, clock = {
            runBlocking { settings.update { it.copy(backupFolder = null) } }
            now
        })
        val automatic = automatic(writer)

        assertFalse(automatic.runIfDue())

        assertEquals(emptyList<String>(), names())
        assertEquals(0L, lastAt())
        assertNull(automatic.failure.value)
    }

    @Test
    fun aFolderGivenUpJustBeforeTheWriteIsNotWrittenIntoAtAll() = runBlocking {
        var written = false
        val writer = BackupWriter(phone.database, settings, phone.library, AppIdentity("p", "v", 1), phoneRelativePath = { it }, clock = {
            written = true
            now
        })
        put("latent-backup-auto-20251001-0000.zip.part", "what a try would clear away")
        // Between the look at the settings and the start of the write: the zone is asked for at that start.
        val automatic = AutomaticBackup(context.contentResolver, settings, writer, clock = { now }, zone = {
            runBlocking { settings.update { it.copy(backupFolder = null) } }
            ZoneOffset.UTC
        })

        assertFalse(automatic.runIfDue())

        assertFalse(written)
        assertEquals(listOf("latent-backup-auto-20251001-0000.zip.part"), names())
        assertNull(automatic.failure.value)
    }

    private companion object {
        /** 2025-10-20 08:46:40 UTC. */
        const val NOW = 1_760_950_000_000L
        const val FIRST = "latent-backup-auto-20251020-0846.zip"
    }
}
