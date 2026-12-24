package com.byeonggon.latent.ui.library

import com.byeonggon.latent.data.db.MediaItemEntity
import com.byeonggon.latent.data.db.MediaKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

class LibraryQueryTest {
    private val zone = ZoneId.of("Asia/Seoul")
    private val now = Instant.parse("2026-10-15T03:00:00Z")

    private fun shot(
        name: String = "DSC00001.JPG",
        camera: String? = "ZV-E10",
        lens: String? = "E PZ 18-105mm F4 G OSS",
        iso: Int? = 100,
        focal: Double? = 35.0,
        aperture: Double? = 4.0,
        seconds: Double? = 1.0 / 125,
        at: String = "2026-10-14T03:00:00Z",
        located: Boolean = true,
    ) = MediaItemEntity(
        path = "/p/$name", fileName = name, kind = MediaKind.PHOTO, sizeBytes = 1, capturedAt = Instant.parse(at).toEpochMilli(), importedAt = 1,
        latitude = if (located) 37.5 else null, longitude = if (located) 127.0 else null,
        camera = camera, lens = lens, iso = iso, focalLength = focal, aperture = aperture, exposureTime = seconds, exifRead = true,
    )

    private fun LibraryQuery.finds(item: MediaItemEntity, edited: Boolean = false) = accepts(item, now, zone) { edited }

    @Test
    fun findsEverythingWhenNothingIsAsked() {
        assertFalse(LibraryQuery().isActive)
        assertEquals(0, LibraryQuery().count)
        assertTrue(LibraryQuery().finds(shot(camera = null, iso = null, focal = null)))
    }

    @Test
    fun findsByWordsOfTheFileNameInAnyCase() {
        assertTrue(LibraryQuery(text = "dsc 0001").finds(shot()))
        assertTrue(LibraryQuery(text = "  jpg ").finds(shot()))
        assertFalse(LibraryQuery(text = "dsc9").finds(shot()))
    }

    @Test
    fun findsByAnyOfTheCamerasOrLensesChosen() {
        assertTrue(LibraryQuery(cameras = setOf("ZV-E10", "SM-S928N")).finds(shot()))
        assertFalse(LibraryQuery(cameras = setOf("SM-S928N")).finds(shot()))
        // A photo that does not say is not found by a condition on it.
        assertFalse(LibraryQuery(cameras = setOf("ZV-E10")).finds(shot(camera = null)))
        assertTrue(LibraryQuery(lenses = setOf("E PZ 18-105mm F4 G OSS")).finds(shot()))
        assertFalse(LibraryQuery(lenses = setOf("other")).finds(shot(lens = null)))
    }

    @Test
    fun findsByTheRangesOfAperture() {
        fun found(band: ApertureBand, fNumber: Double?) = LibraryQuery(aperture = setOf(band)).finds(shot(aperture = fNumber))
        // A phone's f/1.7 and a fast lens's f/2.5 are wide; f/2.8 is the first of the middle range, as the name or as the number it stands for.
        assertTrue(found(ApertureBand.WIDE, 1.7))
        assertTrue(found(ApertureBand.WIDE, 2.5))
        assertFalse(found(ApertureBand.WIDE, 2.8))
        assertTrue(found(ApertureBand.MIDDLE, 2.8))
        assertTrue(found(ApertureBand.MIDDLE, 2.8284))
        assertTrue(found(ApertureBand.MIDDLE, 5.6))
        assertTrue(found(ApertureBand.MIDDLE, 8.0))
        assertFalse(found(ApertureBand.NARROW, 8.0))
        assertTrue(found(ApertureBand.NARROW, 9.0))
        assertTrue(found(ApertureBand.NARROW, 22.0))
        // Each aperture a camera offers is in one range and no other.
        for (fNumber in listOf(1.0, 1.2, 1.4, 1.8, 2.0, 2.2, 2.5, 2.8, 3.2, 3.5, 4.0, 4.5, 5.0, 5.6, 6.3, 7.1, 8.0, 9.0, 10.0, 11.0, 13.0, 16.0, 22.0, 32.0)) {
            assertEquals("f/$fNumber", 1, ApertureBand.entries.count { it.accepts(fNumber) })
        }
        assertTrue(LibraryQuery(aperture = setOf(ApertureBand.WIDE, ApertureBand.NARROW)).finds(shot(aperture = 11.0)))
        // No number a database could hold is taken for an aperture it is not.
        for (fNumber in listOf(0.0, -2.8, Double.NaN, Double.POSITIVE_INFINITY)) assertEquals("f/$fNumber", 0, ApertureBand.entries.count { it.accepts(fNumber) })
        assertTrue(found(ApertureBand.WIDE, Double.MIN_VALUE))
        assertTrue(found(ApertureBand.NARROW, Double.MAX_VALUE))
        assertFalse(found(ApertureBand.MIDDLE, null))
        assertEquals(1, LibraryQuery(aperture = setOf(ApertureBand.WIDE, ApertureBand.NARROW)).count)
    }

