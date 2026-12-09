package com.example.mapconductorprc.demos

import com.mapconductor.core.features.GeoPoint
import com.mapconductor.core.map.MapCameraPosition
import java.io.File
import java.util.Locale

// オフライン地図検証画面の純粋ロジック。Compose / Android API に依存させず、JVM テストで検証する。

internal const val OFFLINE_WIDE_ZOOM = 10.0
internal const val OFFLINE_DETAIL_ZOOM = 16.0

internal enum class OfflinePreset(
    val label: String,
    val areaNote: String,
    val latitude: Double,
    val longitude: Double,
) {
    TOKYO("東京駅", "既閲覧エリア", 35.6812, 139.7671),
    OSAKA("大阪駅", "未閲覧エリア", 34.7025, 135.4959),
    SAPPORO("札幌駅", "未閲覧エリア", 43.0687, 141.3508),
    NAHA("那覇空港", "未閲覧エリア", 26.2064, 127.6809),
    ;

    val position: GeoPoint
        get() = GeoPoint(latitude, longitude)
}

internal fun presetCameraPosition(preset: OfflinePreset, detailedZoom: Boolean): MapCameraPosition =
    MapCameraPosition(
        position = preset.position,
        zoom = if (detailedZoom) OFFLINE_DETAIL_ZOOM else OFFLINE_WIDE_ZOOM,
    )

internal enum class NetworkTransport(val label: String) {
    WIFI("Wi-Fi"),
    CELLULAR("モバイル"),
    ETHERNET("有線"),
    VPN("VPN"),
    OTHER("その他"),
    NONE("未接続"),
}

internal data class NetworkSnapshot(
    val transport: NetworkTransport,
    val connected: Boolean,
    val validated: Boolean,
)

internal enum class NetworkState(val label: String) {
    ONLINE("オンライン"),
    LIMITED("接続あり（疎通未確認）"),
    OFFLINE("オフライン"),
}

internal fun networkStateOf(snapshot: NetworkSnapshot): NetworkState = when {
    !snapshot.connected || snapshot.transport == NetworkTransport.NONE -> NetworkState.OFFLINE
    snapshot.validated -> NetworkState.ONLINE
    else -> NetworkState.LIMITED
}

internal enum class CacheProbeOutcome(val label: String) {
    OFFLINE_HIT("オフライン: キャッシュヒット期待"),
    OFFLINE_MISS("オフライン: キャッシュミス期待"),
    ONLINE_VISITED("オンライン: 取得済みタイルを更新"),
    ONLINE_NEW("オンライン: 新規取得"),
}

// 機内モード中に「既閲覧エリア」と「未閲覧エリア」を切り替えたときの期待値を返す。
// visited はオンラインで表示したことのあるプリセットの集合。
internal fun cacheOutcome(
    preset: OfflinePreset,
    visited: Set<OfflinePreset>,
    online: Boolean,
): CacheProbeOutcome = when {
    !online && preset in visited -> CacheProbeOutcome.OFFLINE_HIT
    !online -> CacheProbeOutcome.OFFLINE_MISS
    preset in visited -> CacheProbeOutcome.ONLINE_VISITED
    else -> CacheProbeOutcome.ONLINE_NEW
}

internal fun zoomLabel(zoom: Double): String =
    String.format(Locale.US, "z%.0f", zoom)

internal fun formatCacheBytes(bytes: Long): String {
    if (bytes < 1024L) return "$bytes B"
    val units = listOf("KB", "MB", "GB")
    var value = bytes.toDouble() / 1024.0
    var unitIndex = 0
    while (value >= 1024.0 && unitIndex < units.lastIndex) {
        value /= 1024.0
        unitIndex += 1
    }
    return String.format(Locale.US, "%.1f %s", value, units[unitIndex])
}

internal fun directorySizeBytes(root: File): Long {
    if (!root.exists()) return 0L
    return root.walkTopDown()
        .filter { it.isFile }
        .sumOf { it.length() }
}
