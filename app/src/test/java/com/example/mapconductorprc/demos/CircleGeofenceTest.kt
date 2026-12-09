package com.example.mapconductorprc.demos

import com.mapconductor.core.features.GeoPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CircleGeofenceTest {

    private val tokyoStation = GeoPoint(35.6812, 139.7671)

    @Test
    fun distanceToSamePointIsZero() {
        assertEquals(0.0, geofenceDistanceMeters(tokyoStation, tokyoStation), 1e-9)
    }

    @Test
    fun distanceToNihonbashiIsAboutEightHundredMeters() {
        val nihonbashi = GEOFENCE_SPOTS.first { it.id == "nihonbashi" }.position

        val distance = geofenceDistanceMeters(tokyoStation, nihonbashi)

        assertTrue("distance=$distance", distance in 700.0..900.0)
    }

    @Test
    fun distanceIsSymmetric() {
        val ueno = GEOFENCE_SPOTS.first { it.id == "ueno" }.position

        assertEquals(
            geofenceDistanceMeters(tokyoStation, ueno),
            geofenceDistanceMeters(ueno, tokyoStation),
            1e-6,
        )
    }

    @Test
    fun uenoIsOutsideTwoKilometerRadius() {
        val ueno = GEOFENCE_SPOTS.first { it.id == "ueno" }.position

        assertTrue(geofenceDistanceMeters(tokyoStation, ueno) > 2000.0)
    }

    @Test
    fun oneSpotIsInsideTwoHundredMeterRadius() {
        val inside = spotsWithinRadius(tokyoStation, 200.0)

        assertEquals(listOf("tokyo-station-south"), inside.map { it.id })
    }

    @Test
    fun oneKilometerRadiusContainsFourSpots() {
        val inside = spotsWithinRadius(tokyoStation, 1000.0).map { it.id }.toSet()

        assertEquals(
            setOf("tokyo-station-south", "otemachi", "yurakucho", "nihonbashi"),
            inside,
        )
    }

    @Test
    fun twoKilometerRadiusLeavesOnlyUenoOutside() {
        val inside = spotsWithinRadius(tokyoStation, 2000.0).map { it.id }.toSet()

        assertEquals(9, inside.size)
        assertFalse("ueno" in inside)
    }

    @Test
    fun spotExactlyOnRadiusIsInside() {
        val otemachi = GEOFENCE_SPOTS.first { it.id == "otemachi" }.position
        val exactRadius = geofenceDistanceMeters(tokyoStation, otemachi)

        val inside = spotsWithinRadius(tokyoStation, exactRadius)

        assertTrue(spotIdIn(inside, "otemachi"))
    }

    private fun spotIdIn(spots: List<GeofenceSpot>, id: String): Boolean =
        spots.any { it.id == id }
}
