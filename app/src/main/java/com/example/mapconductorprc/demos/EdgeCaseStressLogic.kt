package com.example.mapconductorprc.demos

import java.util.Locale

// Issue #29 のエッジケース検証ロジック。Compose / Android API には依存させず、
// 連続切替の順序・オーバーレイ枚数・座標正規化・ヒープ判定を JVM テストで固定する。

internal enum class StressProvider(val label: String) {
    MAPLIBRE("MapLibre"),
    OPEN_MOBILE_MAPS("Open Mobile Maps"),
    ;

    val other: StressProvider
        get() = if (this == MAPLIBRE) OPEN_MOBILE_MAPS else MAPLIBRE

    companion object {
        fun fromIndex(index: Int): StressProvider =
            entries[((index % entries.size) + entries.size) % entries.size]
    }
}

internal val EDGE_SWITCH_BURSTS = listOf(5, 10)

internal const val EDGE_SWITCH_INTERVAL_MS = 300L

internal fun edgeSwitchSequence(
    start: StressProvider,
    switches: Int,
): List<StressProvider> {
    if (switches <= 0) return emptyList()
    var current = start
    return List(switches) {
        current = current.other
        current
    }
}

internal fun edgeProviderVisitCounts(
    start: StressProvider,
    switches: Int,
): Map<StressProvider, Int> {
    val sequence = listOf(start) + edgeSwitchSequence(start, switches)
    return StressProvider.entries.associateWith { provider ->
        sequence.count { it == provider }
    }
}

internal fun edgeSwitchTimelineMs(switches: Int): Long =
    switches.coerceAtLeast(0) * EDGE_SWITCH_INTERVAL_MS

internal fun edgeIsRapidBurst(switches: Int): Boolean = switches >= EDGE_SWITCH_BURSTS.first()

internal enum class StressOverlayLevel(
    val label: String,
    val markerCount: Int,
    val circleCount: Int,
    val polylineCount: Int,
    val polygonCount: Int,
) {
    LIGHT("軽量", markerCount = 80, circleCount = 16, polylineCount = 12, polygonCount = 8),
    MEDIUM("中量", markerCount = 250, circleCount = 48, polylineCount = 32, polygonCount = 24),
    HEAVY("大量", markerCount = 600, circleCount = 120, polylineCount = 80, polygonCount = 60),
    ;

    val totalOverlays: Int
        get() = markerCount + circleCount + polylineCount + polygonCount
}

internal fun edgeOverlayTotal(
    enabled: Boolean,
    level: StressOverlayLevel,
): Int = if (enabled) level.totalOverlays else 0

internal fun edgeOverlayBreakdown(level: StressOverlayLevel): String = String.format(
    Locale.US,
    "Marker %d / Circle %d / Polyline %d / Polygon %d",
    level.markerCount,
    level.circleCount,
    level.polylineCount,
    level.polygonCount,
)

// Web Mercator が表現できる緯度の上限。極そのものは投影できないため、ここで頭打ちにする。
internal const val EDGE_MERCATOR_MAX_LATITUDE = 85.05112878

internal const val EDGE_MIN_ZOOM = 0.0
internal const val EDGE_MAX_ZOOM = 22.0

internal enum class EdgeCoordinatePreset(
    val label: String,
    val latitude: Double,
    val longitude: Double,
) {
    DATE_LINE_EAST("日付変更線 +180°", latitude = 0.0, longitude = 180.0),
    DATE_LINE_WEST("日付変更線 -180°", latitude = 0.0, longitude = -180.0),
    NORTH_POLE("北極付近 85.05°", latitude = EDGE_MERCATOR_MAX_LATITUDE, longitude = 0.0),
    SOUTH_POLE("南極付近 -85.05°", latitude = -EDGE_MERCATOR_MAX_LATITUDE, longitude = 0.0),
}

internal fun edgeNormalizeLongitude(longitude: Double): Double {
    if (!longitude.isFinite()) return 0.0
    val wrapped = (longitude + 180.0).mod(360.0) - 180.0
    return if (wrapped == -180.0 && longitude > 0.0) 180.0 else wrapped
}

internal fun edgeClampLatitude(latitude: Double): Double = when {
    !latitude.isFinite() -> 0.0
    else -> latitude.coerceIn(-EDGE_MERCATOR_MAX_LATITUDE, EDGE_MERCATOR_MAX_LATITUDE)
}

internal fun edgeClampZoom(zoom: Double): Double = when {
    !zoom.isFinite() -> EDGE_MIN_ZOOM
    else -> zoom.coerceIn(EDGE_MIN_ZOOM, EDGE_MAX_ZOOM)
}

