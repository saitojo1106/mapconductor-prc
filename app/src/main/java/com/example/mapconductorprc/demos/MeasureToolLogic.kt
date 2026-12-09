package com.example.mapconductorprc.demos

import com.mapconductor.core.features.GeoPoint
import com.mapconductor.core.features.GeoPointInterface
import com.mapconductor.core.features.GeoRectBounds
import java.util.Locale
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

// 距離・面積計測画面の純粋ロジック。Compose / Android API に依存させず JVM テストで検証する。

internal const val MEASURE_EARTH_RADIUS_METERS = 6_371_008.8
internal const val TOKYO_DOME_AREA_SQUARE_METERS = 46_755.0

internal enum class MeasureMode(
    val label: String,
) {
    DISTANCE("距離計測"),
    AREA("面積計測"),
}

internal data class MeasurePreset(
    val id: String,
    val name: String,
    val description: String,
    val points: List<GeoPoint>,
)

// 皇居周回のランニングコースを模したリング。面積モードでは自動で閉じる。
internal val IMPERIAL_PALACE_POINTS: List<GeoPoint> = listOf(
    GeoPoint(35.6924, 139.7556),
    GeoPoint(35.6910, 139.7490),
    GeoPoint(35.6880, 139.7445),
    GeoPoint(35.6820, 139.7420),
    GeoPoint(35.6765, 139.7450),
    GeoPoint(35.6740, 139.7500),
    GeoPoint(35.6755, 139.7570),
    GeoPoint(35.6795, 139.7620),
    GeoPoint(35.6850, 139.7645),
    GeoPoint(35.6895, 139.7600),
)

internal val MEASURE_PRESETS: List<MeasurePreset> = listOf(
    MeasurePreset(
        id = "imperial-palace",
        name = "皇居外周",
        description = "約5.6km（閉合時 約6.1km）/ 約284ha。10頂点",
        points = IMPERIAL_PALACE_POINTS,
    ),
    MeasurePreset(
        id = "tokyo-dome-city",
        name = "東京ドームシティ",
        description = "約1.0km（閉合時 約1.3km）/ 約10.8ha。東京ドーム約2.3個分",
        points = listOf(
            GeoPoint(35.7075, 139.7510),
            GeoPoint(35.7075, 139.7550),
            GeoPoint(35.7048, 139.7550),
            GeoPoint(35.7048, 139.7510),
        ),
    ),
    MeasurePreset(
        id = "hibiya-park",
        name = "日比谷公園",
        description = "約0.9km（閉合時 約1.1km）/ 約8.1ha の模式ポリゴン。4頂点",
        points = listOf(
            GeoPoint(35.6745, 139.7550),
            GeoPoint(35.6745, 139.7585),
            GeoPoint(35.6722, 139.7585),
            GeoPoint(35.6722, 139.7550),
        ),
    ),
)

// 2点間の球面距離（ハバーサイン公式）。地球は半径 6,371,008.8m の球とみなす。
internal fun measureDistanceMeters(
    from: GeoPointInterface,
    to: GeoPointInterface,
): Double {
    val dLat = Math.toRadians(to.latitude - from.latitude)
    val dLon = Math.toRadians(to.longitude - from.longitude)
    val lat1 = Math.toRadians(from.latitude)
    val lat2 = Math.toRadians(to.latitude)
    val h = sin(dLat / 2) * sin(dLat / 2) +
        cos(lat1) * cos(lat2) * sin(dLon / 2) * sin(dLon / 2)
    return 2 * MEASURE_EARTH_RADIUS_METERS * asin(sqrt(h.coerceIn(0.0, 1.0)))
}

// 連続する頂点間の距離。頂点数 n に対して n-1 個返す。
internal fun measureSegmentsMeters(points: List<GeoPointInterface>): List<Double> =
    points.zipWithNext { from, to -> measureDistanceMeters(from, to) }

// 距離計測モードの総距離。最後の頂点と最初の頂点は結ばない。
internal fun measurePathMeters(points: List<GeoPointInterface>): Double =
    measureSegmentsMeters(points).sum()

