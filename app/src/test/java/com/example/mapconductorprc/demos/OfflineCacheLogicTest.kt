package com.example.mapconductorprc.demos

import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OfflineCacheLogicTest {

    @Test
    fun presetCameraUsesPresetCenterAndRequestedZoom() {
        val detail = presetCameraPosition(OfflinePreset.SAPPORO, detailedZoom = true)
        assertEquals(OfflinePreset.SAPPORO.latitude, detail.position.latitude, 1e-9)
        assertEquals(OfflinePreset.SAPPORO.longitude, detail.position.longitude, 1e-9)
        assertEquals(OFFLINE_DETAIL_ZOOM, detail.zoom, 1e-9)

        val wide = presetCameraPosition(OfflinePreset.SAPPORO, detailedZoom = false)
        assertEquals(OFFLINE_WIDE_ZOOM, wide.zoom, 1e-9)
    }

    @Test
    fun networkStateDistinguishesValidatedAndUnvalidatedConnections() {
        assertEquals(
            NetworkState.ONLINE,
            networkStateOf(NetworkSnapshot(NetworkTransport.WIFI, connected = true, validated = true)),
        )
        assertEquals(
            NetworkState.LIMITED,
            networkStateOf(NetworkSnapshot(NetworkTransport.CELLULAR, connected = true, validated = false)),
        )
        assertEquals(
            NetworkState.OFFLINE,
            networkStateOf(NetworkSnapshot(NetworkTransport.WIFI, connected = false, validated = false)),
        )
        // トランスポートが取れていないのに connected だけ true のケースもオフライン扱い
        assertEquals(
            NetworkState.OFFLINE,
            networkStateOf(NetworkSnapshot(NetworkTransport.NONE, connected = true, validated = true)),
        )
    }

    @Test
    fun offlineProbeHitsOnlyVisitedPresets() {
        val visited = setOf(OfflinePreset.TOKYO)

        assertEquals(
            CacheProbeOutcome.OFFLINE_HIT,
            cacheOutcome(OfflinePreset.TOKYO, visited, online = false),
        )
        assertEquals(
            CacheProbeOutcome.OFFLINE_MISS,
            cacheOutcome(OfflinePreset.NAHA, visited, online = false),
        )
        assertEquals(
            CacheProbeOutcome.ONLINE_VISITED,
            cacheOutcome(OfflinePreset.TOKYO, visited, online = true),
        )
        assertEquals(
            CacheProbeOutcome.ONLINE_NEW,
            cacheOutcome(OfflinePreset.NAHA, visited, online = true),
        )
    }

    @Test
    fun unvisitedPresetsAreFarFromTokyo() {
        val tokyo = OfflinePreset.TOKYO.position
        listOf(OfflinePreset.OSAKA, OfflinePreset.SAPPORO, OfflinePreset.NAHA).forEach { preset ->
            val distance = distanceMetersBetween(tokyo, preset.position)
            assertTrue("${preset.label} は東京から 300km 以上離れているはず: $distance", distance > 300_000.0)
        }
    }

    @Test
    fun cacheBytesUseReadableUnits() {
        assertEquals("0 B", formatCacheBytes(0L))
        assertEquals("512 B", formatCacheBytes(512L))
        assertEquals("1.0 KB", formatCacheBytes(1024L))
        assertEquals("50.0 MB", formatCacheBytes(50L * 1024 * 1024))
        assertEquals("1.5 GB", formatCacheBytes((1.5 * 1024 * 1024 * 1024).toLong()))
    }

    @Test
    fun directorySizeSumsFilesRecursively() {
        val root = Files.createTempDirectory("offline-cache-test").toFile()
        try {
            val nested = root.resolve("nested").apply { mkdirs() }
            root.resolve("a.bin").writeBytes(ByteArray(100))
            nested.resolve("b.bin").writeBytes(ByteArray(250))

            assertEquals(350L, directorySizeBytes(root))
            assertEquals(0L, directorySizeBytes(root.resolve("missing")))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun zoomLabelRoundsToWholeZoom() {
        assertEquals("z10", zoomLabel(OFFLINE_WIDE_ZOOM))
        assertEquals("z16", zoomLabel(OFFLINE_DETAIL_ZOOM))
        assertEquals("z15", zoomLabel(15.4))
    }
}
