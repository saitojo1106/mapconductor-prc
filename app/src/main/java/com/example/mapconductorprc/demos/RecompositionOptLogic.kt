package com.example.mapconductorprc.demos

import com.mapconductor.core.features.GeoPoint
import com.mapconductor.core.map.MapCameraPosition
import java.util.Locale

// Recomposition 最適化画面の純粋ロジック。Compose / Android API に依存させず JVM テストで検証する。
// 画面側は SideEffect でこのカウンタへ記録し、表示パネルだけが version（Compose State）を読む。

internal enum class RecompOptMode(
    val label: String,
    val summary: String,
) {
    BAD("Bad", "親でカメラ状態を読む / MarkerState を毎回生成"),
    GOOD("Good", "スコープ分離 / remember で MarkerState 保持"),
}

internal enum class RecompScope(val label: String) {
    PARENT("親"),
    MAP_VIEW("MapView"),
    OVERLAY("オーバーレイ"),
    HUD("HUD"),
}

internal enum class RecompTrigger {
    CAMERA_MOVE,
    MARKER_SELECT,
}

internal class RecompositionCounts {
    private val counts: MutableMap<RecompScope, Int> =
        RecompScope.entries.associateWith { 0 }.toMutableMap()

    fun record(scope: RecompScope) {
        counts[scope] = (counts[scope] ?: 0) + 1
    }

    fun count(scope: RecompScope): Int = counts[scope] ?: 0

    fun snapshot(): Map<RecompScope, Int> = counts.toMap()

    fun total(): Int = counts.values.sum()

    fun reset() {
        RecompScope.entries.forEach { counts[it] = 0 }
    }
}

// before → after のスコープ別増加量。デモで「操作後に何が増えたか」を読むための差分。
internal fun recompDelta(
    before: Map<RecompScope, Int>,
    after: Map<RecompScope, Int>,
): Map<RecompScope, Int> =
    RecompScope.entries.associateWith { scope ->
        (after[scope] ?: 0) - (before[scope] ?: 0)
    }

// モードとトリガーごとに、数える対象（親 / MapView / オーバーレイ / HUD の各スコープ）が
// 再コンポーズされると期待される集合。
// Good のカメラ移動では、座標テキストやズーム帯ラベルの「リーフ」だけが更新され、
// パネル単位のスコープは再コンポーズしないため空集合になる。
internal fun expectedRecompScopes(
    mode: RecompOptMode,
    trigger: RecompTrigger,
): Set<RecompScope> = when (mode) {
    RecompOptMode.BAD -> RecompScope.entries.toSet()
    RecompOptMode.GOOD -> when (trigger) {
        RecompTrigger.CAMERA_MOVE -> emptySet()
        RecompTrigger.MARKER_SELECT -> setOf(RecompScope.MAP_VIEW)
    }
}

// 期待モデルどおりにカウンタへ記録する（画面の実測とは別に、理論値をテストで固定する）。
internal fun applyExpectedRecomp(
    mode: RecompOptMode,
    trigger: RecompTrigger,
    counts: RecompositionCounts,
) {
    expectedRecompScopes(mode, trigger).forEach { counts.record(it) }
}

// derivedStateOf で使うズーム帯。ズームを整数に切り捨てることで、
// 「14.2 → 14.8」のような帯内の変化では下流を再コンポーズさせない。
internal fun recompZoomBucket(zoom: Double): Int {
    if (!zoom.isFinite() || zoom <= 0.0) return 0
    return zoom.toInt()
}

// 経度を [-180, 180) に正規化する。
internal fun normalizeLongitudeDegrees(longitude: Double): Double {
    if (!longitude.isFinite()) return 0.0
    var normalized = longitude.mod(360.0)
    if (normalized >= 180.0) normalized -= 360.0
    if (normalized < -180.0) normalized += 360.0
    return normalized
}

// カメラ中心を少しずらしたコピーを返す。デモで連続したカメライベントを起こすための操作。
internal fun nudgedCamera(
    camera: MapCameraPosition,
    deltaLatitude: Double,
    deltaLongitude: Double,
): MapCameraPosition {
    val safeLat = if (deltaLatitude.isFinite()) deltaLatitude else 0.0
    val safeLon = if (deltaLongitude.isFinite()) deltaLongitude else 0.0
    val latitude = (camera.position.latitude + safeLat).coerceIn(-89.0, 89.0)
    val longitude = normalizeLongitudeDegrees(camera.position.longitude + safeLon)
    return camera.copy(position = GeoPoint(latitude, longitude))
}

internal fun formatRecompCameraLabel(
    latitude: Double,
    longitude: Double,
    zoom: Double,
): String = String.format(Locale.US, "緯度 %.4f / 経度 %.4f / ズーム %.2f", latitude, longitude, zoom)
