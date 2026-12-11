package com.example.mapconductorprc.demos

import com.mapconductor.core.features.GeoPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LoraMeshMapLogicTest {

    private val now = LORA_SIM_START_EPOCH_SECONDS

    private val meshtasticRadioPacket = """
        {
          "id": 112233,
          "from": 2712847316,
          "to": 4294967295,
          "rxTime": 1765000123,
          "rxRssi": -92,
          "rxSnr": 7.25,
          "hopStart": 3,
          "hopLimit": 1,
          "decoded": {
            "portnum": "POSITION_APP",
            "position": {
              "latitudeI": 362899000,
              "longitudeI": 1376479000,
              "time": 1765000120
            },
            "user": { "shortName": "TARO" },
            "deviceMetrics": { "batteryLevel": 82 }
          }
        }
    """.trimIndent()

    @Test
    fun parsesMeshtasticRadioPacket() {
        val packets = parseLoraPackets(meshtasticRadioPacket)
        assertEquals(1, packets.size)
        val packet = packets.single()
        assertEquals("!a1b2c3d4", packet.nodeId)
        assertEquals("TARO", packet.shortName)
        assertEquals(36.2899, packet.position.latitude, 1e-9)
        assertEquals(137.6479, packet.position.longitude, 1e-9)
        assertEquals(-92, packet.rssiDbm)
        assertEquals(7.25, packet.snrDb!!, 1e-9)
        assertEquals(82, packet.batteryPercent)
        assertEquals(1765000120L, packet.lastSeenEpochSeconds)
        assertEquals(2, packet.hopsAway)
        assertEquals(112233L, packet.packetId)
    }

    @Test
    fun parsesFlatPacketWithStringNumbers() {
        val json = """
            {
              "nodeId": "!f6a7b8c9",
              "shortName": "YUI",
              "latitude": 36.2861,
              "longitude": 137.6358,
              "rssi": "-110",
              "snr": "-6.0",
              "batteryPercent": 21,
              "timestamp": 1765000200
            }
        """.trimIndent()
        val packet = parseLoraPackets(json, fallbackTimestampSeconds = now).single()
        assertEquals("!f6a7b8c9", packet.nodeId)
        assertEquals("YUI", packet.shortName)
        assertEquals(-110, packet.rssiDbm)
        assertEquals(-6.0, packet.snrDb!!, 1e-9)
        assertEquals(21, packet.batteryPercent)
        assertEquals(1765000200L, packet.lastSeenEpochSeconds)
        assertNull(packet.hopsAway)
    }

    @Test
    fun rejectsNonFiniteStringNumbers() {
        val badPosition = """{"nodeId":"!a","latitude":"Infinity","longitude":137.0}"""
        assertTrue(parseLoraPackets(badPosition).isEmpty())

        val badSnr = """
            {"nodeId":"!a","latitude":36.0,"longitude":137.0,"rssi":-90,"snr":"Infinity"}
        """.trimIndent()
        val packet = parseLoraPackets(badSnr).single()
        assertNull(packet.snrDb)
    }

    @Test
    fun usesFallbackTimestampWhenPacketHasNoTime() {
        val json = """{"nodeId":"!abc","latitude":36.0,"longitude":137.0}"""
        val packet = parseLoraPackets(json, fallbackTimestampSeconds = 1_700_000_000L).single()
        assertEquals(1_700_000_000L, packet.lastSeenEpochSeconds)
    }

    @Test
    fun parsesArrayAndNdjsonSkippingBrokenLines() {
        val array = "[$meshtasticRadioPacket]"
        assertEquals(1, parseLoraPackets(array).size)

        val ndjson = """
            {"nodeId":"!a","latitude":36.1,"longitude":137.1}
            not a json line
            {"nodeId":"!b","latitude":36.2,"longitude":137.2}
        """.trimIndent()
        val packets = parseLoraPackets(ndjson)
        assertEquals(listOf("!a", "!b"), packets.map { it.nodeId })
    }

    @Test
    fun rejectsPacketsWithoutUsablePosition() {
        assertTrue(
            parseLoraPackets("""{"nodeId":"!a","latitude":0,"longitude":0}""").isEmpty(),
        )
        assertTrue(
            parseLoraPackets("""{"nodeId":"!a","latitude":91,"longitude":137}""").isEmpty(),
        )
        assertTrue(
            parseLoraPackets("""{"nodeId":"!a","latitude":36}""").isEmpty(),
        )
        assertTrue(
            parseLoraPackets("""{"latitude":36,"longitude":137}""").isEmpty(),
        )
        assertTrue(parseLoraPackets("").isEmpty())
    }

    @Test
    fun mergesLatestPacketPerNodeAndFillsMissingFields() {
        val older = LoraPositionPacket(
            nodeId = "!a1",
            shortName = "TARO",
            position = GeoPoint(36.28, 137.64),
            rssiDbm = -70,
            snrDb = 8.0,
            batteryPercent = 80,
            lastSeenEpochSeconds = 100L,
            hopsAway = 0,
            packetId = 1L,
        )
        val newer = older.copy(
            shortName = null,
            position = GeoPoint(36.29, 137.65),
            rssiDbm = -95,
            snrDb = null,
            batteryPercent = null,
            lastSeenEpochSeconds = 200L,
            packetId = 2L,
        )
        val nodes = mergeLoraNodes(listOf(newer, older))
        assertEquals(1, nodes.size)
        val node = nodes.single()
        assertEquals("TARO", node.shortName)
        assertEquals(36.29, node.position.latitude, 1e-9)
        assertEquals(-95, node.rssiDbm)
        assertNull(node.snrDb)
        assertEquals(80, node.batteryPercent)
        assertEquals(200L, node.lastSeenEpochSeconds)
    }

    @Test
    fun mergedNodeFallsBackToNodeIdAsName() {
        val packet = LoraPositionPacket(
            nodeId = "!deadbeef",
            shortName = null,
            position = GeoPoint(36.0, 137.0),
            rssiDbm = null,
            snrDb = null,
            batteryPercent = null,
            lastSeenEpochSeconds = now,
            hopsAway = null,
            packetId = null,
        )
        assertEquals("!deadbeef", mergeLoraNodes(listOf(packet)).single().shortName)
    }

    @Test
    fun signalRankUsesWorseOfRssiAndSnr() {
        assertEquals(LoraSignalRank.EXCELLENT, loraSignalRank(-70, 9.0))
        assertEquals(LoraSignalRank.GOOD, loraSignalRank(-88, 7.0))
        assertEquals(LoraSignalRank.FAIR, loraSignalRank(-70, -2.0))
        assertEquals(LoraSignalRank.POOR, loraSignalRank(-70, -10.0))
        assertEquals(LoraSignalRank.POOR, loraSignalRank(-120, null))
        assertEquals(LoraSignalRank.EXCELLENT, loraSignalRank(null, 9.0))
        assertEquals(LoraSignalRank.UNKNOWN, loraSignalRank(null, null))
    }

    @Test
    fun signalRankThresholdsAreInclusive() {
        assertEquals(LoraSignalRank.EXCELLENT, loraSignalRank(-85, null))
        assertEquals(LoraSignalRank.GOOD, loraSignalRank(-86, null))
        assertEquals(LoraSignalRank.GOOD, loraSignalRank(-100, null))
        assertEquals(LoraSignalRank.FAIR, loraSignalRank(-101, null))
        assertEquals(LoraSignalRank.FAIR, loraSignalRank(-115, null))
        assertEquals(LoraSignalRank.POOR, loraSignalRank(-116, null))

        assertEquals(3, loraSnrScore(5.0))
        assertEquals(2, loraSnrScore(0.0))
        assertEquals(1, loraSnrScore(-7.0))
        assertEquals(0, loraSnrScore(-7.1))
        assertEquals(4, LoraSignalRank.EXCELLENT.bars)
        assertEquals(0, LoraSignalRank.UNKNOWN.bars)
    }

    @Test
    fun estimatedPeerLinkRankDecaysWithDistance() {
        assertEquals(LoraSignalRank.EXCELLENT, loraEstimatedLinkRank(100.0, 1_500.0))
        assertEquals(LoraSignalRank.GOOD, loraEstimatedLinkRank(600.0, 1_500.0))
        assertEquals(LoraSignalRank.FAIR, loraEstimatedLinkRank(1_000.0, 1_500.0))
        assertEquals(LoraSignalRank.POOR, loraEstimatedLinkRank(1_400.0, 1_500.0))
        assertEquals(LoraSignalRank.UNKNOWN, loraEstimatedLinkRank(1_600.0, 1_500.0))
        assertEquals(LoraSignalRank.UNKNOWN, loraEstimatedLinkRank(-1.0, 1_500.0))
    }

    @Test
    fun nodeStatusUsesElapsedTimeWindows() {
        assertEquals(0L, loraElapsedSeconds(100L, 200L))
        assertEquals(120L, loraElapsedSeconds(200L, 80L))
        assertEquals(LoraNodeStatus.ONLINE, loraNodeStatus(0L))
        assertEquals(LoraNodeStatus.ONLINE, loraNodeStatus(120L))
        assertEquals(LoraNodeStatus.DELAYED, loraNodeStatus(121L))
        assertEquals(LoraNodeStatus.DELAYED, loraNodeStatus(600L))
        assertEquals(LoraNodeStatus.LOST, loraNodeStatus(601L))
    }

    @Test
    fun hopsAwayIsDerivedFromHopStartAndLimit() {
        assertEquals(2, loraHopsAway(3, 1))
        assertEquals(0, loraHopsAway(1, 3))
        assertEquals(0, loraHopsAway(0, 0))
        assertNull(loraHopsAway(null, 1))
        assertNull(loraHopsAway(3, null))
        assertNull(loraHopsAway(-1, 0))
    }

    @Test
    fun nodeIdFromNumberMatchesMeshtasticHexFormat() {
        assertEquals("!a1b2c3d4", loraNodeIdFromNumber(0xA1B2C3D4L))
        assertEquals("!00000001", loraNodeIdFromNumber(1L))
        assertEquals("!ffffffff", loraNodeIdFromNumber(0xFFFF_FFFFL))
    }

    @Test
    fun initialDemoNodesShowAllThreeStatuses() {
        val nodes = initialLoraNodes(now)
        assertEquals(7, nodes.size)
        assertEquals(7, nodes.map { it.nodeId }.toSet().size)
        assertEquals(LoraNodeStatus.LOST, nodes.first { it.nodeId == "!e5f6a7b8" }.status(now))

        val counts = loraStatusCounts(nodes, now)
        assertEquals(1, counts[LoraNodeStatus.DELAYED])
        assertEquals(1, counts[LoraNodeStatus.LOST])
        assertEquals(5, counts[LoraNodeStatus.ONLINE])

        val self = nodes.first { it.nodeId == LORA_SELF_NODE_ID }
        assertEquals(LoraSignalRank.UNKNOWN, self.signalRank())
        assertEquals(LoraNodeStatus.ONLINE, self.status(now))
    }

    @Test
    fun displayOrderPutsOnlineFirstAndLostLast() {
        val sorted = sortLoraNodesForDisplay(initialLoraNodes(now), now)
        assertEquals(LoraNodeStatus.ONLINE, sorted.first().status(now))
        assertEquals(LoraNodeStatus.LOST, sorted.last().status(now))
        val statuses = sorted.map { it.status(now).ordinal }
        assertEquals(statuses.sorted(), statuses)
    }

    @Test
    fun meshLinksUseMeasuredSelfLinksAndEstimatedPeerLinks() {
        val nodes = initialLoraNodes(now)
        val links = buildLoraMeshLinks(nodes, now)
        val measured = links.filter { !it.estimated }
        val estimated = links.filter { it.estimated }

        assertEquals(5, measured.size)
        assertTrue(measured.all { it.fromNodeId == LORA_SELF_NODE_ID })
        assertTrue(measured.none { it.toNodeId == LORA_SELF_NODE_ID })
        assertTrue(measured.none { it.toNodeId == "!e5f6a7b8" })
        assertTrue(measured.all { it.rank != LoraSignalRank.UNKNOWN })
        assertTrue(estimated.isNotEmpty())
        assertTrue(estimated.all { it.fromNodeId != LORA_SELF_NODE_ID })
        assertTrue(estimated.all { it.toNodeId != LORA_SELF_NODE_ID })
        assertTrue(estimated.none { it.fromNodeId == "!e5f6a7b8" || it.toNodeId == "!e5f6a7b8" })

        val taroLink = measured.first { it.toNodeId == "!a1b2c3d4" }
        assertTrue("TARO should be within 1.5km: ${taroLink.distanceMeters}", taroLink.distanceMeters < 1_500.0)
        assertEquals(SIGNAL_OF_TARO, taroLink.rank)
    }

    @Test
    fun meshLinksCanDisablePeerLinksOrSelfLinks() {
        val nodes = initialLoraNodes(now)
        val withoutPeers = buildLoraMeshLinks(nodes, now, peerRangeMeters = 100.0)
        assertTrue(withoutPeers.all { !it.estimated })
        assertEquals(5, withoutPeers.size)

        val withoutSelf = buildLoraMeshLinks(nodes, now, selfNodeId = null)
        assertTrue(withoutSelf.all { it.estimated })
        assertEquals(0, buildLoraMeshLinks(emptyList(), now).size)
    }

    @Test
    fun simulationReceivesAtProfileIntervalsAndKeepsSilentNodes() {
        val start = initialLoraNodes(now)
        val afterTickZero = simulateLoraTick(LORA_DEMO_PROFILES, start, 0, now)
        assertEquals(now, afterTickZero.first { it.nodeId == "!a1b2c3d4" }.lastSeenEpochSeconds)
        assertEquals(now, afterTickZero.first { it.nodeId == "!b2c3d4e5" }.lastSeenEpochSeconds)
        assertEquals(
            start.first { it.nodeId == "!e5f6a7b8" }.lastSeenEpochSeconds,
            afterTickZero.first { it.nodeId == "!e5f6a7b8" }.lastSeenEpochSeconds,
        )

        val afterTickOne = simulateLoraTick(LORA_DEMO_PROFILES, afterTickZero, 1, now + 60)
        assertEquals(
            now + 60,
            afterTickOne.first { it.nodeId == "!a1b2c3d4" }.lastSeenEpochSeconds,
        )
        assertEquals(
            "HANA transmits every two ticks",
            now,
            afterTickOne.first { it.nodeId == "!b2c3d4e5" }.lastSeenEpochSeconds,
        )
    }

    @Test
    fun silentNodeGoesDelayedThenLost() {
        var nodes = initialLoraNodes(now)
        var simulatedNow = now
        var yuiStatus = LoraNodeStatus.ONLINE
        for (tick in 0..14) {
            simulatedNow = now + tick * LORA_SIM_SECONDS_PER_TICK
            nodes = simulateLoraTick(LORA_DEMO_PROFILES, nodes, tick, simulatedNow)
            yuiStatus = nodes.first { it.nodeId == "!f6a7b8c9" }.status(simulatedNow)
        }
        assertEquals(LoraNodeStatus.LOST, yuiStatus)
        assertTrue(nodes.first { it.nodeId == "!f6a7b8c9" }.lastSeenEpochSeconds < simulatedNow)

        var delayed = false
        var lost = false
        nodes = initialLoraNodes(now)
        repeat(16) { tick ->
            simulatedNow = now + tick * LORA_SIM_SECONDS_PER_TICK
            nodes = simulateLoraTick(LORA_DEMO_PROFILES, nodes, tick, simulatedNow)
            when (nodes.first { it.nodeId == "!f6a7b8c9" }.status(simulatedNow)) {
                LoraNodeStatus.DELAYED -> delayed = true
                LoraNodeStatus.LOST -> lost = true
                else -> Unit
            }
        }
        assertTrue(delayed)
        assertTrue(lost)
    }

    @Test
    fun simulationDrainsBatteryAndKeepsDriftSmall() {
        var nodes = initialLoraNodes(now)
        var simulatedNow = now
        repeat(6) { tick ->
            simulatedNow = now + tick * LORA_SIM_SECONDS_PER_TICK
            nodes = simulateLoraTick(LORA_DEMO_PROFILES, nodes, tick, simulatedNow)
        }
        val taro = nodes.first { it.nodeId == "!a1b2c3d4" }
        assertEquals(85, taro.batteryPercent)
        assertEquals(simulatedNow, taro.lastSeenEpochSeconds)

        val profile = LORA_DEMO_PROFILES.first { it.nodeId == "!a1b2c3d4" }
        val drift = loraDistanceMeters(profile.position, taro.position)
        assertTrue("drift should stay within 25m: $drift", drift <= 25.0)
        assertTrue(drift >= 0.0)
    }

    @Test
    fun selfNodeStaysOnlineWhileSimulationRuns() {
        var nodes = initialLoraNodes(now)
        repeat(20) { tick ->
            nodes = simulateLoraTick(
                profiles = LORA_DEMO_PROFILES,
                previousNodes = nodes,
                tick = tick,
                nowEpochSeconds = now + tick * LORA_SIM_SECONDS_PER_TICK,
            )
        }
        val lastNow = now + 19 * LORA_SIM_SECONDS_PER_TICK
        val self = nodes.first { it.nodeId == LORA_SELF_NODE_ID }
        assertEquals(lastNow, self.lastSeenEpochSeconds)
        assertEquals(LoraNodeStatus.ONLINE, self.status(lastNow))
    }

    @Test
    fun formattingHelpersCoverBatteryAndElapsed() {
        assertEquals("0秒前", formatLoraElapsed(0))
        assertEquals("59秒前", formatLoraElapsed(59))
        assertEquals("1分前", formatLoraElapsed(60))
        assertEquals("59分前", formatLoraElapsed(3_599))
        assertEquals("1時間前", formatLoraElapsed(3_600))
        assertEquals("1日前", formatLoraElapsed(86_400))
        assertEquals("0秒前", formatLoraElapsed(-10))

        assertEquals("86%", formatLoraBattery(86))
        assertEquals("外部電源", formatLoraBattery(101))
        assertEquals("0%", formatLoraBattery(0))
        assertEquals("不明", formatLoraBattery(null))
    }

    @Test
    fun signalSummaryIncludesRssiSnrAndStatus() {
        val node = initialLoraNodes(now).first { it.nodeId == "!c3d4e5f6" }
        assertEquals("RSSI -118 dBm / SNR -9.5 dB", formatLoraSignal(node))
        val summary = loraNodeSummary(node, now)
        assertTrue(summary.startsWith("KENTA / 微弱 / 遅延 / 2分前 / 電池 38%"))
    }

    @Test
    fun simClockUsesJst() {
        assertEquals("09:00:00", formatLoraSimClock(0L))
        assertEquals("10:01:01", formatLoraSimClock(3_661L))
    }

    @Test
    fun boundsContainEveryNode() {
        assertNull(loraBounds(emptyList()))
        val nodes = initialLoraNodes(now)
        val bounds = loraBounds(nodes.map { it.position })
        assertNotNull(bounds)
        nodes.forEach { node -> assertTrue(bounds!!.contains(node.position)) }
        assertFalse(bounds!!.isEmpty)
    }

    @Test
    fun haversineMatchesKnownDistance() {
        assertEquals(
            111_195.08,
            loraDistanceMeters(GeoPoint(0.0, 0.0), GeoPoint(1.0, 0.0)),
            5.0,
        )
        assertEquals(
            0.0,
            loraDistanceMeters(GeoPoint(36.2897, 137.6479), GeoPoint(36.2897, 137.6479)),
            1e-6,
        )
    }

    private companion object {
        val SIGNAL_OF_TARO: LoraSignalRank = LoraSignalRank.EXCELLENT
    }
}
