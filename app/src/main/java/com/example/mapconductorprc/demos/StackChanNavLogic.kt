package com.example.mapconductorprc.demos

import com.mapconductor.core.features.GeoPoint
import java.util.Locale
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

// 地図タップ → ｽﾀｯｸﾁｬﾝ（M5Stack）へのナビコマンド生成で使う純粋ロジック。
// Compose / Android API に依存させず、JVM のユニットテストで方位とサーボ角を検証する。

internal const val NAV_EARTH_RADIUS_METERS = 6_371_000.0

/** サーボの可動範囲。物理的にここを超える角度は指令できない。 */
internal const val PAN_LIMIT_DEGREES = 90.0
internal const val TILT_LIMIT_DEGREES = 45.0

/**
 * 距離→チルトの対応。近いほど見下ろし（首を下げ）、遠いほど水平に近づける。
 * M5Stack 側のサーボ取り付け向きに合わせて定数だけ差し替えられるようにしている。
 */
internal const val TILT_NEAR_DEGREES = 40.0
internal const val TILT_FAR_DEGREES = 10.0
internal const val TILT_NEAR_DISTANCE_METERS = 10.0
internal const val TILT_FAR_DISTANCE_METERS = 500.0

internal const val NAV_TURN_THRESHOLD_DEGREES = 15.0
internal const val NAV_ARRIVAL_DISTANCE_METERS = 10.0

internal enum class CompassDirection(
    val label: String,
    val englishLabel: String,
) {
    NORTH("北", "N"),
    NORTH_EAST("北東", "NE"),
    EAST("東", "E"),
    SOUTH_EAST("南東", "SE"),
    SOUTH("南", "S"),
    SOUTH_WEST("南西", "SW"),
    WEST("西", "W"),
    NORTH_WEST("北西", "NW"),
}

internal fun normalizeNavAngle(degrees: Double): Double {
    if (!degrees.isFinite()) return 0.0
    return degrees.mod(360.0)
}

private fun GeoPoint.isUsableForNavigation(): Boolean =
    latitude.isFinite() && longitude.isFinite()

/** 2 地点間の初期方位角（真北 = 0°、時計回り、0〜360°）。 */
internal fun bearingDegrees(from: GeoPoint, to: GeoPoint): Double {
    if (!from.isUsableForNavigation() || !to.isUsableForNavigation()) return 0.0

    val fromLat = Math.toRadians(from.latitude)
    val toLat = Math.toRadians(to.latitude)
    val deltaLon = Math.toRadians(to.longitude - from.longitude)

    val y = sin(deltaLon) * cos(toLat)
    val x = cos(fromLat) * sin(toLat) - sin(fromLat) * cos(toLat) * cos(deltaLon)
    if (y == 0.0 && x == 0.0) return 0.0

    return normalizeNavAngle(Math.toDegrees(atan2(y, x)))
}

/** 2 地点間の大円距離（m）。 */
internal fun haversineDistanceMeters(from: GeoPoint, to: GeoPoint): Double {
    if (!from.isUsableForNavigation() || !to.isUsableForNavigation()) return 0.0

    val fromLat = Math.toRadians(from.latitude)
    val toLat = Math.toRadians(to.latitude)
    val deltaLat = toLat - fromLat
    val deltaLon = Math.toRadians(to.longitude - from.longitude)

    val a = sin(deltaLat / 2.0) * sin(deltaLat / 2.0) +
        cos(fromLat) * cos(toLat) * sin(deltaLon / 2.0) * sin(deltaLon / 2.0)
    return 2.0 * NAV_EARTH_RADIUS_METERS * asin(sqrt(a.coerceIn(0.0, 1.0)))
}

/**
 * 端末の向き（heading）に対する目的地の相対角。
 * 戻り値は [-180, 180)。正が右（時計回り）、負が左。
 */
internal fun relativeAngle(targetBearing: Double, headingDegrees: Double): Double {
    if (!targetBearing.isFinite() || !headingDegrees.isFinite()) return 0.0
    return normalizeNavAngle(targetBearing - headingDegrees + 180.0) - 180.0
}

