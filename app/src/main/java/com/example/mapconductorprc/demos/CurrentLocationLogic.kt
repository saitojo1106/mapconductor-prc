package com.example.mapconductorprc.demos

import com.mapconductor.core.features.GeoPoint
import com.mapconductor.core.features.GeoPointInterface
import com.mapconductor.core.map.MapCameraPosition
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

// 現在地画面の純粋ロジック。Compose / Android API に依存させず、JVM テストで検証する。

internal const val DEFAULT_ACCURACY_METERS = 30.0
internal const val MIN_ACCURACY_METERS = 5.0
internal const val MAX_ACCURACY_METERS = 80.0
internal const val FOLLOW_MIN_ZOOM = 16.0
internal const val LOCATION_MIN_MOVE_METERS = 1.5

internal const val SIMULATION_STEPS_PER_TURN = 30
private const val SIMULATION_RADIUS_METERS = 35.0
private const val SIMULATION_RADIUS_WOBBLE_METERS = 8.0
private const val CURRENT_LOCATION_EARTH_RADIUS_METERS = 6_371_000.0

internal val SIMULATION_CENTER = GeoPoint(35.6812, 139.7671)

internal data class SimulatedFix(
    val position: GeoPoint,
    val accuracyMeters: Double,
    val bearingDegrees: Double,
)

// 実機の精度は数十メートル揺れるため、Circle が消える／画面を覆う極端値を丸める。
internal fun accuracyRadiusMeters(accuracyMeters: Double?): Double =
    (accuracyMeters ?: DEFAULT_ACCURACY_METERS).coerceIn(MIN_ACCURACY_METERS, MAX_ACCURACY_METERS)

internal fun distanceMetersBetween(from: GeoPointInterface, to: GeoPointInterface): Double {
    val dLat = Math.toRadians(to.latitude - from.latitude)
    val dLon = Math.toRadians(to.longitude - from.longitude)
    val lat1 = Math.toRadians(from.latitude)
    val lat2 = Math.toRadians(to.latitude)
    val h = sin(dLat / 2) * sin(dLat / 2) +
        cos(lat1) * cos(lat2) * sin(dLon / 2) * sin(dLon / 2)
    return 2 * CURRENT_LOCATION_EARTH_RADIUS_METERS * asin(sqrt(h.coerceIn(0.0, 1.0)))
}

// 起点から方位・距離で次の点を求める（球面近似）。シミュレーションの周回路に使う。
internal fun destinationPoint(
    origin: GeoPointInterface,
    bearingDegrees: Double,
    distanceMeters: Double,
): GeoPoint {
    val angular = distanceMeters / CURRENT_LOCATION_EARTH_RADIUS_METERS
    val bearing = Math.toRadians(bearingDegrees)
    val lat1 = Math.toRadians(origin.latitude)
    val lon1 = Math.toRadians(origin.longitude)
    val lat2 = asin(sin(lat1) * cos(angular) + cos(lat1) * sin(angular) * cos(bearing))
    val lon2 = lon1 + atan2(
        sin(bearing) * sin(angular) * cos(lat1),
        cos(angular) - sin(lat1) * sin(lat2),
    )
    return GeoPoint(
        Math.toDegrees(lat2),
        ((Math.toDegrees(lon2) % 360.0) + 540.0) % 360.0 - 180.0,
    )
}

// tick を 1 周 30 歩の円運動に変換する。半径と精度を少し揺らして実機らしさを出す。
internal fun simulatedFixAt(center: GeoPointInterface, tick: Int): SimulatedFix {
    val step = ((tick % SIMULATION_STEPS_PER_TURN) + SIMULATION_STEPS_PER_TURN) % SIMULATION_STEPS_PER_TURN
    val bearing = step * (360.0 / SIMULATION_STEPS_PER_TURN)
    val radius = SIMULATION_RADIUS_METERS +
        SIMULATION_RADIUS_WOBBLE_METERS * sin(step * 2.0 * Math.PI / 10.0)
    val accuracy = 12.0 + 4.0 * sin(step * 2.0 * Math.PI / 15.0)
    return SimulatedFix(
        position = destinationPoint(center, bearing, radius),
        accuracyMeters = accuracy,
        bearingDegrees = bearing,
    )
}

// 追従中はユーザーの現在地を画面中心へ置きつつ、拡大率が小さすぎる場合だけ引き上げる。
internal fun followCameraTarget(
    current: MapCameraPosition,
    position: GeoPointInterface,
): MapCameraPosition = current.copy(
    position = GeoPoint(position.latitude, position.longitude),
    zoom = current.zoom.coerceAtLeast(FOLLOW_MIN_ZOOM),
)

// ユーザー操作（パン／ズーム）で追従を解除する。プログラムからのカメラ移動では維持する。
internal fun shouldKeepFollowMode(followEnabled: Boolean, isProgrammaticMove: Boolean): Boolean =
    followEnabled && isProgrammaticMove

// GPS の微小な揺れでマーカーが震えないよう、前回位置から一定距離動いた時だけ反映する。
internal fun shouldAcceptFix(
    previous: GeoPointInterface?,
    next: GeoPointInterface,
    minMeters: Double = LOCATION_MIN_MOVE_METERS,
): Boolean {
    if (previous == null) return true
    return distanceMetersBetween(previous, next) >= minMeters
}