    @Test
    fun findsByTheRangesOfExposureTime() {
        fun found(band: ShutterBand, seconds: Double?) = LibraryQuery(shutter = setOf(band)).finds(shot(seconds = seconds))
        assertTrue(found(ShutterBand.LONG, 30.0))
        assertTrue(found(ShutterBand.LONG, 1.0))
        assertFalse(found(ShutterBand.LONG, 0.8))
        assertTrue(found(ShutterBand.SLOW, 0.8))
        assertTrue(found(ShutterBand.SLOW, 1.0 / 50))
        assertFalse(found(ShutterBand.SLOW, 1.0 / 60))
        // 1/60 s, also as a phone writes it, a little off.
        assertTrue(found(ShutterBand.MIDDLE, 1.0 / 60))
        assertTrue(found(ShutterBand.MIDDLE, 0.016667))
        assertTrue(found(ShutterBand.MIDDLE, 1.0 / 64))
        assertTrue(found(ShutterBand.MIDDLE, 1.0 / 500))
        assertFalse(found(ShutterBand.FAST, 1.0 / 500))
        assertTrue(found(ShutterBand.FAST, 1.0 / 640))
        assertTrue(found(ShutterBand.FAST, 1.0 / 32000))
        for (seconds in listOf(30.0, 4.0, 1.3, 1.0, 0.8, 0.5, 1.0 / 4, 1.0 / 15, 1.0 / 30, 1.0 / 50, 1.0 / 60, 1.0 / 80, 1.0 / 125, 1.0 / 250, 1.0 / 400, 1.0 / 500, 1.0 / 640, 1.0 / 1000, 1.0 / 4000)) {
            assertEquals("$seconds s", 1, ShutterBand.entries.count { it.accepts(seconds) })
        }
        assertTrue(LibraryQuery(shutter = setOf(ShutterBand.LONG, ShutterBand.FAST)).finds(shot(seconds = 1.0 / 2000)))
        for (seconds in listOf(0.0, -1.0, Double.NaN, Double.POSITIVE_INFINITY)) assertEquals("$seconds s", 0, ShutterBand.entries.count { it.accepts(seconds) })
        assertTrue(found(ShutterBand.FAST, Double.MIN_VALUE))
        assertTrue(found(ShutterBand.LONG, Double.MAX_VALUE))
        assertFalse(found(ShutterBand.MIDDLE, null))
        assertEquals(1, LibraryQuery(shutter = setOf(ShutterBand.LONG)).count)
    }

    @Test
    fun findsByTheRangesOfIsoAndFocalLength() {
        assertTrue(LibraryQuery(iso = setOf(IsoBand.LOW)).finds(shot(iso = 400)))
        assertFalse(LibraryQuery(iso = setOf(IsoBand.LOW)).finds(shot(iso = 401)))
        assertTrue(LibraryQuery(iso = setOf(IsoBand.MID, IsoBand.HIGH)).finds(shot(iso = 6400)))
        assertTrue(LibraryQuery(iso = setOf(IsoBand.VERY_HIGH)).finds(shot(iso = 12800)))
        assertFalse(LibraryQuery(iso = setOf(IsoBand.LOW)).finds(shot(iso = null)))

        assertTrue(LibraryQuery(focal = setOf(FocalBand.WIDE)).finds(shot(focal = 23.9)))
        assertTrue(LibraryQuery(focal = setOf(FocalBand.STANDARD)).finds(shot(focal = 24.0)))
        assertTrue(LibraryQuery(focal = setOf(FocalBand.STANDARD)).finds(shot(focal = 70.0)))
        assertTrue(LibraryQuery(focal = setOf(FocalBand.TELE)).finds(shot(focal = 70.1)))
        assertFalse(LibraryQuery(focal = setOf(FocalBand.TELE)).finds(shot(focal = 35.0)))
        assertFalse(LibraryQuery(focal = setOf(FocalBand.TELE)).finds(shot(focal = null)))
    }

