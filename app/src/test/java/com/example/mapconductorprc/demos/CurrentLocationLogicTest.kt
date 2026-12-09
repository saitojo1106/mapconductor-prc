package com.example.mapconductorprc.demos

import com.mapconductor.core.features.GeoPoint
import com.mapconductor.core.map.MapCameraPosition
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CurrentLocationLogicTest {

    @Test
    fun accuracyRadiusFallsBackAndClamps() {
        assertEquals(DEFAULT_ACCURACY_METERS, accuracyRadiusMeters(null), 0.001)
        assertEquals(MIN_ACCURACY_METERS, accuracyRadiusMeters(0.4), 0.001)
        assertEquals(MAX_ACCURACY_METERS, accuracyRadiusMeters(500.0), 0.001)
        assertEquals(12.5, accuracyRadiusMeters(12.5), 0.001)
    }

    @Test
    fun destinationPointKeepsRequestedDistance() {
        val origin = GeoPoint(35.6812, 139.7671)
        val north = destinationPoint(origin, bearingDegrees = 0.0, distanceMeters = 100.0)
        assertEquals(100.0, distanceMetersBetween(origin, north), 0.5)
        assertTrue(north.latitude > origin.latitude)
        assertEquals(origin.longitude, north.longitude, 1e-4)
    }

    @Test
    fun simulatedFixOrbitsAtConstantRadius() {
        val center = SIMULATION_CENTER
        for (tick in 0 until 30) {
            val fix = simulatedFixAt(center, tick)
            val distance = distanceMetersBetween(center, fix.position)
            assertTrue("tick=$tick distance=$distance", distance in 26.0..44.0)
            assertTrue("tick=$tick accuracy=${fix.accuracyMeters}", fix.accuracyMeters in 8.0..16.0)
            assertTrue(fix.bearingDegrees in 0.0..360.0)
        }
    }

    @Test
    fun simulatedFixWrapsOneFullTurn() {
        val center = SIMULATION_CENTER
        val first = simulatedFixAt(center, 0)
        val wrapped = simulatedFixAt(center, SIMULATION_STEPS_PER_TURN)
        assertEquals(first.position.latitude, wrapped.position.latitude, 1e-6)
        assertEquals(first.position.longitude, wrapped.position.longitude, 1e-6)
    }

    @Test
    fun followCameraKeepsPositionAndRaisesZoomFloor() {
        val current = MapCameraPosition(position = GeoPoint(35.0, 139.0), zoom = 11.0)
        val target = GeoPoint(35.6812, 139.7671)
        val followed = followCameraTarget(current, target)
        assertEquals(target.latitude, followed.position.latitude, 1e-9)
        assertEquals(target.longitude, followed.position.longitude, 1e-9)
        assertEquals(FOLLOW_MIN_ZOOM, followed.zoom, 1e-9)

        val zoomedIn = followCameraTarget(current.copy(zoom = 18.0), target)
        assertEquals(18.0, zoomedIn.zoom, 1e-9)
    }

    @Test
    fun userGestureBreaksFollowOnlyForManualMoves() {
        assertFalse(shouldKeepFollowMode(followEnabled = true, isProgrammaticMove = false))
        assertTrue(shouldKeepFollowMode(followEnabled = true, isProgrammaticMove = true))
        assertFalse(shouldKeepFollowMode(followEnabled = false, isProgrammaticMove = true))
    }

    @Test
    fun jitterBelowThresholdIsIgnored() {
        val previous = GeoPoint(35.6812, 139.7671)
        val jitter = destinationPoint(previous, bearingDegrees = 90.0, distanceMeters = 0.5)
        val realMove = destinationPoint(previous, bearingDegrees = 90.0, distanceMeters = 4.0)
        assertFalse(shouldAcceptFix(previous, jitter))
        assertTrue(shouldAcceptFix(previous, realMove))
        assertTrue(shouldAcceptFix(null, jitter))
    }
}
