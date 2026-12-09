package com.example.mapconductorprc.demos

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EdgeCaseStressLogicTest {

    @Test
    fun fiveSwitchBurstAlternatesAndEndsOnTheOtherProvider() {
        val sequence = edgeSwitchSequence(StressProvider.MAPLIBRE, 5)
        assertEquals(5, sequence.size)
        assertEquals(
            listOf(
                StressProvider.OPEN_MOBILE_MAPS,
                StressProvider.MAPLIBRE,
                StressProvider.OPEN_MOBILE_MAPS,
                StressProvider.MAPLIBRE,
                StressProvider.OPEN_MOBILE_MAPS,
            ),
            sequence,
        )
        assertEquals(EDGE_SWITCH_BURSTS.first(), sequence.size)
    }

    @Test
    fun tenSwitchBurstReturnsToTheStartingProvider() {
        val sequence = edgeSwitchSequence(StressProvider.MAPLIBRE, 10)
        assertEquals(10, sequence.size)
        assertEquals(StressProvider.MAPLIBRE, sequence.last())
        assertEquals(6, edgeProviderVisitCounts(StressProvider.MAPLIBRE, 10).getValue(StressProvider.MAPLIBRE))
        assertEquals(
            5,
            edgeProviderVisitCounts(StressProvider.MAPLIBRE, 10).getValue(StressProvider.OPEN_MOBILE_MAPS),
        )
    }

    @Test
    fun zeroOrNegativeSwitchCountsProduceNoSequence() {
        assertTrue(edgeSwitchSequence(StressProvider.MAPLIBRE, 0).isEmpty())
        assertTrue(edgeSwitchSequence(StressProvider.MAPLIBRE, -3).isEmpty())
        assertEquals(0L, edgeSwitchTimelineMs(-5))
        assertEquals(300L, edgeSwitchTimelineMs(1))
        assertEquals(3_000L, edgeSwitchTimelineMs(10))
    }

    @Test
    fun rapidBurstNeedsAtLeastFiveSwitches() {
        assertFalse(edgeIsRapidBurst(0))
        assertFalse(edgeIsRapidBurst(4))
        assertTrue(edgeIsRapidBurst(5))
        assertTrue(edgeIsRapidBurst(10))
    }

    @Test
    fun overlayTotalsCoverAllFourKindsPerLevel() {
        assertEquals(116, StressOverlayLevel.LIGHT.totalOverlays)
        assertEquals(354, StressOverlayLevel.MEDIUM.totalOverlays)
        assertEquals(860, StressOverlayLevel.HEAVY.totalOverlays)

        assertEquals(354, edgeOverlayTotal(enabled = true, level = StressOverlayLevel.MEDIUM))
        assertEquals(0, edgeOverlayTotal(enabled = false, level = StressOverlayLevel.HEAVY))
        assertEquals(
            "Marker 250 / Circle 48 / Polyline 32 / Polygon 24",
            edgeOverlayBreakdown(StressOverlayLevel.MEDIUM),
        )
    }

    @Test
    fun longitudeWrapsAtTheDateLine() {
        assertEquals(0.0, edgeNormalizeLongitude(0.0), 0.0001)
        assertEquals(180.0, edgeNormalizeLongitude(180.0), 0.0001)
        assertEquals(-180.0, edgeNormalizeLongitude(-180.0), 0.0001)
        assertEquals(-170.0, edgeNormalizeLongitude(190.0), 0.0001)
        assertEquals(170.0, edgeNormalizeLongitude(-190.0), 0.0001)
        assertEquals(180.0, edgeNormalizeLongitude(540.0), 0.0001)
        assertEquals(0.0, edgeNormalizeLongitude(360.0), 0.0001)
        assertEquals(0.0, edgeNormalizeLongitude(Double.NaN), 0.0001)
    }

    @Test
    fun latitudeIsClampedToTheMercatorLimit() {
        assertEquals(80.0, edgeClampLatitude(80.0), 0.0001)
        assertEquals(EDGE_MERCATOR_MAX_LATITUDE, edgeClampLatitude(90.0), 0.0001)
        assertEquals(-EDGE_MERCATOR_MAX_LATITUDE, edgeClampLatitude(-90.0), 0.0001)
        assertEquals(0.0, edgeClampLatitude(Double.POSITIVE_INFINITY), 0.0001)
    }

    @Test
    fun cameraTargetsStayInsideTheProjectableRange() {
        EdgeCoordinatePreset.entries.forEach { preset ->
            val target = edgeCameraTarget(preset, zoom = 13.0)
            assertTrue(target.latitude in -EDGE_MERCATOR_MAX_LATITUDE..EDGE_MERCATOR_MAX_LATITUDE)
            assertTrue(target.longitude in -180.0..180.0)
            assertEquals(13.0, target.zoom, 0.0001)
        }

        val east = edgeCameraTarget(EdgeCoordinatePreset.DATE_LINE_EAST, 13.0)
        val west = edgeCameraTarget(EdgeCoordinatePreset.DATE_LINE_WEST, 13.0)
        assertEquals(180.0, east.longitude, 0.0001)
        assertEquals(-180.0, west.longitude, 0.0001)
        assertEquals(EDGE_MAX_ZOOM, edgeCameraTarget(35.0, 139.0, 99.0).zoom, 0.0001)
    }

    @Test
    fun heapSnapshotNormalizesAndReportsRatio() {
        val snapshot = edgeHeapSnapshot(usedBytes = 120L, totalBytes = 200L, maxBytes = 400L)
        assertEquals(120L, snapshot.usedBytes)
        assertEquals(400L, snapshot.maxBytes)
        assertEquals(280L, snapshot.freeBytes)
        assertEquals(0.30, snapshot.usedRatio, 0.0001)
        assertEquals(30, snapshot.percent)
        assertEquals(EdgeHeapPressure.NORMAL, snapshot.pressure)
    }

    @Test
    fun heapPressureUsesWarnAndCriticalThresholds() {
        assertEquals(EdgeHeapPressure.NORMAL, edgeHeapPressureFor(0.69))
        assertEquals(EdgeHeapPressure.WARN, edgeHeapPressureFor(0.70))
        assertEquals(EdgeHeapPressure.WARN, edgeHeapPressureFor(0.84))
        assertEquals(EdgeHeapPressure.CRITICAL, edgeHeapPressureFor(0.85))
        assertEquals(EdgeHeapPressure.CRITICAL, edgeHeapPressureFor(1.0))
        assertEquals(EdgeHeapPressure.NORMAL, edgeHeapPressureFor(Double.NaN))
    }

    @Test
    fun heapValuesCannotExceedTheMaxHeap() {
        val snapshot = edgeHeapSnapshot(usedBytes = 900L, totalBytes = 900L, maxBytes = 400L)
        assertEquals(400L, snapshot.totalBytes)
        assertEquals(400L, snapshot.usedBytes)
        assertEquals(100, snapshot.percent)

        val empty = edgeHeapSnapshot(usedBytes = 0L, totalBytes = 0L, maxBytes = 0L)
        assertEquals(0.0, empty.usedRatio, 0.0001)
        assertEquals(0L, empty.freeBytes)
    }

    @Test
    fun heapLabelFormatsBytesAndPressure() {
        val snapshot = edgeHeapSnapshot(120L * 1024L * 1024L, 200L * 1024L * 1024L, 512L * 1024L * 1024L)
        assertEquals("120.0 MiB / 512.0 MiB (23%) 通常", edgeHeapLabel(snapshot))
    }

    @Test
    fun rotationKeepsProviderOverlaysAndCamera() {
        val before = EdgeStressSnapshot(
            provider = StressProvider.OPEN_MOBILE_MAPS,
            overlayEnabled = true,
            loadLevel = StressOverlayLevel.HEAVY,
            camera = EdgeCameraTarget(35.6812, 139.7671, 15.0),
            switchBurst = 10,
        )
        val after = edgeSnapshotAfterRotation(before)

        assertTrue(edgeRotationKeepsConfiguration(before, after))
        assertEquals(10, after.switchBurst)
        assertEquals(StressOverlayLevel.HEAVY, after.loadLevel)
        assertEquals(StressProvider.OPEN_MOBILE_MAPS, after.provider)
    }

    @Test
    fun processDeathRestoresTheInitialSnapshot() {
        val restored = edgeSnapshotAfterProcessDeath()
        assertEquals(StressProvider.MAPLIBRE, restored.provider)
        assertTrue(restored.overlayEnabled)
        assertEquals(StressOverlayLevel.MEDIUM, restored.loadLevel)
        assertEquals(EDGE_DEFAULT_CAMERA, restored.camera)
        assertEquals(5, restored.switchBurst)
    }

    @Test
    fun providerIndexWrapsBothDirections() {
        assertEquals(StressProvider.MAPLIBRE, StressProvider.fromIndex(0))
        assertEquals(StressProvider.OPEN_MOBILE_MAPS, StressProvider.fromIndex(1))
        assertEquals(StressProvider.MAPLIBRE, StressProvider.fromIndex(2))
        assertEquals(StressProvider.OPEN_MOBILE_MAPS, StressProvider.fromIndex(-1))
    }
}
