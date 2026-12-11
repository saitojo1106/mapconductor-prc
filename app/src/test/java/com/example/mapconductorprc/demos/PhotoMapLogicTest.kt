package com.example.mapconductorprc.demos

import com.mapconductor.core.features.GeoPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PhotoMapLogicTest {

    @Test
    fun dmsToDecimalConvertsNorthEastAndSouthWest() {
        assertEquals(35.6812, dmsToDecimalDegrees(35.0, 40.0, 52.32, "N")!!, 1e-9)
        assertEquals(139.7967, dmsToDecimalDegrees(139.0, 47.0, 48.12, "E")!!, 1e-9)
        assertEquals(-33.8568, dmsToDecimalDegrees(33.0, 51.0, 24.48, "S")!!, 1e-9)
        assertEquals(-70.65, dmsToDecimalDegrees(70.0, 39.0, 0.0, "w")!!, 1e-9)
        assertEquals(0.0, dmsToDecimalDegrees(0.0, 0.0, 0.0, "N")!!, 1e-12)
    }

    @Test
    fun dmsToDecimalRejectsInvalidValues() {
        assertNull(dmsToDecimalDegrees(35.0, 60.0, 0.0, "N"))
        assertNull(dmsToDecimalDegrees(35.0, 40.0, 60.0, "N"))
        assertNull(dmsToDecimalDegrees(35.0, -1.0, 0.0, "N"))
        assertNull(dmsToDecimalDegrees(35.0, 40.0, -0.5, "N"))
        assertNull(dmsToDecimalDegrees(91.0, 0.0, 0.0, "N"))
        assertNull(dmsToDecimalDegrees(181.0, 0.0, 0.0, "E"))
        assertNull(dmsToDecimalDegrees(35.0, 40.0, 0.0, "X"))
        assertNull(dmsToDecimalDegrees(35.0, 40.0, 0.0, ""))
        assertNull(dmsToDecimalDegrees(Double.NaN, 40.0, 0.0, "N"))
    }

    @Test
    fun parseExifLatitudeAcceptsRationalAndSymbolForms() {
        // ExifInterface が返す典型形: 有理数をカンマで並べた文字列
        assertEquals(
            35.6812,
            parseLatitudeDms("35/1,40/1,5232/100", "N")!!,
            1e-9,
        )
        assertEquals(
            35.7148,
            parseLatitudeDms("35/1 42/1 5328/100", "N")!!,
            1e-9,
        )
        assertEquals(
            35.6812,
            parseLatitudeDms("35°40′52.32″N", "N")!!,
            1e-9,
        )
        assertEquals(
            35.6812,
            parseLatitudeDms("35,40,52.32", "N")!!,
            1e-9,
        )
        assertEquals(-33.8568, parseLatitudeDms("33/1,51/1,2448/100", "S")!!, 1e-9)
    }

    @Test
    fun parseExifLongitudeAcceptsRationalForm() {
        assertEquals(
            139.7671,
            parseLongitudeDms("139/1,46/1,156/100", "E")!!,
            1e-9,
        )
        assertEquals(-0.1276, parseLongitudeDms("0/1,7/1,3936/100", "W")!!, 1e-9)
    }

    @Test
    fun parseExifCoordinateRejectsWrongRefAndMalformed() {
        assertNull(parseLatitudeDms("35/1,40/1,0/1", "E"))
        assertNull(parseLongitudeDms("139/1,46/1,0/1", "N"))
        assertNull(parseLatitudeDms(null, "N"))
        assertNull(parseLatitudeDms("", "N"))
        assertNull(parseLatitudeDms("35/1,40/1", "N"))
        assertNull(parseLatitudeDms("35/0,40/1,0/1", "N"))
        assertNull(parseLatitudeDms("abc,40,0", "N"))
        assertNull(parseLatitudeDms("35/1,99/1,0/1", "N"))
        assertNull(parseLatitudeDms("NaN", "N"))
        assertNull(parseLongitudeDms("Infinity", "E"))
        assertNull(parseLatitudeDms("NaN/1,0/1,0/1", "N"))
        assertNull(parseLatitudeDms("0/0,0/1,0/1", "N"))
        assertNull(geoPointFromExifGps(null, "N", "139/1,46/1,0/1", "E"))
        assertNull(geoPointFromExifGps("35/1,40/1,0/1", "N", null, "E"))
        assertNull(geoPointFromExifGps("35/1,40/1,0/1", null, "139/1,46/1,0/1", "E"))
    }

    @Test
    fun parseSingleDecimalDegreeString() {
        assertEquals(35.6812, parseLatitudeDms("35.6812", "N")!!, 1e-9)
        assertEquals(-139.7671, parseLongitudeDms("139.7671", "W")!!, 1e-9)
    }

    @Test
    fun formatDmsRoundTripsThroughParser() {
        val formattedLat = formatDms(35.6812, isLatitude = true)
        assertEquals("35°40′52.32″N", formattedLat)
        assertEquals(35.6812, parseLatitudeDms(formattedLat, "N")!!, 1e-9)

        val formattedLon = formatDms(-139.7671, isLatitude = false)
        assertEquals("139°46′1.56″W", formattedLon)
        assertEquals(-139.7671, parseLongitudeDms(formattedLon, "W")!!, 1e-9)
    }

    @Test
    fun formatDmsCarriesSecondsIntoMinutesAndDegrees() {
        // 59.999 秒に丸まる値は分・度へ繰り上がる
        val formatted = formatDms(35.9999999, isLatitude = true)
        assertEquals("36°0′0″N", formatted)
        assertEquals(36.0, parseLatitudeDms(formatted, "N")!!, 1e-9)
    }

    @Test
    fun geoPointFromExifCombinesLatitudeAndLongitude() {
        val point = geoPointFromExifGps(
            latitudeValue = "35/1,40/1,5232/100",
            latitudeRef = "N",
            longitudeValue = "139/1,46/1,156/100",
            longitudeRef = "E",
        )
        assertNotNull(point)
        assertEquals(35.6812, point!!.latitude, 1e-9)
        assertEquals(139.7671, point.longitude, 1e-9)
    }

    @Test
    fun timelineSortsByCapturedAtThenId() {
        val sorted = sortPhotosByCapturedAt(SAMPLE_PHOTOS)
        assertEquals(
            listOf("tokyo-station", "asakusa", "odaiba", "shibuya"),
            sorted.map { it.id },
        )
        val times = sorted.map { it.capturedAtEpochMillis }
        assertEquals(times.sorted(), times)

        val tie = listOf(
            samplePhotoForTest(id = "b-photo", epochMillis = 1_000L),
            samplePhotoForTest(id = "a-photo", epochMillis = 1_000L),
            samplePhotoForTest(id = "c-photo", epochMillis = 500L),
        )
        assertEquals(
            listOf("c-photo", "a-photo", "b-photo"),
            sortPhotosByCapturedAt(tie).map { it.id },
        )
    }

    @Test
    fun timelinePointsFollowSortedOrderNotInputOrder() {
        val reversed = SAMPLE_PHOTOS.reversed()
        val points = timelinePoints(reversed)
        assertEquals(sortPhotosByCapturedAt(SAMPLE_PHOTOS).map { it.position }, points)
        assertEquals(4, points.size)
        assertEquals(GeoPoint(35.6812, 139.7671), points.first())
    }

    @Test
    fun samplePhotosCoverTokyoAsakusaShibuyaAndOdaiba() {
        assertEquals(4, SAMPLE_PHOTOS.size)
        assertEquals(
            setOf("tokyo-station", "asakusa", "odaiba", "shibuya"),
            SAMPLE_PHOTOS.map { it.id }.toSet(),
        )
        val byId = SAMPLE_PHOTOS.associateBy { it.id }
        assertCloseTo(byId.getValue("tokyo-station").position, 35.6812, 139.7671)
        assertCloseTo(byId.getValue("asakusa").position, 35.7148, 139.7967)
        assertCloseTo(byId.getValue("shibuya").position, 35.6595, 139.7005)
        assertCloseTo(byId.getValue("odaiba").position, 35.6297, 139.7747)
        SAMPLE_PHOTOS.forEach { photo ->
            // サンプルは表示用の DMS 文字列から復元できる（Exif 経路と同一パーサ）
            val restored = geoPointFromExifGps(
                photo.latitudeDms,
                photo.latitudeRef,
                photo.longitudeDms,
                photo.longitudeRef,
            )
            assertNotNull("${photo.id} DMS は復元可能であること", restored)
            assertEquals(photo.position.latitude, restored!!.latitude, 1e-9)
            assertEquals(photo.position.longitude, restored.longitude, 1e-9)
            assertTrue("${photo.id} の撮影時刻が入っていること", photo.capturedAtEpochMillis > 0L)
        }
    }

    @Test
    fun timelineDistanceIsPlausibleTokyoDayTrip() {
        val distance = timelineDistanceMeters(SAMPLE_PHOTOS)
        assertTrue("距離は 15km 以上であること: $distance", distance > 15_000.0)
        assertTrue("距離は 40km 未満であること: $distance", distance < 40_000.0)
        assertEquals(0.0, timelineDistanceMeters(emptyList()), 1e-9)
        assertEquals(0.0, timelineDistanceMeters(SAMPLE_PHOTOS.take(1)), 1e-9)
    }

    @Test
    fun photoBoundsContainAllSamples() {
        assertNull(photoBounds(emptyList()))
        val bounds = photoBounds(SAMPLE_PHOTOS)
        assertNotNull(bounds)
        SAMPLE_PHOTOS.forEach { photo -> assertTrue(bounds!!.contains(photo.position)) }
    }

    @Test
    fun toggleAndAdjacentSelection() {
        assertEquals("a", toggleSelectedPhoto(null, "a"))
        assertNull(toggleSelectedPhoto("a", "a"))
        assertEquals("b", toggleSelectedPhoto("a", "b"))

        val sorted = sortPhotosByCapturedAt(SAMPLE_PHOTOS)
        assertEquals("asakusa", adjacentPhotoId(sorted, "tokyo-station", 1))
        assertEquals("shibuya", adjacentPhotoId(sorted, "tokyo-station", -1))
        assertEquals("tokyo-station", adjacentPhotoId(sorted, "shibuya", 1))
        assertNull(adjacentPhotoId(sorted, "missing", 1))
        assertNull(adjacentPhotoId(emptyList(), "tokyo-station", 1))
        assertEquals("tokyo-station", adjacentPhotoId(sorted, "tokyo-station", 0))
    }

    @Test
    fun exifDateTimeParsesAndFormats() {
        val epoch = parseExifDateTimeToEpochMillis("2026:05:03 09:12:00")
        assertNotNull(epoch)
        assertEquals("2026-05-03 09:12", formatPhotoDateTime(epoch!!))
        assertNull(parseExifDateTimeToEpochMillis(null))
        assertNull(parseExifDateTimeToEpochMillis(""))
        assertNull(parseExifDateTimeToEpochMillis("2026-13-40 25:61:61"))
        assertNull(parseExifDateTimeToEpochMillis("not-a-date"))
    }

    @Test
    fun decimalCoordinateFormatting() {
        assertEquals("35.68120, 139.76710", formatDecimalCoordinate(GeoPoint(35.6812, 139.7671)))
    }

    private fun samplePhotoForTest(id: String, epochMillis: Long): PhotoSpot = PhotoSpot(
        id = id,
        title = id,
        placeLabel = id,
        capturedAtEpochMillis = epochMillis,
        position = GeoPoint(35.0, 139.0),
        latitudeDms = "35/1,0/1,0/1",
        latitudeRef = "N",
        longitudeDms = "139/1,0/1,0/1",
        longitudeRef = "E",
        colorArgb = 0xFF000000,
        note = "",
        sourceLabel = "test",
    )

    private fun assertCloseTo(point: GeoPoint, latitude: Double, longitude: Double) {
        assertEquals(latitude, point.latitude, 1e-9)
        assertEquals(longitude, point.longitude, 1e-9)
    }
}
