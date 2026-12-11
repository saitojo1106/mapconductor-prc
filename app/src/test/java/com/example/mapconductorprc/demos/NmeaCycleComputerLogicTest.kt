package com.example.mapconductorprc.demos

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NmeaCycleComputerLogicTest {

    private val ggaSample = "\$GPGGA,123519,4807.038,N,01131.000,E,1,08,0.9,545.4,M,46.9,M,,*47"
    private val rmcSample = "\$GPRMC,123519,A,4807.038,N,01131.000,E,022.4,084.4,230394,003.1,W*6A"

    @Test
    fun checksumIsXorOfBody() {
        assertEquals(0x47, nmeaChecksum("GPGGA,123519,4807.038,N,01131.000,E,1,08,0.9,545.4,M,46.9,M,,"))
        assertEquals(0x00, nmeaChecksum(""))
    }

    @Test
    fun checksumValidationAcceptsKnownSentences() {
        assertTrue(nmeaHasValidChecksum(ggaSample))
        assertTrue(nmeaHasValidChecksum(rmcSample))
        assertTrue(nmeaHasValidChecksum("  \$GPGGA,123519,4807.038,N,01131.000,E,1,08,0.9,545.4,M,46.9,M,,*47\r\n"))
    }

    @Test
    fun checksumValidationRejectsBrokenSentences() {
        assertFalse(nmeaHasValidChecksum("\$GPGGA,123519,4807.038,N,01131.000,E,1,08,0.9,545.4,M,46.9,M,,*48"))
        assertFalse(nmeaHasValidChecksum("GPGGA,123519,4807.038,N,01131.000,E,1,08,0.9,545.4,M,46.9,M,,*47"))
        assertFalse(nmeaHasValidChecksum("\$GPGGA,123519*"))
        assertFalse(nmeaHasValidChecksum("\$*00"))
        assertFalse(nmeaHasValidChecksum("\$GPGGA,123519*ZZ"))
        assertFalse(nmeaHasValidChecksum("\$GPGGA,123519*4"))
    }

    @Test
    fun buildingSentenceAppendsUppercaseChecksum() {
        val body = "GPGGA,123519,4807.038,N,01131.000,E,1,08,0.9,545.4,M,46.9,M,,"
        assertEquals(ggaSample, nmeaSentenceWithChecksum(body))
        assertTrue(nmeaHasValidChecksum(nmeaSentenceWithChecksum("GPRMC,000001,A,3541.000,N,13946.000,E,10.0,090.0,101226,0.0,W,A")))
    }

    @Test
    fun parsesGgaFields() {
        val sentence = parseNmeaSentence(ggaSample)
        assertTrue(sentence is NmeaSentence.Gga)
        val gga = sentence as NmeaSentence.Gga
        assertEquals("123519", gga.utcTime)
        assertEquals(48.1173, gga.position!!.latitude, 1e-9)
        assertEquals(11.516666666666666, gga.position.longitude, 1e-9)
        assertEquals(NmeaFixQuality.GPS, gga.fixQuality)
        assertEquals(8, gga.satellites)
        assertEquals(0.9, gga.hdop!!, 1e-9)
        assertEquals(545.4, gga.altitudeMeters!!, 1e-9)
        assertEquals(46.9, gga.geoidSeparationMeters!!, 1e-9)
    }

    @Test
    fun parsesRmcFields() {
        val rmc = parseNmeaSentence(rmcSample) as NmeaSentence.Rmc
        assertEquals("123519", rmc.utcTime)
        assertTrue(rmc.active)
        assertEquals(48.1173, rmc.position!!.latitude, 1e-9)
        assertEquals(22.4, rmc.speedKnots!!, 1e-9)
        assertEquals(84.4, rmc.courseDegrees!!, 1e-9)
        assertEquals("230394", rmc.date)
        assertEquals(-3.1, rmc.magneticVariationDegrees!!, 1e-9)
    }

    @Test
    fun appliesSouthernAndWesternHemispheres() {
        val position = parseNmeaPosition("3348.000", "S", "07036.000", "W")
        assertNotNull(position)
        assertEquals(-33.8, position!!.latitude, 1e-9)
        assertEquals(-70.6, position.longitude, 1e-9)
    }

    @Test
    fun rejectsInvalidCoordinatesAndHemispheres() {
        assertNull(parseNmeaCoordinate("4860.000", "N"))
        assertNull(parseNmeaCoordinate("", "N"))
        assertNull(parseNmeaCoordinate("4807.038", "X"))
        assertNull(parseNmeaCoordinate("-4807.038", "N"))
        assertNull(parseNmeaPosition("4807.038", "E", "01131.000", "E"))
        assertNull(parseNmeaPosition("9500.000", "N", "01131.000", "E"))
    }

    @Test
    fun invalidFixQualityDropsPosition() {
        val sentence = "\$GPGGA,014401,3348.000,S,07036.000,W,0,00,,,M,,M,,*5C"
        val gga = parseNmeaSentence(sentence) as NmeaSentence.Gga
        assertEquals(NmeaFixQuality.INVALID, gga.fixQuality)
        assertNull(gga.position)
        assertEquals(0, gga.satellites)
        assertNull(gga.altitudeMeters)
    }

    @Test
    fun invalidRmcStatusDropsPositionAndSpeed() {
        val body = "GPRMC,123519,V,4807.038,N,01131.000,E,022.4,084.4,230394,003.1,W"
        val sentence = nmeaSentenceWithChecksum(body)
        val rmc = parseNmeaSentence(sentence) as NmeaSentence.Rmc
        assertFalse(rmc.active)
        assertNull(rmc.position)
    }

    @Test
    fun returnsNullForBrokenOrTruncatedSentences() {
        assertNull(parseNmeaSentence("\$GPGGA,123519*00"))
        assertNull(parseNmeaSentence("\$GPGGA,123519,4807.038,N*00"))
        assertNull(parseNmeaSentence("not nmea"))
    }

    @Test
    fun keepsUnknownButChecksumValidSentence() {
        val body = "GPTXT,01,01,02,hello"
        val parsed = parseNmeaSentence(nmeaSentenceWithChecksum(body))
        assertTrue(parsed is NmeaSentence.Unknown)
        val unknown = parsed as NmeaSentence.Unknown
        assertEquals("GP", unknown.talker)
        assertEquals("TXT", unknown.type)
    }

    @Test
    fun convertsKnotsToKmh() {
        assertEquals(1.852, knotsToKmh(1.0), 1e-9)
        assertEquals(41.4848, knotsToKmh(22.4), 1e-9)
        assertEquals(0.0, knotsToKmh(0.0), 1e-9)
    }

    @Test
    fun normalizesDegrees() {
        assertEquals(0.0, nmeaNormalizeDegrees(360.0), 1e-9)
        assertEquals(270.0, nmeaNormalizeDegrees(-90.0), 1e-9)
        assertEquals(45.0, nmeaNormalizeDegrees(405.0), 1e-9)
        assertEquals(0.0, nmeaNormalizeDegrees(Double.NaN), 1e-9)
    }

    @Test
    fun rejectsNonFiniteOptionalFields() {
        val gga = parseNmeaSentence(
            nmeaSentenceWithChecksum(
                "GPGGA,123519,4807.038,N,01131.000,E,1,08,NaN,NaN,M,NaN,M,,",
            ),
        ) as NmeaSentence.Gga
        assertNull(gga.hdop)
        assertNull(gga.altitudeMeters)
        assertNull(gga.geoidSeparationMeters)

        val rmc = parseNmeaSentence(
            nmeaSentenceWithChecksum(
                "GPRMC,123519,A,4807.038,N,01131.000,E,NaN,NaN,230394,NaN,W",
            ),
        ) as NmeaSentence.Rmc
        assertNull(rmc.speedKnots)
        assertNull(rmc.courseDegrees)
        assertNull(rmc.magneticVariationDegrees)
    }

    @Test
    fun negativeSpeedIsRejected() {
        val rmc = parseNmeaSentence(
            nmeaSentenceWithChecksum(
                "GPRMC,123519,A,4807.038,N,01131.000,E,-2.5,084.4,230394,003.1,W",
            ),
        ) as NmeaSentence.Rmc
        assertNull(rmc.speedKnots)
    }

    @Test
    fun computesDistanceAndBearing() {
        val tokyo = NmeaLocation(35.6812, 139.7671)
        val north = NmeaLocation(35.6912, 139.7671)
        assertEquals(1_111.95, nmeaDistanceMeters(tokyo, north), 5.0)
        assertEquals(0.0, nmeaInitialBearing(tokyo, north), 1e-6)
        assertEquals(90.0, nmeaInitialBearing(tokyo, NmeaLocation(35.6812, 139.7771)), 0.05)
    }

    @Test
    fun distanceStaysFiniteForAntipodalPoints() {
        val distance = nmeaDistanceMeters(NmeaLocation(0.0, 0.0), NmeaLocation(0.0, 180.0))

        assertTrue(distance.isFinite())
        assertEquals(Math.PI * 6_371_000.0, distance, 1.0)
    }

    @Test
    fun accumulatesDistanceSpeedAndTrackFromStream() {
        val stream = simulatedNmeaStream()
        val computer = NmeaCycleComputer()
        stream.forEach { computer.acceptRaw(it) }
        val snapshot = computer.snapshot

        assertTrue(snapshot.fix)
        assertEquals(stream.size, snapshot.sentenceCount)
        assertEquals(0, snapshot.checksumFailures)
        assertEquals(11, snapshot.satellites)
        assertNotNull(snapshot.altitudeMeters)
        assertNotNull(snapshot.position)
        assertTrue("distance=${snapshot.distanceMeters}", snapshot.distanceMeters in 4_000.0..4_500.0)
        assertTrue(snapshot.track.size > 80)
        assertEquals(snapshot.track.last(), snapshot.position)
        assertTrue(snapshot.speedKmh in 0.0..40.0)
        assertNotNull(snapshot.bearingDegrees)
    }

    @Test
    fun simulatedStreamIsChecksumValidAndAlternatesGgaRmc() {
        val stream = simulatedNmeaStream()
        assertEquals(180, stream.size)
        stream.forEachIndexed { index, sentence ->
            assertTrue("index=$index sentence=$sentence", nmeaHasValidChecksum(sentence))
            val parsed = parseNmeaSentence(sentence)
            if (index % 2 == 0) {
                assertTrue("index=$index sentence=$sentence", parsed is NmeaSentence.Gga)
            } else {
                assertTrue("index=$index sentence=$sentence", parsed is NmeaSentence.Rmc)
            }
        }
    }

    @Test
    fun invalidChecksumIncrementsFailureAndKeepsState() {
        val computer = NmeaCycleComputer()
        computer.acceptRaw(ggaSample)
        val before = computer.snapshot
        val after = computer.acceptRaw("\$GPGGA,123519,4807.038,N,01131.000,E,1,08,0.9,545.4,M,46.9,M,,*00")

        assertEquals(before.position, after.position)
        assertEquals(before.distanceMeters, after.distanceMeters, 1e-9)
        assertEquals(1, after.checksumFailures)
        assertEquals(before.sentenceCount, after.sentenceCount)
    }

    @Test
    fun noFixClearsSpeedAndFixFlag() {
        val computer = NmeaCycleComputer()
        computer.acceptRaw(rmcSample)
        assertTrue(computer.snapshot.fix)
        assertTrue(computer.snapshot.speedKmh > 0.0)

        val noFix = nmeaSentenceWithChecksum(
            "GPRMC,123520,V,4807.038,N,01131.000,E,,,,230394,003.1,W",
        )
        computer.acceptRaw(noFix)

        assertFalse(computer.snapshot.fix)
        assertEquals(0.0, computer.snapshot.speedKmh, 1e-9)
    }

    @Test
    fun trackRespectsCapacityAndResetClearsState() {
        val stream = simulatedNmeaStream()
        val computer = NmeaCycleComputer(trackCapacity = 10)
        stream.forEach { computer.acceptRaw(it) }

        assertEquals(10, computer.snapshot.track.size)

        val reset = computer.reset()
        assertNull(reset.position)
        assertEquals(0.0, reset.distanceMeters, 1e-9)
        assertTrue(reset.track.isEmpty())
        assertFalse(reset.fix)
    }

    @Test
    fun ggaWithoutFixDoesNotMoveTheTrack() {
        val computer = NmeaCycleComputer()
        computer.acceptRaw(ggaSample)
        val before = computer.snapshot

        computer.acceptRaw("\$GPGGA,014401,3348.000,S,07036.000,W,0,00,,,M,,M,,*5C")
        val after = computer.snapshot

        assertEquals(before.track, after.track)
        assertEquals(before.distanceMeters, after.distanceMeters, 1e-9)
        assertFalse(after.fix)
    }
}
