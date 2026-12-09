package com.example.mapconductorprc.demos

import com.mapconductor.core.features.GeoPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MarkerClusteringTest {

    private fun spot(id: String, latitude: Double, longitude: Double) = ClusteringSpot(
        id = id,
        name = id,
        hubName = "test",
        position = GeoPoint(latitude, longitude),
    )

    @Test
    fun zoomIsFlooredToHalfSteps() {
        assertEquals(12.5, zoomBucket(12.7), 1e-9)
        assertEquals(12.5, zoomBucket(12.5), 1e-9)
        assertEquals(12.0, zoomBucket(12.49), 1e-9)
    }

    @Test
    fun cellSizeDegreesHalvesWhenZoomIncreasesByOne() {
        assertEquals(
            cellSizeDegrees(11.0) / 2.0,
            cellSizeDegrees(12.0),
            1e-12,
        )
    }

    @Test
    fun closePointsFormOneClusterAtLowZoom() {
        val spots = listOf(
            spot("a", 35.6812, 139.7671),
            spot("b", 35.6812, 139.7691),
        )

        val result = computeClustering(spots, zoom = 11.0, enabled = true)

        assertEquals(1, result.clusters.size)
        assertEquals(2, result.clusters.single().count)
        assertEquals(0, result.singles.size)
        assertEquals(1, result.displayedCount)
        assertEquals(35.6812, result.clusters.single().center.latitude, 1e-9)
        assertEquals(139.7681, result.clusters.single().center.longitude, 1e-9)
    }

    @Test
    fun closePointsSeparateAtHighZoom() {
        val spots = listOf(
            spot("a", 35.6812, 139.7671),
            spot("b", 35.6812, 139.7691),
        )

        val result = computeClustering(spots, zoom = 17.0, enabled = true)

        assertEquals(0, result.clusters.size)
        assertEquals(2, result.singles.size)
    }

    @Test
    fun farPointsStaySingleAtLowZoom() {
        val spots = listOf(
            spot("tokyo", 35.6812, 139.7671),
            spot("shibuya", 35.6580, 139.7016),
        )

        val result = computeClustering(spots, zoom = 11.0, enabled = true)

        assertEquals(0, result.clusters.size)
        assertEquals(2, result.singles.size)
    }

    @Test
    fun disabledClusteringReturnsAllPointsAsSingles() {
        val spots = listOf(
            spot("a", 35.6812, 139.7671),
            spot("b", 35.6812, 139.7691),
        )

        val result = computeClustering(spots, zoom = 11.0, enabled = false)

        assertEquals(0, result.clusters.size)
        assertEquals(spots, result.singles)
    }

    @Test
    fun generatedSpotsContainTwoHundredUniquePointsAcrossFourHubs() {
        val spots = generateClusteringSpots()

        assertEquals(200, spots.size)
        assertEquals(200, spots.map { it.id }.toSet().size)
        assertEquals(
            setOf("東京駅", "渋谷駅", "新宿駅", "浅草駅"),
            spots.map { it.hubName }.toSet(),
        )
    }

    @Test
    fun generatedSpotsClusterAtLowZoom() {
        val result = computeClustering(generateClusteringSpots(), zoom = 11.5, enabled = true)

        assertTrue(result.clusters.isNotEmpty())
        assertTrue(result.displayedCount < 200)
        assertEquals(
            200,
            result.clusters.sumOf { it.count } + result.singles.size,
        )
    }

    @Test
    fun suggestedZoomFitsWideCluster() {
        val spots = listOf(
            spot("a", 35.63, 139.76),
            spot("b", 35.73, 139.76),
        )

        assertEquals(11.813781191217037, suggestedZoomForCluster(spots, currentZoom = 10.0), 1e-9)
    }

    @Test
    fun suggestedZoomIsCappedToThreeStepsAboveCurrent() {
        val spots = listOf(
            spot("a", 35.675, 139.76),
            spot("b", 35.685, 139.76),
        )

        assertEquals(14.5, suggestedZoomForCluster(spots, currentZoom = 11.5), 1e-9)
    }

    @Test
    fun suggestedZoomForIdenticalPointsAddsTwoSteps() {
        val spots = listOf(
            spot("a", 35.6812, 139.7671),
            spot("b", 35.6812, 139.7671),
        )

        assertEquals(17.0, suggestedZoomForCluster(spots, currentZoom = 15.0), 1e-9)
        assertEquals(18.0, suggestedZoomForCluster(spots, currentZoom = 17.5), 1e-9)
    }

    @Test
    fun suggestedZoomForEmptySpotsKeepsCurrentZoom() {
        assertEquals(13.25, suggestedZoomForCluster(emptyList(), currentZoom = 13.25), 1e-9)
    }
}
