package com.example.mapconductorprc.demos

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TiltCompassTest {

    @Test
    fun normalizeBearingKeepsValuesInRange() {
        assertEquals(0.0, normalizeBearing(0.0), 1e-9)
        assertEquals(90.0, normalizeBearing(90.0), 1e-9)
        assertEquals(359.9, normalizeBearing(359.9), 1e-9)
    }

    @Test
    fun normalizeBearingWrapsFullTurn() {
        assertEquals(0.0, normalizeBearing(360.0), 1e-9)
        assertEquals(0.0, normalizeBearing(720.0), 1e-9)
        assertEquals(90.0, normalizeBearing(450.0), 1e-9)
        assertEquals(5.0, normalizeBearing(725.0), 1e-9)
    }

    @Test
    fun normalizeBearingWrapsNegativeValues() {
        assertEquals(270.0, normalizeBearing(-90.0), 1e-9)
        assertEquals(315.0, normalizeBearing(-45.0), 1e-9)
        assertEquals(270.0, normalizeBearing(-450.0), 1e-9)
    }

    @Test
    fun normalizeBearingFallsBackToZeroForNonFiniteInput() {
        assertEquals(0.0, normalizeBearing(Double.NaN), 1e-9)
        assertEquals(0.0, normalizeBearing(Double.POSITIVE_INFINITY), 1e-9)
        assertEquals(0.0, normalizeBearing(Double.NEGATIVE_INFINITY), 1e-9)
    }

    @Test
    fun normalizeTiltClampsToZeroToSixty() {
        assertEquals(0.0, normalizeTilt(-10.0), 1e-9)
        assertEquals(0.0, normalizeTilt(0.0), 1e-9)
        assertEquals(45.0, normalizeTilt(45.0), 1e-9)
        assertEquals(60.0, normalizeTilt(60.0), 1e-9)
        assertEquals(60.0, normalizeTilt(75.0), 1e-9)
    }

    @Test
    fun normalizeTiltFallsBackToZeroForNonFiniteInput() {
        assertEquals(0.0, normalizeTilt(Double.NaN), 1e-9)
        assertEquals(0.0, normalizeTilt(Double.NEGATIVE_INFINITY), 1e-9)
    }

    @Test
    fun compassNeedlePointsUpWhenFacingNorth() {
        assertEquals(0f, compassNeedleRotation(0.0), 1e-6f)
        assertEquals(0f, compassNeedleRotation(360.0), 1e-6f)
    }

    @Test
    fun compassNeedleRotatesOppositeToBearing() {
        // bearing 90（東が上）では北は画面左を向くので 270°
        assertEquals(270f, compassNeedleRotation(90.0), 1e-6f)
        assertEquals(180f, compassNeedleRotation(180.0), 1e-6f)
        assertEquals(90f, compassNeedleRotation(270.0), 1e-6f)
        assertEquals(315f, compassNeedleRotation(45.0), 1e-6f)
    }

    @Test
    fun compassNeedleRotationHandlesNegativeAndWrappedBearings() {
        assertEquals(90f, compassNeedleRotation(-90.0), 1e-6f)
        assertEquals(315f, compassNeedleRotation(405.0), 1e-6f)
        assertEquals(0f, compassNeedleRotation(-360.0), 1e-6f)
    }

    @Test
    fun compassNeedleRotationStaysInOneTurn() {
        (0..720 step 7).forEach { raw ->
            val rotation = compassNeedleRotation(raw.toDouble())
            assertTrue("bearing=$raw rotation=$rotation", rotation in 0f..360f)
        }
    }

    @Test
    fun rotateBearingByWrapsClockwise() {
        assertEquals(80.0, rotateBearingBy(350.0, 90.0), 1e-9)
        assertEquals(0.0, rotateBearingBy(270.0, 90.0), 1e-9)
        assertEquals(80.0, rotateBearingBy(-10.0, 90.0), 1e-9)
        assertEquals(45.0, rotateBearingBy(405.0, 0.0), 1e-9)
    }

    @Test
    fun presetsAreTopDownAndThreeDimensional() {
        assertEquals(listOf("top-down", "marunouchi-3d"), TILT_PRESETS.map { it.id })

        val topDown = TILT_PRESETS.first { it.id == "top-down" }
        assertEquals(0.0, topDown.tilt, 1e-9)
        assertEquals(0.0, topDown.bearing, 1e-9)

        val threeD = TILT_PRESETS.first { it.id == "marunouchi-3d" }
        assertEquals(55.0, threeD.tilt, 1e-9)
        assertEquals(0.0, threeD.bearing, 1e-9)
        assertTrue(threeD.zoom > topDown.zoom)
    }

    @Test
    fun presetValuesStayWithinSupportedRanges() {
        TILT_PRESETS.forEach { preset ->
            assertEquals(preset.tilt, normalizeTilt(preset.tilt), 1e-9)
            assertEquals(preset.bearing, normalizeBearing(preset.bearing), 1e-9)
            assertTrue("zoom=${preset.zoom}", preset.zoom >= 0.0)
            assertTrue("label=${preset.label}", preset.label.isNotBlank())
        }
    }
}