/** 相対角をパンの可動範囲（±90°）へクランプする。 */
internal fun servoPanDegrees(relativeDegrees: Double): Double {
    if (!relativeDegrees.isFinite()) return 0.0
    return relativeDegrees.coerceIn(-PAN_LIMIT_DEGREES, PAN_LIMIT_DEGREES)
}

internal fun isPanReachable(relativeDegrees: Double): Boolean =
    relativeDegrees.isFinite() && abs(relativeDegrees) <= PAN_LIMIT_DEGREES + 1e-9

/** 距離に応じたチルト角。近距離で見下ろし、遠距離で水平に近づく。 */
internal fun servoTiltDegrees(distanceMeters: Double): Double {
    if (!distanceMeters.isFinite()) return 0.0
    val distance = distanceMeters.coerceAtLeast(0.0)
    return when {
        distance <= TILT_NEAR_DISTANCE_METERS -> TILT_NEAR_DEGREES
        distance >= TILT_FAR_DISTANCE_METERS -> TILT_FAR_DEGREES
        else -> {
            val t = (distance - TILT_NEAR_DISTANCE_METERS) /
                (TILT_FAR_DISTANCE_METERS - TILT_NEAR_DISTANCE_METERS)
            (TILT_NEAR_DEGREES + (TILT_FAR_DEGREES - TILT_NEAR_DEGREES) * t)
                .coerceIn(TILT_FAR_DEGREES, TILT_NEAR_DEGREES)
        }
    }
}

/** 方位角を 8 方位（45° セクター）へ丸める。 */
internal fun compassDirection(bearingDegrees: Double): CompassDirection {
    val normalized = normalizeNavAngle(bearingDegrees)
    val index = ((normalized + 22.5) / 45.0).toInt() % 8
    return CompassDirection.entries[index]
}

/** セリフ用の距離表記。1km 未満は m、以上は km。 */
internal fun formatNavDistance(meters: Double): String {
    if (!meters.isFinite() || meters <= 0.0) return "0m"
    return if (meters < 1_000.0) {
        "${meters.roundToInt()}m"
    } else {
        String.format(Locale.US, "%.1fkm", meters / 1_000.0)
    }
}

/** ｽﾀｯｸﾁｬﾝが読み上げる案内セリフを組み立てる。 */
internal fun navSpeech(
    direction: CompassDirection,
    distanceMeters: Double,
    relativeDegrees: Double,
): String {
    if (!distanceMeters.isFinite() || distanceMeters < NAV_ARRIVAL_DISTANCE_METERS) {
        return "目的地はすぐそこです。${servoHint(relativeDegrees)}"
    }
    val distanceLabel = formatNavDistance(distanceMeters)
    return "目的地は${direction.label}、${distanceLabel}先です。${servoHint(relativeDegrees)}"
}

private fun servoHint(relativeDegrees: Double): String = when {
    !relativeDegrees.isFinite() -> "まっすぐ向いています。"
    relativeDegrees > PAN_LIMIT_DEGREES -> "サーボは右いっぱいです。"
    relativeDegrees < -PAN_LIMIT_DEGREES -> "サーボは左いっぱいです。"
    relativeDegrees > NAV_TURN_THRESHOLD_DEGREES ->
        "右に${abs(relativeDegrees).roundToInt()}度向けてください。"
    relativeDegrees < -NAV_TURN_THRESHOLD_DEGREES ->
        "左に${abs(relativeDegrees).roundToInt()}度向けてください。"
    else -> "まっすぐ向いています。"
}

/**
 * M5Stack へ送る 1 コマンド分のスナップショット。
 * JSON 生成を純粋関数にしておき、送信処理（モック / BLE / Wi-Fi）と分離する。
 */
