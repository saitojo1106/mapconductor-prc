package com.example.mapconductorprc.demos

import com.mapconductor.core.features.GeoPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PreviewSafeMapLogicTest {

    private val bounds = PreviewBounds(
        south = 35.0,
        west = 139.0,
        north = 36.0,
        east = 140.0,
    )

    @Test
    fun previewBoundsFor_centersSpansOnCamera() {
        val result = previewBoundsFor(
            center = GeoPoint(35.0, 139.0),
            latitudeSpanDegrees = 0.2,
            longitudeSpanDegrees = 0.4,
        )

        assertEquals(34.9, result.south, 1e-9)
        assertEquals(35.1, result.north, 1e-9)
        assertEquals(138.8, result.west, 1e-9)
        assertEquals(139.2, result.east, 1e-9)
        assertEquals(0.2, result.latitudeSpan, 1e-9)
        assertEquals(0.4, result.longitudeSpan, 1e-9)
    }

    @Test
    fun previewBoundsFor_clampsDegenerateSpansToMinimum() {
        val result = previewBoundsFor(
            center = GeoPoint(35.0, 139.0),
            latitudeSpanDegrees = 0.0,
            longitudeSpanDegrees = -1.0,
        )

        assertEquals(MIN_PREVIEW_SPAN_DEGREES, result.latitudeSpan, 1e-12)
        assertEquals(MIN_PREVIEW_SPAN_DEGREES, result.longitudeSpan, 1e-12)
    }

    @Test
    fun previewBoundsFor_clampsLatitudeAtPoles() {
        val northPole = previewBoundsFor(
            center = GeoPoint(90.0, 0.0),
            latitudeSpanDegrees = 10.0,
            longitudeSpanDegrees = 10.0,
        )
        val southPole = previewBoundsFor(
            center = GeoPoint(-90.0, 0.0),
            latitudeSpanDegrees = 10.0,
            longitudeSpanDegrees = 10.0,
        )

        assertEquals(90.0, northPole.north, 1e-9)
        assertEquals(85.0, northPole.south, 1e-9)
        assertEquals(-90.0, southPole.south, 1e-9)
        assertEquals(-85.0, southPole.north, 1e-9)
    }

    @Test
    fun normalizeToPreview_centerMapsToHalfOfCanvas() {
        val point = normalizeToPreview(GeoPoint(35.5, 139.5), bounds)

        assertEquals(0.5f, point.xFraction, 1e-6f)
        assertEquals(0.5f, point.yFraction, 1e-6f)
        assertTrue(point.insideBounds)
    }

    @Test
    fun normalizeToPreview_northWestMapsToTopLeft() {
        val point = normalizeToPreview(GeoPoint(36.0, 139.0), bounds)

        assertEquals(0f, point.xFraction, 1e-6f)
        assertEquals(0f, point.yFraction, 1e-6f)
        assertTrue(point.insideBounds)
    }

    @Test
    fun normalizeToPreview_southEastMapsToBottomRight() {
        val point = normalizeToPreview(GeoPoint(35.0, 140.0), bounds)

        assertEquals(1f, point.xFraction, 1e-6f)
        assertEquals(1f, point.yFraction, 1e-6f)
        assertTrue(point.insideBounds)
    }

    @Test
    fun normalizeToPreview_northIsAboveCenter() {
        val north = normalizeToPreview(GeoPoint(35.8, 139.5), bounds)
        val south = normalizeToPreview(GeoPoint(35.2, 139.5), bounds)

        assertTrue("north.y=${north.yFraction}", north.yFraction < 0.5f)
        assertTrue("south.y=${south.yFraction}", south.yFraction > 0.5f)
    }

    @Test
    fun normalizeToPreview_flagsPointsOutsideBounds() {
        val northOutside = normalizeToPreview(GeoPoint(37.0, 139.5), bounds)
        val eastOutside = normalizeToPreview(GeoPoint(35.5, 141.0), bounds)

        assertEquals(-1f, northOutside.yFraction, 1e-6f)
        assertFalse(northOutside.insideBounds)
        assertEquals(2f, eastOutside.xFraction, 1e-6f)
        assertFalse(eastOutside.insideBounds)
    }

    @Test
    fun normalizeToPreview_usesMinimumSpanForZeroWidthBounds() {
        val degenerate = PreviewBounds(
            south = 35.0,
            west = 139.0,
            north = 35.0,
            east = 139.0,
        )
        val point = normalizeToPreview(GeoPoint(35.0, 139.0), degenerate)

        assertTrue(point.insideBounds)
    }

    @Test
    fun isPreviewSafeMode_activatesForEitherFlag() {
        assertFalse(isPreviewSafeMode(inspectionMode = false, forcePreview = false))
        assertTrue(isPreviewSafeMode(inspectionMode = true, forcePreview = false))
        assertTrue(isPreviewSafeMode(inspectionMode = false, forcePreview = true))
        assertTrue(isPreviewSafeMode(inspectionMode = true, forcePreview = true))
    }

    @Test
    fun sampleMarkersFitInsidePlaceholderBounds() {
        val placeholderBounds = previewBoundsFor(
            center = PREVIEW_CAMERA.position,
            latitudeSpanDegrees = PREVIEW_LATITUDE_SPAN_DEGREES,
            longitudeSpanDegrees = PREVIEW_LONGITUDE_SPAN_DEGREES,
        )

        assertEquals(
            PREVIEW_MAP_MARKERS.size,
            PREVIEW_MAP_MARKERS.map { it.id }.toSet().size,
        )
        PREVIEW_MAP_MARKERS.forEach { marker ->
            val point = normalizeToPreview(marker.position, placeholderBounds)
            assertTrue(
                "${marker.id} がプレースホルダの範囲外: x=${point.xFraction}, y=${point.yFraction}",
                point.insideBounds,
            )
        }
    }
}
