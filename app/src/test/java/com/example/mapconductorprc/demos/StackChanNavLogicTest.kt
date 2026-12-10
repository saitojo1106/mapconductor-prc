package com.example.mapconductorprc.demos

import com.mapconductor.core.features.GeoPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StackChanNavLogicTest {

    private val tokyoStation = GeoPoint(35.681236, 139.767125)
    private val tokyoTower = GeoPoint(35.658581, 139.745433)
    private val imperialPalace = GeoPoint(35.685175, 139.752800)

    @Test
    fun bearingPointsToCardinalDirections() {
        val origin = tokyoStation
        assertEquals(0.0, bearingDegrees(origin, GeoPoint(origin.latitude + 0.01, origin.longitude)), 1e-6)
        assertEquals(90.0, bearingDegrees(origin, GeoPoint(origin.latitude, origin.longitude + 0.01)), 0.01)
        assertEquals(180.0, bearingDegrees(origin, GeoPoint(origin.latitude - 0.01, origin.longitude)), 1e-6)
        assertEquals(270.0, bearingDegrees(origin, GeoPoint(origin.latitude, origin.longitude - 0.01)), 0.01)
    }

    @Test
    fun bearingToTokyoTowerIsSouthWest() {
        val bearing = bearingDegrees(tokyoStation, tokyoTower)
        assertEquals(217.884, bearing, 0.01)
        assertTrue(bearing in 0.0..360.0)
    }

    @Test
    fun bearingStaysInRangeForEveryQuadrant() {
        listOf(tokyoStation, tokyoTower, imperialPalace).forEach { from ->
            listOf(tokyoStation, tokyoTower, imperialPalace).forEach { to ->
                val bearing = bearingDegrees(from, to)
                assertTrue("from=$from to=$to bearing=$bearing", bearing in 0.0..360.0)
            }
        }
    }

    @Test
    fun bearingFallsBackToZeroForNonFiniteCoordinates() {
        val broken = GeoPoint(Double.NaN, 139.0)
        assertEquals(0.0, bearingDegrees(tokyoStation, broken), 1e-9)
        assertEquals(0.0, bearingDegrees(broken, tokyoStation), 1e-9)
    }

    @Test
    fun distanceMatchesKnownTokyoValues() {
        val distance = haversineDistanceMeters(tokyoStation, tokyoTower)
        assertEquals(3191.5, distance, 1.0)
        assertEquals(distance, haversineDistanceMeters(tokyoTower, tokyoStation), 1e-6)
        assertEquals(0.0, haversineDistanceMeters(tokyoStation, tokyoStation), 1e-9)
    }

    @Test
    fun distanceOfOneDegreeLatitudeIsAbout111Km() {
        val distance = haversineDistanceMeters(
            GeoPoint(35.0, 139.0),
            GeoPoint(36.0, 139.0),
        )
        assertEquals(111_195.0, distance, 50.0)
    }

    @Test
    fun distanceFallsBackToZeroForNonFiniteCoordinates() {
        assertEquals(0.0, haversineDistanceMeters(tokyoStation, GeoPoint(Double.NaN, 0.0)), 1e-9)
    }

    @Test
    fun relativeAngleWrapsAcrossNorth() {
        assertEquals(20.0, relativeAngle(10.0, 350.0), 1e-9)
        assertEquals(-20.0, relativeAngle(350.0, 10.0), 1e-9)
        assertEquals(0.0, relativeAngle(0.0, 0.0), 1e-9)
        assertEquals(90.0, relativeAngle(90.0, 0.0), 1e-9)
        assertEquals(-90.0, relativeAngle(270.0, 0.0), 1e-9)
    }

    @Test
    fun relativeAngleIsHalfOpenAtOneHundredEighty() {
        assertEquals(-180.0, relativeAngle(180.0, 0.0), 1e-9)
        assertEquals(-180.0, relativeAngle(0.0, 180.0), 1e-9)
    }

    @Test
    fun relativeAngleHandlesUnwrappedInputs() {
        assertEquals(10.0, relativeAngle(725.0, 355.0), 1e-9)
        assertEquals(-10.0, relativeAngle(-5.0, 5.0), 1e-9)
        assertEquals(0.0, relativeAngle(Double.NaN, 0.0), 1e-9)
    }

    @Test
    fun servoPanClampsToPlusMinusNinety() {
        assertEquals(0.0, servoPanDegrees(0.0), 1e-9)
        assertEquals(45.0, servoPanDegrees(45.0), 1e-9)
        assertEquals(-45.0, servoPanDegrees(-45.0), 1e-9)
        assertEquals(PAN_LIMIT_DEGREES, servoPanDegrees(120.0), 1e-9)
        assertEquals(-PAN_LIMIT_DEGREES, servoPanDegrees(-120.0), 1e-9)
        assertEquals(0.0, servoPanDegrees(Double.NaN), 1e-9)
    }

    @Test
    fun servoPanReportsWhetherTheTargetIsReachable() {
        assertTrue(isPanReachable(90.0))
        assertTrue(isPanReachable(-90.0))
        assertTrue(!isPanReachable(90.1))
        assertTrue(!isPanReachable(-135.0))
    }

    @Test
    fun servoTiltTurnsDownwardWhenTheGoalIsNear() {
        assertEquals(TILT_NEAR_DEGREES, servoTiltDegrees(0.0), 1e-9)
        assertEquals(TILT_NEAR_DEGREES, servoTiltDegrees(10.0), 1e-9)
        assertEquals(25.0, servoTiltDegrees(255.0), 1e-9)
        assertEquals(TILT_FAR_DEGREES, servoTiltDegrees(500.0), 1e-9)
        assertEquals(TILT_FAR_DEGREES, servoTiltDegrees(12_000.0), 1e-9)
        assertEquals(0.0, servoTiltDegrees(Double.NaN), 1e-9)
    }

    @Test
    fun compassDirectionUsesFortyFiveDegreeSectors() {
        assertEquals(CompassDirection.NORTH, compassDirection(0.0))
        assertEquals(CompassDirection.NORTH, compassDirection(22.0))
        assertEquals(CompassDirection.NORTH_EAST, compassDirection(23.0))
        assertEquals(CompassDirection.NORTH_EAST, compassDirection(45.0))
        assertEquals(CompassDirection.EAST, compassDirection(90.0))
        assertEquals(CompassDirection.SOUTH, compassDirection(180.0))
        assertEquals(CompassDirection.WEST, compassDirection(270.0))
        assertEquals(CompassDirection.NORTH_WEST, compassDirection(315.0))
        assertEquals(CompassDirection.NORTH, compassDirection(359.9))
        assertEquals(CompassDirection.NORTH, compassDirection(-10.0))
    }

    @Test
    fun distanceLabelSwitchesFromMetersToKilometers() {
        assertEquals("0m", formatNavDistance(0.0))
        assertEquals("120m", formatNavDistance(120.4))
        assertEquals("999m", formatNavDistance(999.4))
        assertEquals("1.0km", formatNavDistance(1_000.0))
        assertEquals("3.2km", formatNavDistance(3_191.5))
        assertEquals("12.0km", formatNavDistance(12_000.0))
    }

    @Test
    fun speechGuidesRightLeftAndStraight() {
        val right = navSpeech(CompassDirection.NORTH, 120.0, 30.0)
        assertTrue(right, right.contains("目的地は北、120m先です。"))
        assertTrue(right, right.contains("右に30度向けてください。"))

        val left = navSpeech(CompassDirection.SOUTH_WEST, 3_191.5, -45.0)
        assertTrue(left, left.contains("目的地は南西、3.2km先です。"))
        assertTrue(left, left.contains("左に45度向けてください。"))

        val straight = navSpeech(CompassDirection.EAST, 800.0, 10.0)
        assertTrue(straight, straight.contains("まっすぐ向いています。"))
    }

    @Test
    fun speechMentionsServoLimitWhenTargetIsBehind() {
        val rightLimit = navSpeech(CompassDirection.WEST, 500.0, 120.0)
        assertTrue(rightLimit, rightLimit.contains("サーボは右いっぱいです。"))
        val leftLimit = navSpeech(CompassDirection.WEST, 500.0, -120.0)
        assertTrue(leftLimit, leftLimit.contains("サーボは左いっぱいです。"))
    }

    @Test
    fun speechUsesArrivalMessageWhenVeryClose() {
        val speech = navSpeech(CompassDirection.NORTH, 4.0, 0.0)
        assertTrue(speech, speech.contains("目的地はすぐそこです。"))
    }

    @Test
    fun commandCarriesBearingDistanceAndServoAngles() {
        val command = buildStackChanNavCommand(
            current = tokyoStation,
            destination = tokyoTower,
            destinationName = "東京タワー",
            headingDegrees = 200.0,
        )

        assertEquals("東京タワー", command.destinationName)
        assertEquals(217.884, command.bearingDegrees, 0.01)
        assertEquals(17.884, command.relativeDegrees, 0.01)
        assertEquals(3191.5, command.distanceMeters, 1.0)
        assertEquals(17.9, command.panDegrees, 0.1)
        assertEquals(TILT_FAR_DEGREES, command.tiltDegrees, 0.1)
        assertEquals(CompassDirection.SOUTH_WEST, command.direction)
    }

    @Test
    fun commandJsonIsDeterministicAndDeviceFriendly() {
        val command = buildStackChanNavCommand(
            current = tokyoStation,
            destination = tokyoTower,
            destinationName = "東京タワー",
            headingDegrees = 200.0,
        )

        val expected = "{\"type\":\"nav\",\"seq\":7," +
            "\"destination\":{\"name\":\"東京タワー\",\"lat\":35.658581,\"lon\":139.745433}," +
            "\"bearing\":217.9,\"relative\":17.9,\"distance_m\":3191.5," +
            "\"servo\":{\"pan\":17.9,\"tilt\":10.0}," +
            "\"speech\":\"目的地は南西、3.2km先です。右に18度向けてください。\",\"heading\":200.0}"

        assertEquals(expected, command.toJson(seq = 7))
    }

    @Test
    fun commandJsonEscapesQuotesAndBackslashes() {
        val command = StackChanNavCommand(
            destination = GeoPoint(1.0, 2.0),
            destinationName = "A\"B\\C",
            headingDegrees = 0.0,
            bearingDegrees = 0.0,
            relativeDegrees = 0.0,
            distanceMeters = 0.0,
            panDegrees = 0.0,
            tiltDegrees = 0.0,
            direction = CompassDirection.NORTH,
            speech = "line1\nline2",
        )

        val json = command.toJson(seq = 1)
        assertTrue(json, json.contains("\"name\":\"A\\\"B\\\\C\""))
        assertTrue(json, json.contains("\"speech\":\"line1\\nline2\""))
    }

    @Test
    fun jsonRoundTripsThroughAckParser() {
        val command = buildStackChanNavCommand(
            current = tokyoStation,
            destination = imperialPalace,
            destinationName = "皇居",
            headingDegrees = 45.0,
        )
        val ack = parseStackChanAck("{\"type\":\"ack\",\"seq\":3,\"pan\":-12.5,\"tilt\":8.0}")
        assertEquals(3, ack?.seq)
        assertEquals(-12.5, ack?.panDegrees ?: 0.0, 1e-9)
        assertEquals(8.0, ack?.tiltDegrees ?: 0.0, 1e-9)
        assertTrue(command.panDegrees in -PAN_LIMIT_DEGREES..PAN_LIMIT_DEGREES)
    }
}
