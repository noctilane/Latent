package com.byeonggon.latent.data

import android.content.Context
import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.test.platform.app.InstrumentationRegistry
import com.byeonggon.latent.data.db.AppDatabase
import com.byeonggon.latent.data.db.MediaKind
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * A database made from the newest committed schema (`app/schemas/.../14.json`), as a phone has it today, opens as it
 * is, and one made from the schema before it is brought there with what it held. The next migration is tested here
 * the same way: make the database at 14, put in what must come through, then
 * `helper.runMigrationsAndValidate(NAME, 15, true, *AppDatabase.MIGRATIONS)`, which checks the result against
 * `15.json`.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class CommittedSchemaTest {
    private val context: Context = RuntimeEnvironment.getApplication()

    @get:Rule
    val helper = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), AppDatabase::class.java)

    @Test
    fun opensADatabaseMadeFromTheNewestCommittedSchema() = runBlocking {
        helper.createDatabase(NAME, 14).use { db ->
            db.execSQL(
                "INSERT INTO media_items (path, fileName, kind, sizeBytes, capturedAt, importedAt, geoSource, rating, origin, flag, exifRead) " +
                    "VALUES ('/sdcard/DCIM/Latent/2026/2026-10-08/DSC00001.JPG', 'DSC00001.JPG', 'PHOTO', 10, 1, 2, 'NONE', 4, 'LIBRARY', 0, 0)",
            )
        }

        val database = Room.databaseBuilder(context, AppDatabase::class.java, NAME)
            .addMigrations(*AppDatabase.MIGRATIONS)
            .build()
        try {
            val item = database.mediaDao().all().single()
            assertEquals("DSC00001.JPG", item.fileName)
            assertEquals(MediaKind.PHOTO, item.kind)
            assertEquals(4, item.rating)
        } finally {
            database.close()
        }
    }

    /** Version 14 added the aperture and the exposure time to what a file's Exif is read for. */
    @Test
    fun readsEveryFileOnceMoreForItsApertureAndExposureTime() = runBlocking {
        helper.createDatabase(NAME, 13).use { db ->
            db.execSQL(
                "INSERT INTO media_items (path, fileName, kind, sizeBytes, capturedAt, importedAt, geoSource, rating, origin, flag, " +
                    "camera, lens, iso, focalLength, exifRead) " +
                    "VALUES ('/sdcard/DCIM/Latent/2026/2026-10-08/DSC00001.JPG', 'DSC00001.JPG', 'PHOTO', 10, 1, 2, 'NONE', 4, 'LIBRARY', 1, " +
                    "'ZV-E10', 'E PZ 18-105mm F4 G OSS', 400, 35.0, 1)",
            )
            db.execSQL(
                "INSERT INTO media_items (path, fileName, kind, sizeBytes, capturedAt, importedAt, geoSource, rating, origin, flag, exifRead) " +
                    "VALUES ('/sdcard/DCIM/Latent/2026/2026-10-08/C0001.MP4', 'C0001.MP4', 'VIDEO', 20, 3, 4, 'NONE', 0, 'LIBRARY', 0, 1)",
            )
        }
        helper.runMigrationsAndValidate(NAME, 14, true, *AppDatabase.MIGRATIONS).close()

        val database = Room.databaseBuilder(context, AppDatabase::class.java, NAME)
            .addMigrations(*AppDatabase.MIGRATIONS)
            .build()
        try {
            val photo = database.mediaDao().all().single { it.kind == MediaKind.PHOTO }
            // What was known stays, so the library is found by it while the files are read again.
            assertEquals("ZV-E10", photo.camera)
            assertEquals("E PZ 18-105mm F4 G OSS", photo.lens)
            assertEquals(400, photo.iso)
            assertEquals(35.0, photo.focalLength!!, 0.0)
            assertEquals(4, photo.rating)
            assertEquals(1, photo.flag)
            assertNull(photo.aperture)
            assertNull(photo.exposureTime)
            // Every file is due once more, the video too, which is ticked off again without being opened.
            assertEquals(listOf("DSC00001.JPG", "C0001.MP4"), database.mediaDao().withoutExif(0, 10).map { it.fileName })
        } finally {
            database.close()
        }
    }

    private companion object {
        const val NAME = "committed-schema.db"
    }
}
