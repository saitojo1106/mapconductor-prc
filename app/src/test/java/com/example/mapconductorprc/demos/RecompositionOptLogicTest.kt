package com.example.mapconductorprc.demos

import com.mapconductor.core.features.GeoPoint
import com.mapconductor.core.map.MapCameraPosition
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RecompositionOptLogicTest {

    @Test
    fun countsStartAtZeroForAllScopes() {
        val counts = RecompositionCounts()

        RecompScope.entries.forEach { scope ->
            assertEquals(scope.label, 0, counts.count(scope))
        }
        assertEquals(0, counts.total())
        assertEquals(RecompScope.entries.toSet(), counts.snapshot().keys)
    }

    @Test
    fun recordIncrementsOnlyTargetScope() {
        val counts = RecompositionCounts()

        counts.record(RecompScope.MAP_VIEW)
        counts.record(RecompScope.MAP_VIEW)
        counts.record(RecompScope.HUD)

        assertEquals(0, counts.count(RecompScope.PARENT))
        assertEquals(2, counts.count(RecompScope.MAP_VIEW))
        assertEquals(0, counts.count(RecompScope.OVERLAY))
        assertEquals(1, counts.count(RecompScope.HUD))
        assertEquals(3, counts.total())
    }

    @Test
    fun resetZeroesAllScopes() {
        val counts = RecompositionCounts()
        counts.record(RecompScope.PARENT)
        counts.record(RecompScope.OVERLAY)

        counts.reset()

        assertEquals(0, counts.total())
        RecompScope.entries.forEach { scope ->
            assertEquals(scope.label, 0, counts.count(scope))
        }
    }

    @Test
    fun snapshotIsCopyUnaffectedByLaterRecords() {
        val counts = RecompositionCounts()
        counts.record(RecompScope.PARENT)
        val before = counts.snapshot()

        counts.record(RecompScope.PARENT)
        counts.record(RecompScope.HUD)

        assertEquals(1, before[RecompScope.PARENT])
        assertEquals(0, before[RecompScope.HUD])
        assertEquals(2, counts.count(RecompScope.PARENT))
    }

    @Test
    fun deltaReportsPerScopeGrowth() {
        val counts = RecompositionCounts()
        counts.record(RecompScope.PARENT)
        val before = counts.snapshot()

        counts.record(RecompScope.PARENT)
        counts.record(RecompScope.MAP_VIEW)
        counts.record(RecompScope.MAP_VIEW)

        val delta = recompDelta(before, counts.snapshot())
        assertEquals(1, delta[RecompScope.PARENT])
        assertEquals(2, delta[RecompScope.MAP_VIEW])
        assertEquals(0, delta[RecompScope.OVERLAY])
        assertEquals(0, delta[RecompScope.HUD])
    }

    @Test
    fun badModeRecomposesEveryScopeOnCameraMove() {
        assertEquals(
            RecompScope.entries.toSet(),
            expectedRecompScopes(RecompOptMode.BAD, RecompTrigger.CAMERA_MOVE),
        )
    }

    @Test
    fun goodModeRecomposesNoCountedScopeOnCameraMove() {
        // 座標テキスト等のリーフだけが更新され、数えるパネル単位では再コンポーズしない。
        assertTrue(
            expectedRecompScopes(RecompOptMode.GOOD, RecompTrigger.CAMERA_MOVE).isEmpty(),
        )
    }

    @Test
    fun goodModeRecomposesOnlyMapContentOnMarkerSelect() {
        assertEquals(
            setOf(RecompScope.MAP_VIEW),
            expectedRecompScopes(RecompOptMode.GOOD, RecompTrigger.MARKER_SELECT),
        )
    }

    @Test
    fun badModeRecomposesEveryScopeOnMarkerSelect() {
        assertEquals(
            RecompScope.entries.toSet(),
            expectedRecompScopes(RecompOptMode.BAD, RecompTrigger.MARKER_SELECT),
        )
    }

    @Test
    fun simulatedCameraMovesGrowBadCountsButNotGoodCounts() {
        val bad = RecompositionCounts()
        val good = RecompositionCounts()

        repeat(10) {
            applyExpectedRecomp(RecompOptMode.BAD, RecompTrigger.CAMERA_MOVE, bad)
            applyExpectedRecomp(RecompOptMode.GOOD, RecompTrigger.CAMERA_MOVE, good)
        }

        RecompScope.entries.forEach { scope ->
            assertEquals("BAD $scope", 10, bad.count(scope))
            assertEquals("GOOD $scope", 0, good.count(scope))
        }
    }

    @Test
    fun zoomBucketFloorsZoomAndClampsAtZero() {
        assertEquals(14, recompZoomBucket(14.0))
        assertEquals(14, recompZoomBucket(14.99))
        assertEquals(15, recompZoomBucket(15.0))
        assertEquals(0, recompZoomBucket(0.4))
        assertEquals(0, recompZoomBucket(-3.0))
        assertEquals(0, recompZoomBucket(Double.NaN))
    }

    @Test
    fun zoomBucketChangesOnlyWhenZoomBandChanges() {
        val start = recompZoomBucket(14.2)
        assertEquals(start, recompZoomBucket(14.8))
        assertTrue(start != recompZoomBucket(15.1))
    }

    @Test
    fun nudgedCameraOffsetsCenterKeepsZoom() {
        val camera = MapCameraPosition(position = GeoPoint(35.6812, 139.7671), zoom = 14.0)

        val nudged = nudgedCamera(camera, deltaLatitude = 0.0015, deltaLongitude = 0.002)

        assertEquals(35.6812 + 0.0015, nudged.position.latitude, 1e-9)
        assertEquals(139.7671 + 0.002, nudged.position.longitude, 1e-9)
        assertEquals(14.0, nudged.zoom, 0.0)
    }

    @Test
    fun nudgedCameraWrapsLongitudeAndClampsLatitude() {
        val camera = MapCameraPosition(position = GeoPoint(89.0, 179.999), zoom = 10.0)

        val nudged = nudgedCamera(camera, deltaLatitude = 5.0, deltaLongitude = 0.002)

        assertEquals(89.0, nudged.position.latitude, 1e-9)
        assertEquals(-179.999, nudged.position.longitude, 1e-9)
    }

    @Test
    fun nudgedCameraIgnoresNonFiniteDeltas() {
        val camera = MapCameraPosition(position = GeoPoint(35.6812, 139.7671), zoom = 14.0)

        val nudged = nudgedCamera(camera, deltaLatitude = Double.NaN, deltaLongitude = Double.POSITIVE_INFINITY)

        assertEquals(35.6812, nudged.position.latitude, 1e-9)
        assertEquals(139.7671, nudged.position.longitude, 1e-9)
    }

    @Test
    fun normalizeLongitudeWrapsToMinus180To180() {
        assertEquals(0.0, normalizeLongitudeDegrees(720.0), 1e-9)
        assertEquals(-90.0, normalizeLongitudeDegrees(270.0), 1e-9)
        assertEquals(90.0, normalizeLongitudeDegrees(-270.0), 1e-9)
        assertEquals(0.0, normalizeLongitudeDegrees(Double.NaN), 1e-9)
    }

    @Test
    fun cameraLabelFormatsCoordinatesAndZoom() {
        assertEquals(
            "緯度 35.6812 / 経度 139.7671 / ズーム 14.00",
            formatRecompCameraLabel(35.6812, 139.7671, 14.0),
        )
    }

    @Test
    fun modesHaveDistinctLabels() {
        assertEquals("Bad", RecompOptMode.BAD.label)
        assertEquals("Good", RecompOptMode.GOOD.label)
        assertTrue(RecompOptMode.BAD.summary.isNotBlank())
        assertTrue(RecompOptMode.GOOD.summary.isNotBlank())
    }
}
