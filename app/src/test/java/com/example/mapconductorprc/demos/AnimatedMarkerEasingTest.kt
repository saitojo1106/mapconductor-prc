package com.example.mapconductorprc.demos

import com.mapconductor.core.features.GeoPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AnimatedMarkerEasingTest {

    @Test
    fun easingClampsFractionAndKeepsEndpoints() {
        MoveEasing.entries.forEach { easing ->
            assertEquals(0f, applyEasing(easing, -0.5f), 0.0001f)
            assertEquals(0f, applyEasing(easing, 0f), 0.0001f)
            assertEquals(1f, applyEasing(easing, 1f), 0.0001f)
            assertEquals(1f, applyEasing(easing, 1.5f), 0.0001f)
        }
    }

    @Test
    fun linearEasingPassesFractionThrough() {
        assertEquals(0.25f, applyEasing(MoveEasing.LINEAR, 0.25f), 0.0001f)
        assertEquals(0.6f, applyEasing(MoveEasing.LINEAR, 0.6f), 0.0001f)
    }

    @Test
    fun easeInOutCubicIsSlowAtBothEnds() {
        val early = applyEasing(MoveEasing.EASE_IN_OUT_CUBIC, 0.25f)
        val middle = applyEasing(MoveEasing.EASE_IN_OUT_CUBIC, 0.5f)
        val late = applyEasing(MoveEasing.EASE_IN_OUT_CUBIC, 0.75f)

        assertEquals(0.0625f, early, 0.0001f)
        assertEquals(0.5f, middle, 0.0001f)
        assertEquals(0.9375f, late, 0.0001f)
        assertTrue(early < 0.25f)
        assertTrue(late > 0.75f)
    }

    @Test
    fun easeOutCubicStartsFast() {
        val value = applyEasing(MoveEasing.EASE_OUT_CUBIC, 0.5f)

        assertEquals(0.875f, value, 0.0001f)
        assertTrue(value > 0.5f)
    }

    @Test
    fun lerpGeoPointInterpolatesLatitudeAndLongitude() {
        val from = GeoPoint(35.0, 139.0)
        val to = GeoPoint(36.0, 141.0)

        val start = lerpGeoPoint(from, to, 0f)
        val middle = lerpGeoPoint(from, to, 0.5f)
        val end = lerpGeoPoint(from, to, 1f)
        val clamped = lerpGeoPoint(from, to, 2f)

        assertEquals(35.0, start.latitude, 0.000001)
        assertEquals(139.0, start.longitude, 0.000001)
        assertEquals(35.5, middle.latitude, 0.000001)
        assertEquals(140.0, middle.longitude, 0.000001)
        assertEquals(36.0, end.latitude, 0.000001)
        assertEquals(141.0, end.longitude, 0.000001)
        assertEquals(36.0, clamped.latitude, 0.000001)
        assertEquals(141.0, clamped.longitude, 0.000001)
    }

    @Test
    fun pulseRadiusAndAlphaFollowPhase() {
        assertEquals(80.0, pulseRadiusMeters(0f), 0.000001)
        assertEquals(400.0, pulseRadiusMeters(1f), 0.000001)
        assertEquals(240.0, pulseRadiusMeters(0.5f), 0.000001)
        assertEquals(400.0, pulseRadiusMeters(2f), 0.000001)

        assertEquals(0.35f, pulseAlpha(0f), 0.0001f)
        assertEquals(0f, pulseAlpha(1f), 0.0001f)
        assertEquals(0.175f, pulseAlpha(0.5f), 0.0001f)
    }
}