internal data class StackChanNavCommand(
    val destination: GeoPoint,
    val destinationName: String,
    val headingDegrees: Double,
    val bearingDegrees: Double,
    val relativeDegrees: Double,
    val distanceMeters: Double,
    val panDegrees: Double,
    val tiltDegrees: Double,
    val direction: CompassDirection,
    val speech: String,
) {
    fun toJson(seq: Int): String = buildString {
        append("{\"type\":\"nav\",\"seq\":").append(seq)
        append(",\"destination\":{\"name\":\"").append(destinationName.jsonEscaped())
        append("\",\"lat\":").append(decimal(destination.latitude, 6))
        append(",\"lon\":").append(decimal(destination.longitude, 6))
        append("},\"bearing\":").append(decimal1(bearingDegrees))
        append(",\"relative\":").append(decimal1(relativeDegrees))
        append(",\"distance_m\":").append(decimal1(distanceMeters))
        append(",\"servo\":{\"pan\":").append(decimal1(panDegrees))
        append(",\"tilt\":").append(decimal1(tiltDegrees))
        append("},\"speech\":\"").append(speech.jsonEscaped())
        append("\",\"heading\":").append(decimal1(headingDegrees))
        append("}")
    }
}

internal fun buildStackChanNavCommand(
    current: GeoPoint,
    destination: GeoPoint,
    destinationName: String,
    headingDegrees: Double,
): StackChanNavCommand {
    val bearing = bearingDegrees(current, destination)
    val distance = haversineDistanceMeters(current, destination)
    val relative = relativeAngle(bearing, headingDegrees)
    val direction = compassDirection(bearing)
    return StackChanNavCommand(
        destination = destination,
        destinationName = destinationName,
        headingDegrees = normalizeNavAngle(headingDegrees),
        bearingDegrees = bearing,
        relativeDegrees = relative,
        distanceMeters = distance,
        panDegrees = servoPanDegrees(relative),
        tiltDegrees = servoTiltDegrees(distance),
        direction = direction,
        speech = navSpeech(direction, distance, relative),
    )
}

/** M5Stack から返る ack（`{"type":"ack","seq":1,"pan":0,"tilt":0}`）の最小パーサー。 */
internal data class StackChanAck(
    val seq: Int,
    val panDegrees: Double,
    val tiltDegrees: Double,
)

private val ACK_SEQ = Regex("\"seq\"\\s*:\\s*(-?\\d+)")
private val ACK_PAN = Regex("\"pan\"\\s*:\\s*(-?\\d+(?:\\.\\d+)?)")
private val ACK_TILT = Regex("\"tilt\"\\s*:\\s*(-?\\d+(?:\\.\\d+)?)")

internal fun parseStackChanAck(json: String): StackChanAck? {
    if (!json.contains("\"ack\"")) return null
    val seq = ACK_SEQ.find(json)?.groupValues?.get(1)?.toIntOrNull() ?: return null
    val pan = ACK_PAN.find(json)?.groupValues?.get(1)?.toDoubleOrNull() ?: return null
    val tilt = ACK_TILT.find(json)?.groupValues?.get(1)?.toDoubleOrNull() ?: return null
    return StackChanAck(seq = seq, panDegrees = pan, tiltDegrees = tilt)
}

private fun decimal(value: Double, digits: Int): String {
    if (!value.isFinite()) return "0"
    return String.format(Locale.US, "%.${digits}f", value)
}

private fun decimal1(value: Double): String {
    if (!value.isFinite()) return "0.0"
    val rounded = (value * 10.0).roundToInt() / 10.0
    return decimal(if (rounded == 0.0) 0.0 else rounded, 1)
}

private fun String.jsonEscaped(): String = buildString {
    for (ch in this@jsonEscaped) {
        when (ch) {
            '"' -> append("\\\"")
            '\\' -> append("\\\\")
            '\n' -> append("\\n")
            '\r' -> append("\\r")
            '\t' -> append("\\t")
            else -> if (ch.code < 0x20) {
                append(String.format(Locale.US, "\\u%04x", ch.code))
            } else {
                append(ch)
            }
        }
    }
}