internal data class EdgeCameraTarget(
    val latitude: Double,
    val longitude: Double,
    val zoom: Double,
)

internal fun edgeCameraTarget(
    latitude: Double,
    longitude: Double,
    zoom: Double,
): EdgeCameraTarget = EdgeCameraTarget(
    latitude = edgeClampLatitude(latitude),
    longitude = edgeNormalizeLongitude(longitude),
    zoom = edgeClampZoom(zoom),
)

internal fun edgeCameraTarget(preset: EdgeCoordinatePreset, zoom: Double): EdgeCameraTarget =
    edgeCameraTarget(preset.latitude, preset.longitude, zoom)

internal val EDGE_DEFAULT_CAMERA = edgeCameraTarget(35.6812, 139.7671, 13.0)

internal data class EdgeHeapSnapshot(
    val usedBytes: Long,
    val totalBytes: Long,
    val maxBytes: Long,
) {
    val freeBytes: Long
        get() = (maxBytes - usedBytes).coerceAtLeast(0L)

    val usedRatio: Double
        get() = if (maxBytes <= 0L) 0.0 else usedBytes.toDouble() / maxBytes.toDouble()

    val pressure: EdgeHeapPressure
        get() = edgeHeapPressureFor(usedRatio)

    val percent: Int
        get() = (usedRatio * 100.0).toInt().coerceIn(0, 100)
}

internal enum class EdgeHeapPressure(val label: String) {
    NORMAL("通常"),
    WARN("注意"),
    CRITICAL("危険"),
}

internal const val EDGE_HEAP_WARN_RATIO = 0.70
internal const val EDGE_HEAP_CRITICAL_RATIO = 0.85

internal fun edgeHeapPressureFor(usedRatio: Double): EdgeHeapPressure = when {
    !usedRatio.isFinite() || usedRatio < EDGE_HEAP_WARN_RATIO -> EdgeHeapPressure.NORMAL
    usedRatio < EDGE_HEAP_CRITICAL_RATIO -> EdgeHeapPressure.WARN
    else -> EdgeHeapPressure.CRITICAL
}

internal fun edgeHeapSnapshot(
    usedBytes: Long,
    totalBytes: Long,
    maxBytes: Long,
): EdgeHeapSnapshot {
    val safeMax = maxBytes.coerceAtLeast(0L)
    val safeTotal = if (safeMax == 0L) 0L else totalBytes.coerceIn(0L, safeMax)
    val safeUsed = if (safeTotal == 0L) 0L else usedBytes.coerceIn(0L, safeTotal)
    return EdgeHeapSnapshot(usedBytes = safeUsed, totalBytes = safeTotal, maxBytes = safeMax)
}

internal fun edgeHeapLabel(snapshot: EdgeHeapSnapshot): String = String.format(
    Locale.US,
    "%s / %s (%d%%) %s",
    formatComparisonBytes(snapshot.usedBytes),
    formatComparisonBytes(snapshot.maxBytes),
    snapshot.percent,
    snapshot.pressure.label,
)

internal data class EdgeStressSnapshot(
    val provider: StressProvider = StressProvider.MAPLIBRE,
    val overlayEnabled: Boolean = true,
    val loadLevel: StressOverlayLevel = StressOverlayLevel.MEDIUM,
    val camera: EdgeCameraTarget = EDGE_DEFAULT_CAMERA,
    val switchBurst: Int = EDGE_SWITCH_BURSTS.first(),
)

internal fun edgeSnapshotAfterRotation(snapshot: EdgeStressSnapshot): EdgeStressSnapshot =
    snapshot.copy(
        camera = edgeCameraTarget(
            latitude = snapshot.camera.latitude,
            longitude = snapshot.camera.longitude,
            zoom = snapshot.camera.zoom,
        ),
        switchBurst = snapshot.switchBurst.coerceIn(
            EDGE_SWITCH_BURSTS.first(),
            EDGE_SWITCH_BURSTS.last(),
        ),
    )

internal fun edgeSnapshotAfterProcessDeath(): EdgeStressSnapshot = EdgeStressSnapshot()

internal fun edgeRotationKeepsConfiguration(
    before: EdgeStressSnapshot,
    after: EdgeStressSnapshot,
): Boolean = before.provider == after.provider &&
    before.overlayEnabled == after.overlayEnabled &&
    before.loadLevel == after.loadLevel &&
    kotlin.math.abs(before.camera.latitude - after.camera.latitude) < 1e-9 &&
    kotlin.math.abs(before.camera.longitude - after.camera.longitude) < 1e-9 &&
    kotlin.math.abs(before.camera.zoom - after.camera.zoom) < 1e-9
