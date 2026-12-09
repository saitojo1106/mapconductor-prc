package com.example.mapconductorprc.demos

import com.mapconductor.core.features.GeoPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MeasureToolLogicTest {

    private val tokyoStation = GeoPoint(35.6812, 139.7671)
    private val shinjuku = GeoPoint(35.6896, 139.7006)

    @Test
    fun haversineMatchesKnownDistances() {
        assertEquals(6_078.2, measureDistanceMeters(tokyoStation, shinjuku), 10.0)
        assertEquals(
            111_195.08,
            measureDistanceMeters(GeoPoint(0.0, 0.0), GeoPoint(1.0, 0.0)),
            5.0,
        )
        assertEquals(0.0, measureDistanceMeters(tokyoStation, tokyoStation), 1e-6)
        assertTrue(shinjuku.longitude < tokyoStation.longitude)
    }

    @Test
    fun pathSumsSegmentsAndPerimeterClosesRing() {
        val points = listOf(
            GeoPoint(35.6812, 139.7671),
            GeoPoint(35.6830, 139.7700),
            GeoPoint(35.6810, 139.7730),
            GeoPoint(35.6780, 139.7700),
        )
        val segments = measureSegmentsMeters(points)
        assertEquals(3, segments.size)
        assertEquals(segments.sum(), measurePathMeters(points), 1e-9)

        val closing = measureDistanceMeters(points.last(), points.first())
        assertEquals(measurePathMeters(points) + closing, measurePerimeterMeters(points), 1e-6)

        val closedRing = points + points.first()
        assertEquals(measurePerimeterMeters(points), measurePerimeterMeters(closedRing), 1e-6)
        assertEquals(0.0, measurePerimeterMeters(listOf(tokyoStation)), 1e-9)
    }

    @Test
    fun sphericalAreaMatchesAnalyticLatLonCell() {
        val cell = listOf(
            GeoPoint(0.0, 0.0),
            GeoPoint(0.0, 1.0),
            GeoPoint(1.0, 1.0),
            GeoPoint(1.0, 0.0),
        )
        val expected = MEASURE_EARTH_RADIUS_METERS * MEASURE_EARTH_RADIUS_METERS *
            Math.toRadians(1.0) * Math.sin(Math.toRadians(1.0))
        assertEquals(expected, measureSphericalAreaSquareMeters(cell), expected * 0.001)
        assertEquals(1.2364e10, measureSphericalAreaSquareMeters(cell), 1.0e8)
    }

    @Test
    fun sphericalAreaNormalizesAntimeridianCrossing() {
        val crossing = listOf(
            GeoPoint(0.0, 179.9),
            GeoPoint(0.0, -179.9),
            GeoPoint(0.001, -179.9),
            GeoPoint(0.001, 179.9),
        )
        val plain = listOf(
            GeoPoint(0.0, 0.0),
            GeoPoint(0.0, 0.2),
            GeoPoint(0.001, 0.2),
            GeoPoint(0.001, 0.0),
        )
        assertEquals(
            measureSphericalAreaSquareMeters(plain),
            measureSphericalAreaSquareMeters(crossing),
            measureSphericalAreaSquareMeters(plain) * 0.001,
        )
    }

    @Test
    fun projectedAreaApproximatesSphericalForSmallPolygons() {
        val square = listOf(
            GeoPoint(35.6800, 139.7600),
            GeoPoint(35.6810, 139.7600),
            GeoPoint(35.6810, 139.7610),
            GeoPoint(35.6800, 139.7610),
        )
        val spherical = measureSphericalAreaSquareMeters(square)
        val projected = measureProjectedAreaSquareMeters(square)
        assertEquals(10_043.3, spherical, 5.0)
        assertEquals(spherical, projected, spherical * 0.005)
        assertTrue(absPercent(areaDifferencePercent(spherical, projected)) < 0.5)
    }

    @Test
    fun areaIgnoresClosingVertexAndDegenerateRings() {
        val ring = listOf(
            GeoPoint(35.6800, 139.7600),
            GeoPoint(35.6810, 139.7600),
            GeoPoint(35.6810, 139.7610),
            GeoPoint(35.6800, 139.7610),
        )
        val closed = ring + ring.first()
        assertEquals(
            measureSphericalAreaSquareMeters(ring),
            measureSphericalAreaSquareMeters(closed),
            1e-6,
        )
        assertEquals(0.0, measureSphericalAreaSquareMeters(ring.take(2)), 1e-9)
        assertEquals(0.0, measureProjectedAreaSquareMeters(ring.take(2)), 1e-9)
        assertEquals(
            0.0,
            measureSphericalAreaSquareMeters(
                listOf(GeoPoint(35.68, 139.76), GeoPoint(35.68, 139.76), GeoPoint(35.68, 139.76)),
            ),
            1e-9,
        )
    }

    @Test
    fun boundsContainEveryVertex() {
        assertNull(measureBounds(emptyList()))
        val points = IMPERIAL_PALACE_POINTS
        val bounds = measureBounds(points)
        assertNotNull(bounds)
        points.forEach { point -> assertTrue(bounds!!.contains(point)) }
        assertFalse(bounds!!.isEmpty)
        assertEquals(10, points.size)
    }

    @Test
    fun distanceAndAreaFormatting() {
        assertEquals("412 m", formatMeasureDistance(412.3))
        assertEquals("999 m", formatMeasureDistance(999.4))
        assertEquals("6.14 km", formatMeasureDistance(6_141.5))
        assertEquals("2,841,166 m²", formatSquareMeters(2_841_165.732))
        assertEquals("284.1 ha", formatHectares(2_841_165.732))
        assertEquals("8.09 ha", formatHectares(80_856.1))
        assertEquals("2.32 個分", formatTokyoDomeRatio(108_433.2))
        assertEquals("60.8 個分", formatTokyoDomeRatio(2_841_165.732))
        assertEquals("1.00 個分", formatTokyoDomeRatio(TOKYO_DOME_AREA_SQUARE_METERS))
    }

    @Test
    fun areaDifferencePercentHandlesZeroProjection() {
        assertEquals(0.0, areaDifferencePercent(100.0, 0.0), 1e-9)
        assertEquals(10.0, areaDifferencePercent(110.0, 100.0), 1e-9)
        assertEquals(-5.0, areaDifferencePercent(95.0, 100.0), 1e-9)
    }

    @Test
    fun presetsAreUsableForBothModes() {
        assertEquals(MEASURE_PRESETS.size, MEASURE_PRESETS.map { it.id }.toSet().size)
        MEASURE_PRESETS.forEach { preset ->
            assertTrue("${preset.id} needs 3+ vertices", preset.points.size >= 3)
            assertTrue("${preset.id} must be measurable", measurePathMeters(preset.points) > 100.0)
            assertTrue(
                "${preset.id} must enclose area",
                measureSphericalAreaSquareMeters(preset.points) > 1_000.0,
            )
        }

        val imperial = MEASURE_PRESETS.first { it.id == "imperial-palace" }
        assertEquals(5_629.8, measurePathMeters(imperial.points), 10.0)
        assertEquals(6_141.5, measurePerimeterMeters(imperial.points), 10.0)
        assertEquals(2_841_165.7, measureSphericalAreaSquareMeters(imperial.points), 500.0)

        val dome = MEASURE_PRESETS.first { it.id == "tokyo-dome-city" }
        assertEquals(
            2.32,
            measureSphericalAreaSquareMeters(dome.points) / TOKYO_DOME_AREA_SQUARE_METERS,
            0.02,
        )
    }

    private fun absPercent(value: Double): Double = kotlin.math.abs(value)
}