// 面積モードの外周長。常に最後の頂点から最初の頂点までを閉じて足す。
internal fun measurePerimeterMeters(ring: List<GeoPointInterface>): Double {
    if (ring.size < 2) {
        return 0.0
    }
    val closed = if (ring.first() == ring.last()) ring else ring + ring.first()
    return measureSegmentsMeters(closed).sum()
}

// 球面多角形の面積（Chamberlain & Duquette の球面過剰近似）。
// 経度差を [-π, π] に丸めるため日付変更線をまたぐリングでも破綻しにくい。
internal fun measureSphericalAreaSquareMeters(ring: List<GeoPointInterface>): Double {
    if (ring.size < 3) {
        return 0.0
    }
    var sum = 0.0
    for (i in ring.indices) {
        val from = ring[i]
        val to = ring[(i + 1) % ring.size]
        val lat1 = Math.toRadians(from.latitude)
        val lat2 = Math.toRadians(to.latitude)
        var dLon = Math.toRadians(to.longitude) - Math.toRadians(from.longitude)
        while (dLon > Math.PI) {
            dLon -= 2 * Math.PI
        }
        while (dLon < -Math.PI) {
            dLon += 2 * Math.PI
        }
        sum += dLon * (2 + sin(lat1) + sin(lat2))
    }
    return abs(sum) * MEASURE_EARTH_RADIUS_METERS * MEASURE_EARTH_RADIUS_METERS / 2.0
}

// 緯度経度を平均緯度の正距円筒投影で平面に落として靴紐公式で求める近似値。
// 球面計算との差を画面に出し、「近似の効き方」を確認できるようにする。
internal fun measureProjectedAreaSquareMeters(ring: List<GeoPointInterface>): Double {
    if (ring.size < 3) {
        return 0.0
    }
    val meanLat = Math.toRadians(ring.sumOf { it.latitude } / ring.size)
    val metersPerDegree = MEASURE_EARTH_RADIUS_METERS * Math.PI / 180.0
    val scaledLon = metersPerDegree * cos(meanLat)
    var sum = 0.0
    for (i in ring.indices) {
        val from = ring[i]
        val to = ring[(i + 1) % ring.size]
        val x1 = from.longitude * scaledLon
        val y1 = from.latitude * metersPerDegree
        val x2 = to.longitude * scaledLon
        val y2 = to.latitude * metersPerDegree
        sum += x1 * y2 - x2 * y1
    }
    return abs(sum) / 2.0
}

// 頂点列をすべて含む矩形。空リストなら null（呼び出し側で全体表示を無効化する）。
internal fun measureBounds(points: List<GeoPointInterface>): GeoRectBounds? {
    if (points.isEmpty()) {
        return null
    }
    val bounds = GeoRectBounds()
    points.forEach { bounds.extend(it) }
    return bounds
}

internal fun formatMeasureDistance(meters: Double): String =
    if (meters >= 1000.0) {
        String.format(Locale.US, "%.2f km", meters / 1000.0)
    } else {
        String.format(Locale.US, "%.0f m", meters)
    }

internal fun formatSquareMeters(squareMeters: Double): String =
    String.format(Locale.US, "%,.0f m²", squareMeters)

internal fun formatHectares(squareMeters: Double): String {
    val hectares = squareMeters / 10_000.0
    return if (hectares < 10.0) {
        String.format(Locale.US, "%.2f ha", hectares)
    } else {
        String.format(Locale.US, "%.1f ha", hectares)
    }
}

internal fun formatTokyoDomeRatio(squareMeters: Double): String {
    val ratio = squareMeters / TOKYO_DOME_AREA_SQUARE_METERS
    return if (ratio < 10.0) {
        String.format(Locale.US, "%.2f 個分", ratio)
    } else {
        String.format(Locale.US, "%.1f 個分", ratio)
    }
}

// 球面面積と投影近似の相対差（%）。投影近似が 0 のときは 0 を返す。
internal fun areaDifferencePercent(
    spherical: Double,
    projected: Double,
): Double {
    if (projected <= 0.0) {
        return 0.0
    }
    return (spherical - projected) / projected * 100.0
}
