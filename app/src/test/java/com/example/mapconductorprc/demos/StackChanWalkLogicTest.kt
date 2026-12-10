package com.example.mapconductorprc.demos

import com.mapconductor.core.features.GeoPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StackChanWalkLogicTest {

    private val validPacket =
        """{"lat":35.6812,"lng":139.7671,"heading":72.5,"mood":"happy","speech":"おさんぽ行こう！","battery":78}"""

    private fun telemetry(
        latitude: Double = 35.6812,
        longitude: Double = 139.7671,
        heading: Double = 0.0,
        mood: StackChanMood = StackChanMood.CALM,
        speech: String = "テスト",
        battery: Int? = 80,
    ) = StackChanTelemetry(
        position = GeoPoint(latitude, longitude),
        headingDegrees = heading,
        mood = mood,
        speech = speech,
        batteryPercent = battery,
    )

    private fun accepted(
        latitude: Double = 35.6812,
        longitude: Double = 139.7671,
        speech: String = "テスト",
    ) = StackChanPacketResult.Accepted(
        telemetry = telemetry(latitude = latitude, longitude = longitude, speech = speech),
    )

    @Test
    fun parsesFullPacket() {
        val result = parseStackChanPacket(validPacket)

        assertTrue(result is StackChanPacketResult.Accepted)
        val accepted = result as StackChanPacketResult.Accepted
        assertEquals(35.6812, accepted.telemetry.latitude, 1e-9)
        assertEquals(139.7671, accepted.telemetry.longitude, 1e-9)
        assertEquals(72.5, accepted.telemetry.headingDegrees, 1e-9)
        assertEquals(StackChanMood.HAPPY, accepted.telemetry.mood)
        assertEquals("おさんぽ行こう！", accepted.telemetry.speech)
        assertEquals(78, accepted.telemetry.batteryPercent)
        assertTrue(accepted.warnings.isEmpty())
    }

    @Test
    fun missingOptionalFieldsFallBackWithWarnings() {
        val result = parseStackChanPacket("""{"lat":35.0,"lng":139.0}""")

        val accepted = result as StackChanPacketResult.Accepted
        assertEquals(0.0, accepted.telemetry.headingDegrees, 1e-9)
        assertEquals(StackChanMood.CALM, accepted.telemetry.mood)
        assertEquals("", accepted.telemetry.speech)
        assertNull(accepted.telemetry.batteryPercent)
        assertEquals(3, accepted.warnings.size)
    }

    @Test
    fun rejectsInvalidCoordinates() {
        assertTrue(parseStackChanPacket("""{"lng":139.0}""") is StackChanPacketResult.Rejected)
        assertTrue(parseStackChanPacket("""{"lat":"35.0","lng":139.0}""") is StackChanPacketResult.Rejected)
        assertTrue(parseStackChanPacket("""{"lat":95.0,"lng":139.0}""") is StackChanPacketResult.Rejected)
        assertTrue(parseStackChanPacket("""{"lat":35.0,"lng":-200.0}""") is StackChanPacketResult.Rejected)
    }

    @Test
    fun normalizesOutOfRangeHeading() {
        val negative = parseStackChanPacket(
            """{"lat":35.0,"lng":139.0,"heading":-10,"mood":"calm","battery":50}""",
        ) as StackChanPacketResult.Accepted
        val over = parseStackChanPacket(
            """{"lat":35.0,"lng":139.0,"heading":400,"mood":"calm","battery":50}""",
        ) as StackChanPacketResult.Accepted

        assertEquals(350.0, negative.telemetry.headingDegrees, 1e-9)
        assertEquals(40.0, over.telemetry.headingDegrees, 1e-9)
        assertTrue(negative.warnings.any { it.contains("正規化") })
    }

    @Test
    fun clampsBatteryAndSwitchesToSleepy() {
        val over = parseStackChanPacket(
            """{"lat":35.0,"lng":139.0,"heading":0,"mood":"happy","battery":140}""",
        ) as StackChanPacketResult.Accepted
        val negative = parseStackChanPacket(
            """{"lat":35.0,"lng":139.0,"heading":0,"mood":"excited","battery":-5}""",
        ) as StackChanPacketResult.Accepted

        assertEquals(100, over.telemetry.batteryPercent)
        assertTrue(over.warnings.any { it.contains("丸め") })
        assertEquals(0, negative.telemetry.batteryPercent)
        assertEquals(StackChanMood.SLEEPY, negative.telemetry.mood)
    }

    @Test
    fun treatsLowBatteryAsSleepy() {
        assertEquals(StackChanMood.SLEEPY, effectiveMood(StackChanMood.EXCITED, 5))
        assertEquals(StackChanMood.SLEEPY, effectiveMood(StackChanMood.HAPPY, STACK_CHAN_LOW_BATTERY_PERCENT))
        assertEquals(StackChanMood.HAPPY, effectiveMood(StackChanMood.HAPPY, STACK_CHAN_LOW_BATTERY_PERCENT + 1))
        assertEquals(StackChanMood.HAPPY, effectiveMood(StackChanMood.HAPPY, null))
    }

    @Test
    fun unknownMoodFallsBackToCalm() {
        val result = parseStackChanPacket(
            """{"lat":35.0,"lng":139.0,"heading":0,"mood":"angry","battery":80}""",
        ) as StackChanPacketResult.Accepted

        assertEquals(StackChanMood.CALM, result.telemetry.mood)
        assertTrue(result.warnings.any { it.contains("angry") })
    }

    @Test
    fun truncatesLongSpeech() {
        val longSpeech = "あ".repeat(STACK_CHAN_MAX_SPEECH_LENGTH + 20)
        val result = parseStackChanPacket(
            """{"lat":35.0,"lng":139.0,"heading":0,"mood":"happy","speech":"$longSpeech","battery":80}""",
        ) as StackChanPacketResult.Accepted

        assertEquals(STACK_CHAN_MAX_SPEECH_LENGTH, result.telemetry.speech.length)
        assertTrue(result.warnings.any { it.contains("切り詰め") })
    }

    @Test
    fun decodesEscapedStrings() {
        val result = parseStackChanPacket(
            """{"lat":35.0,"lng":139.0,"heading":0,"mood":"happy","speech":"\"やっほー\"\n元気？","battery":80}""",
        ) as StackChanPacketResult.Accepted

        assertEquals("\"やっほー\"\n元気？", result.telemetry.speech)
    }

    @Test
    fun rejectsMalformedJson() {
        listOf(
            "",
            "{",
            "[]",
            """{"lat":35.0,"lng":139.0,"}""",
            """{"lat":35.0,"lng":139.0} {"lat":36.0}""",
            """{"lat":{"value":35.0},"lng":139.0}""",
            """{"lat":35.0,"lng":[139.0]}""",
        ).forEach { payload ->
            assertTrue(
                "should reject: $payload",
                parseStackChanPacket(payload) is StackChanPacketResult.Rejected,
            )
        }
    }

    @Test
    fun smoothHeadingUsesShortestArc() {
        assertEquals(0.0, smoothHeading(350.0, 10.0, 0.5), 1e-9)
        assertEquals(355.0, smoothHeading(350.0, 0.0, 0.5), 1e-9)
        assertEquals(10.0, smoothHeading(null, 370.0), 1e-9)
        assertEquals(-20.0, shortestHeadingDelta(350.0, 330.0), 1e-9)
        assertEquals(20.0, shortestHeadingDelta(350.0, 10.0), 1e-9)
    }

    @Test
    fun receiveAppendsTrackAndAccumulatesDistance() {
        val first = StackChanWalkState().receive(accepted())
        val second = first.receive(accepted(latitude = 35.6822))

        assertEquals(2, second.acceptedPackets)
        assertEquals(2, second.track.size)
        assertTrue(second.distanceMeters > 100.0)
        assertEquals(StackChanMood.CALM, second.telemetry?.mood)
    }

    @Test
    fun tinyMovementKeepsTrackCompact() {
        val first = StackChanWalkState().receive(accepted())
        val second = first.receive(accepted(latitude = 35.68120001))

        assertEquals(2, second.acceptedPackets)
        assertEquals(1, second.track.size)
        assertEquals(0.0, second.distanceMeters, 1e-6)
        assertEquals(35.68120001, second.track.single().latitude, 1e-12)
    }

    @Test
    fun trackHistoryIsCappedAndCountsDroppedPoints() {
        var state = StackChanWalkState()
        repeat(6) { index ->
            state = state.receive(accepted(latitude = 35.6812 + index * 0.001), maxTrackPoints = 3)
        }

        assertEquals(3, state.track.size)
        assertEquals(3, state.droppedTrackPoints)
        assertEquals(35.6862, state.track.last().latitude, 1e-9)
    }

    @Test
    fun rejectedPacketKeepsLastTelemetryAndTrack() {
        val first = StackChanWalkState().receive(accepted())
        val rejected = first.receive(StackChanPacketResult.Rejected("bad packet"))

        assertEquals(1, rejected.acceptedPackets)
        assertEquals(1, rejected.rejectedPackets)
        assertEquals(first.telemetry, rejected.telemetry)
        assertEquals(first.track, rejected.track)
        assertEquals("bad packet", rejected.lastRejection)
    }

    @Test
    fun acceptedPacketStoresWarnings() {
        val state = StackChanWalkState().receive(
            StackChanPacketResult.Accepted(telemetry = telemetry(), warnings = listOf("mood 不明")),
        )

        assertEquals(listOf("mood 不明"), state.lastWarnings)
        assertNull(state.lastRejection)
    }

    @Test
    fun simulationFramesAreContinuous() {
        val frames = STACK_CHAN_SIMULATION_FRAMES

        assertTrue(frames.size > 100)
        frames.forEach { frame ->
            assertTrue(frame.headingDegrees >= 0.0)
            assertTrue(frame.headingDegrees < 360.0)
            assertTrue(frame.batteryPercent != null)
            assertTrue(frame.position.latitude in 35.67..35.70)
            assertTrue(frame.position.longitude in 139.73..139.78)
        }
        frames.zipWithNext().forEach { (from, to) ->
            assertTrue(distanceMetersBetween(from.position, to.position) > 0.0)
            assertTrue((to.batteryPercent ?: 0) <= (from.batteryPercent ?: 0))
        }
        val moods = frames.map { it.mood }.toSet()
        assertTrue(
            moods.containsAll(
                listOf(
                    StackChanMood.EXCITED,
                    StackChanMood.HAPPY,
                    StackChanMood.CALM,
                    StackChanMood.TIRED,
                    StackChanMood.SLEEPY,
                ),
            ),
        )
    }

    @Test
    fun simulationFrameWrapsAround() {
        assertEquals(
            STACK_CHAN_SIMULATION_FRAMES.last(),
            simulationFrame(-1),
        )
        assertEquals(
            STACK_CHAN_SIMULATION_FRAMES.first(),
            simulationFrame(STACK_CHAN_SIMULATION_FRAMES.size),
        )
    }

    @Test
    fun advanceSimulationStartsFromFirstFrame() {
        val first = advanceSimulation(StackChanWalkState())

        assertEquals(0, first.simulationIndex)
        assertTrue(first.isSimulating)
        assertEquals(STACK_CHAN_SIMULATION_FRAMES[0].position, first.telemetry?.position)
        assertEquals(1, first.track.size)

        val second = advanceSimulation(first)
        assertEquals(1, second.simulationIndex)
        assertEquals(2, second.track.size)
        assertTrue(second.distanceMeters > 0.0)
    }

    @Test
    fun blankSpeechFallsBackToMoodQuip() {
        val quiet = telemetry(speech = "  ", mood = StackChanMood.EXCITED)
        val talkative = telemetry(speech = "やあ！", mood = StackChanMood.SLEEPY)

        assertTrue(stackChanSpeech(quiet).isNotEmpty())
        assertTrue(stackChanSpeech(quiet) in listOf("わあ、お城が見えてきた！", "はやくはやく！", "ここ、すき！"))
        assertEquals("やあ！", stackChanSpeech(talkative))
    }

    @Test
    fun quipCyclesWithNegativeVariant() {
        val lines = listOf("わあ、お城が見えてきた！", "はやくはやく！", "ここ、すき！")

        assertEquals(lines[0], stackChanQuip(StackChanMood.EXCITED, 0))
        assertEquals(lines[2], stackChanQuip(StackChanMood.EXCITED, -1))
        assertEquals(lines[1], stackChanQuip(StackChanMood.EXCITED, 4))
    }

    @Test
    fun formatsDistanceAndBattery() {
        assertEquals("850 m", formatStackChanDistance(850.4))
        assertEquals("1.25 km", formatStackChanDistance(1250.0))
        assertEquals("78%", stackChanBatteryLabel(78))
        assertEquals("--%", stackChanBatteryLabel(null))
        assertNotNull(formatStackChanCoordinate(telemetry()))
        assertFalse(formatStackChanCoordinate(telemetry()).isBlank())
    }

    @Test
    fun moodKeysAreUniqueAndParsed() {
        StackChanMood.entries.forEach { mood ->
            assertEquals(mood, stackChanMoodFromKey(mood.jsonKey))
        }
        assertEquals(StackChanMood.entries.size, StackChanMood.entries.map { it.jsonKey }.toSet().size)
        assertNull(stackChanMoodFromKey(null))
        assertNull(stackChanMoodFromKey("unknown"))
    }
}