    @Test
    fun findsByWhenInTheLocalCalendar() {
        assertTrue(LibraryQuery(period = Period.WEEK).finds(shot(at = "2026-10-09T03:00:00Z")))
        assertFalse(LibraryQuery(period = Period.WEEK).finds(shot(at = "2026-10-01T03:00:00Z")))
        assertTrue(LibraryQuery(period = Period.MONTH).finds(shot(at = "2026-09-20T03:00:00Z")))
        // Not yet taken, by a camera clock set wrong, is not "the last week".
        assertFalse(LibraryQuery(period = Period.WEEK).finds(shot(at = "2026-11-01T03:00:00Z")))
        // New Year's Eve in the evening in UTC is already the next year in Seoul.
        assertTrue(LibraryQuery(year = 2026).finds(shot(at = "2025-12-31T16:00:00Z")))
        assertFalse(LibraryQuery(year = 2025).finds(shot(at = "2025-12-31T16:00:00Z")))
    }

    @Test
    fun findsByDaysPickedOnTheCalendarBothEndsIncluded() {
        val days = LibraryQuery(dates = LocalDate.of(2026, 10, 9)..LocalDate.of(2026, 10, 10))
        // Midnight to midnight in Seoul, nine hours ahead of UTC.
        assertTrue(days.finds(shot(at = "2026-10-08T15:00:00Z")))
        assertTrue(days.finds(shot(at = "2026-10-10T14:59:59Z")))
        assertFalse(days.finds(shot(at = "2026-10-08T14:59:59Z")))
        assertFalse(days.finds(shot(at = "2026-10-10T15:00:00Z")))
        // A single day tapped.
        val day = LibraryQuery(dates = LocalDate.of(2026, 10, 14)..LocalDate.of(2026, 10, 14))
        assertTrue(day.finds(shot(at = "2026-10-14T03:00:00Z")))
        assertFalse(day.finds(shot(at = "2026-10-15T03:00:00Z")))
        // Days long past are found, unlike by "the last 30 days".
        assertTrue(LibraryQuery(dates = LocalDate.of(2019, 5, 1)..LocalDate.of(2019, 5, 31)).finds(shot(at = "2019-05-20T03:00:00Z")))
    }

    @Test
    fun findsByPlaceAndEditsAndOnlyAsksAboutEditsWhenItMatters() {
        assertTrue(LibraryQuery(located = Ask.YES).finds(shot()))
        assertFalse(LibraryQuery(located = Ask.YES).finds(shot(located = false)))
        assertTrue(LibraryQuery(located = Ask.NO).finds(shot(located = false)))

        assertTrue(LibraryQuery(edited = Ask.YES).finds(shot(), edited = true))
        assertFalse(LibraryQuery(edited = Ask.YES).finds(shot(), edited = false))
        assertTrue(LibraryQuery(edited = Ask.NO).finds(shot(), edited = false))
        var asked = 0
        LibraryQuery(located = Ask.YES).accepts(shot(), now, zone) { asked++; false }
        assertEquals(0, asked)
    }

    @Test
    fun needsAllTheConditionsAndCountsThem() {
        val query = LibraryQuery(text = "dsc", cameras = setOf("ZV-E10"), iso = setOf(IsoBand.LOW), period = Period.MONTH)
        assertEquals(4, query.count)
        assertTrue(query.finds(shot()))
        assertFalse(query.finds(shot(iso = 3200)))
        assertEquals(1, LibraryQuery(year = 2026).count)
        assertEquals(1, LibraryQuery(dates = LocalDate.of(2026, 10, 1)..LocalDate.of(2026, 10, 9)).count)
    }
}
