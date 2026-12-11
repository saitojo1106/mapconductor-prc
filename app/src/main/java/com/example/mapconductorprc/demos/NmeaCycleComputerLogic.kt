package com.example.mapconductorprc.demos

import java.util.Locale
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin
import kotlin.math.sqrt

/** ノット → km/h。NMEA の RMC はノットで速度を返す。 */
internal const val NMEA_KNOTS_TO_KMH = 1.852

private const val NMEA_EARTH_RADIUS_METERS = 6_371_000.0

/** これ以上の移動は GPS の飛び（テレポート）とみなし、走行距離へ加算しない。 */
private const val NMEA_MAX_ACCEPTED_JUMP_METERS = 1_000.0

internal data class NmeaLocation(
    val latitude: Double,
    val longitude: Double,
)

internal enum class NmeaFixQuality(val code: Int, val label: String) {
    INVALID(0, "無効"),
    GPS(1, "GPS"),
    DGPS(2, "DGPS"),
    PPS(3, "PPS"),
    RTK_FIXED(4, "RTK Fixed"),
    RTK_FLOAT(5, "RTK Float"),
    ESTIMATED(6, "推定"),
    MANUAL(7, "手動"),
    SIMULATION(8, "シミュレーション"),
    ;

    companion object {
        fun fromCode(code: Int): NmeaFixQuality = entries.firstOrNull { it.code == code } ?: INVALID
    }
}

internal sealed interface NmeaSentence {
    val raw: String

    data class Gga(
        override val raw: String,
        val utcTime: String,
        val position: NmeaLocation?,
        val fixQuality: NmeaFixQuality,
        val satellites: Int,
        val hdop: Double?,
        val altitudeMeters: Double?,
        val geoidSeparationMeters: Double?,
    ) : NmeaSentence

    data class Rmc(
        override val raw: String,
        val utcTime: String,
        val active: Boolean,
        val position: NmeaLocation?,
        val speedKnots: Double?,
        val courseDegrees: Double?,
        val date: String,
        val magneticVariationDegrees: Double?,
    ) : NmeaSentence

    data class Unknown(
        override val raw: String,
        val talker: String,
        val type: String,
    ) : NmeaSentence
}

/** パーサの累積結果。UI はこの 1 つの値だけを描けばよい。 */
internal data class CycleComputerSnapshot(
    val fix: Boolean = false,
    val position: NmeaLocation? = null,
    val speedKmh: Double = 0.0,
    val altitudeMeters: Double? = null,
    val satellites: Int = 0,
    val bearingDegrees: Double? = null,
    val distanceMeters: Double = 0.0,
    val track: List<NmeaLocation> = emptyList(),
    val lastUtcTime: String? = null,
    val lastSentence: String? = null,
    val sentenceCount: Int = 0,
    val checksumFailures: Int = 0,
)

/** `$` と `*` の間の文字列の XOR チェックサム（0x00〜0xFF）。 */
internal fun nmeaChecksum(body: String): Int {
    var checksum = 0
    body.forEach { checksum = checksum xor it.code }
    return checksum and 0xFF
}

/** ボディ（`$` も `*` も含まない）から完全なセンテンスを組み立てる。 */
internal fun nmeaSentenceWithChecksum(body: String): String =
    "\$$body*" + String.format(Locale.US, "%02X", nmeaChecksum(body))

/**
 * チェックサムを検証する。
 * `$` 始まり・`*` + 16 進 2 桁の形になっていないものはすべて false。
 */
internal fun nmeaHasValidChecksum(sentence: String): Boolean {
    val trimmed = sentence.trim()
    if (!trimmed.startsWith('$')) return false
    val star = trimmed.lastIndexOf('*')
    if (star <= 1) return false
    val expected = trimmed.substring(star + 1).trim()
    if (expected.length != 2) return false
    if (expected.any { it.digitToIntOrNull(16) == null }) return false
    return nmeaChecksum(trimmed.substring(1, star)) == expected.toInt(16)
}

/**
 * NMEA の `ddmm.mmmm` / `dddmm.mmmm` を 10 進度へ変換する。
 * 分が 60 以上、負値、未知の半球記号は null。
 */
internal fun parseNmeaCoordinate(rawValue: String, hemisphere: String): Double? {
    if (rawValue.isBlank()) return null
    val value = rawValue.trim().toDoubleOrNull() ?: return null
    if (!value.isFinite() || value < 0.0) return null
    val degrees = floor(value / 100.0)
    val minutes = value - degrees * 100.0
    if (minutes >= 60.0) return null
    val decimal = degrees + minutes / 60.0
    return when (hemisphere.trim().uppercase()) {
        "N", "E" -> decimal
        "S", "W" -> -decimal
        else -> null
    }
}

/**
 * 緯度・経度の 4 フィールドをまとめて変換する。
 * 半球記号が緯度に N/S、経度に E/W 以外なら null。
 */
internal fun parseNmeaPosition(
    latitudeValue: String,
    latitudeHemisphere: String,
    longitudeValue: String,
    longitudeHemisphere: String,
): NmeaLocation? {
    val ns = latitudeHemisphere.trim().uppercase()
    val ew = longitudeHemisphere.trim().uppercase()
    if (ns != "N" && ns != "S") return null
    if (ew != "E" && ew != "W") return null
    val latitude = parseNmeaCoordinate(latitudeValue, ns) ?: return null
    val longitude = parseNmeaCoordinate(longitudeValue, ew) ?: return null
    if (latitude !in -90.0..90.0) return null
    if (longitude !in -180.0..180.0) return null
    return NmeaLocation(latitude, longitude)
}

/**
 * 1 センテンスをパースする。チェックサム不正・構造不正は null。
 * チェックサムは正しいが未対応の種別（TXT など）は [NmeaSentence.Unknown]。
 */
internal fun parseNmeaSentence(raw: String): NmeaSentence? {
    val trimmed = raw.trim()
    if (!nmeaHasValidChecksum(trimmed)) return null
    val star = trimmed.lastIndexOf('*')
    val body = trimmed.substring(1, star)
    if (body.any { it.code !in 0x20..0x7E }) return null
    val fields = body.split(',')
    val type = fields.firstOrNull().orEmpty()
    if (type.length < 3) return null
    val talker = type.take(2)
    return when (val sentenceType = type.drop(2)) {
        "GGA" -> parseGga(trimmed, fields)
        "RMC" -> parseRmc(trimmed, fields)
        else -> NmeaSentence.Unknown(raw = trimmed, talker = talker, type = sentenceType)
    }
}

private fun parseGga(raw: String, fields: List<String>): NmeaSentence? {
    if (fields.size < 10) return null
    val fixQuality = NmeaFixQuality.fromCode(fields[6].trim().toIntOrNull() ?: 0)
    val position = if (fixQuality == NmeaFixQuality.INVALID) {
        null
    } else {
        parseNmeaPosition(fields[2], fields[3], fields[4], fields[5])
    }
    return NmeaSentence.Gga(
        raw = raw,
        utcTime = fields[1].trim(),
        position = position,
        fixQuality = fixQuality,
        satellites = fields[7].trim().toIntOrNull() ?: 0,
        hdop = fields[8].finiteDoubleOrNull(),
        altitudeMeters = fields[9].finiteDoubleOrNull(),
        geoidSeparationMeters = fields.getOrNull(11)?.finiteDoubleOrNull(),
    )
}

private fun parseRmc(raw: String, fields: List<String>): NmeaSentence? {
    if (fields.size < 10) return null
    val active = fields[2].trim() == "A"
    val position = if (active) {
        parseNmeaPosition(fields[3], fields[4], fields[5], fields[6])
    } else {
        null
    }
    val variation = fields.getOrNull(10)?.finiteDoubleOrNull()?.let { value ->
        if (fields.getOrNull(11)?.trim()?.uppercase() == "W") -value else value
    }
    return NmeaSentence.Rmc(
        raw = raw,
        utcTime = fields[1].trim(),
        active = active,
        position = position,
        speedKnots = fields[7].finiteDoubleOrNull()?.takeIf { it >= 0.0 },
        courseDegrees = fields[8].finiteDoubleOrNull()?.takeIf { it in 0.0..360.0 },
        date = fields.getOrNull(9)?.trim().orEmpty(),
        magneticVariationDegrees = variation,
    )
}

// "NaN" / "Infinity" のような数値文字列は toDoubleOrNull が通ってしまうため、
// 有限値だけを採用する。
private fun String.finiteDoubleOrNull(): Double? =
    trim().toDoubleOrNull()?.takeIf { it.isFinite() }

internal fun knotsToKmh(knots: Double): Double = knots * NMEA_KNOTS_TO_KMH

/** 0〜360 に正規化する（負値・360 超・NaN 対応）。 */
internal fun nmeaNormalizeDegrees(degrees: Double): Double {
    if (!degrees.isFinite()) return 0.0
    return degrees.mod(360.0)
}

internal fun nmeaDistanceMeters(from: NmeaLocation, to: NmeaLocation): Double {
    val dLat = Math.toRadians(to.latitude - from.latitude)
    val dLon = Math.toRadians(to.longitude - from.longitude)
    val lat1 = Math.toRadians(from.latitude)
    val lat2 = Math.toRadians(to.latitude)
    val a = (sin(dLat / 2) * sin(dLat / 2) +
        cos(lat1) * cos(lat2) * sin(dLon / 2) * sin(dLon / 2)).coerceIn(0.0, 1.0)
    return 2 * NMEA_EARTH_RADIUS_METERS * atan2(sqrt(a), sqrt(1 - a))
}

/** 2 点間の初期方位（真北基準・時計回り）。 */
internal fun nmeaInitialBearing(from: NmeaLocation, to: NmeaLocation): Double {
    val lat1 = Math.toRadians(from.latitude)
    val lat2 = Math.toRadians(to.latitude)
    val dLon = Math.toRadians(to.longitude - from.longitude)
    val y = sin(dLon) * cos(lat2)
    val x = cos(lat1) * sin(lat2) - sin(lat1) * cos(lat2) * cos(dLon)
    return nmeaNormalizeDegrees(Math.toDegrees(atan2(y, x)))
}

/**
 * GGA / RMC を順に受け取り、サイコンの表示値を組み立てる。
 * 走行距離は連続するフィックスのハバサイン距離を積算し、
 * 0.5m 未満の揺れと 1km 超の飛びは無視する。
 */
internal class NmeaCycleComputer(
    private val trackCapacity: Int = 2_000,
    private val minMovementMeters: Double = 0.5,
) {
    private var state = CycleComputerSnapshot()

    val snapshot: CycleComputerSnapshot get() = state

    fun acceptRaw(raw: String): CycleComputerSnapshot {
        val parsed = parseNmeaSentence(raw)
        if (parsed == null) {
            state = state.copy(checksumFailures = state.checksumFailures + 1)
            return state
        }
        return accept(parsed)
    }

    fun accept(sentence: NmeaSentence): CycleComputerSnapshot {
        state = when (sentence) {
            is NmeaSentence.Gga -> applyGga(sentence)
            is NmeaSentence.Rmc -> applyRmc(sentence)
            is NmeaSentence.Unknown -> state.copy(
                lastSentence = sentence.raw,
                sentenceCount = state.sentenceCount + 1,
            )
        }
        return state
    }

    fun reset(): CycleComputerSnapshot {
        state = CycleComputerSnapshot()
        return state
    }

    private fun applyGga(gga: NmeaSentence.Gga): CycleComputerSnapshot {
        val next = state.copy(
            satellites = gga.satellites,
            altitudeMeters = gga.altitudeMeters ?: state.altitudeMeters,
            lastUtcTime = gga.utcTime.ifBlank { state.lastUtcTime },
            lastSentence = gga.raw,
            sentenceCount = state.sentenceCount + 1,
        )
        val position = gga.position
            ?: return next.copy(fix = false, speedKmh = 0.0)
        return applyPosition(next, position, courseDegrees = null)
    }

    private fun applyRmc(rmc: NmeaSentence.Rmc): CycleComputerSnapshot {
        val speed = when {
            !rmc.active -> 0.0
            rmc.speedKnots != null -> knotsToKmh(rmc.speedKnots)
            else -> state.speedKmh
        }
        val next = state.copy(
            speedKmh = speed,
            bearingDegrees = rmc.courseDegrees ?: state.bearingDegrees,
            lastUtcTime = rmc.utcTime.ifBlank { state.lastUtcTime },
            lastSentence = rmc.raw,
            sentenceCount = state.sentenceCount + 1,
            fix = if (rmc.active) state.fix else false,
        )
        val position = rmc.position
            ?: return next.copy(fix = false, speedKmh = 0.0)
        return applyPosition(next, position, rmc.courseDegrees)
    }

    private fun applyPosition(
        base: CycleComputerSnapshot,
        position: NmeaLocation,
        courseDegrees: Double?,
    ): CycleComputerSnapshot {
        val previous = base.position
        var distance = base.distanceMeters
        var bearing = base.bearingDegrees
        if (previous != null) {
            val moved = nmeaDistanceMeters(previous, position)
            if (moved >= minMovementMeters && moved <= NMEA_MAX_ACCEPTED_JUMP_METERS) {
                distance += moved
                if (courseDegrees == null) {
                    bearing = nmeaInitialBearing(previous, position)
                }
            }
        }
        val lastTrackPoint = base.track.lastOrNull()
        val shouldAppend = lastTrackPoint == null ||
            nmeaDistanceMeters(lastTrackPoint, position) >= minMovementMeters
        val track = if (shouldAppend) {
            (base.track + position).takeLast(trackCapacity)
        } else {
            base.track
        }
        return base.copy(
            fix = true,
            position = position,
            distanceMeters = distance,
            bearingDegrees = bearing,
            track = track,
        )
    }
}

private data class NmeaSimulationWaypoint(
    val location: NmeaLocation,
    val speedKmh: Double,
    val altitudeMeters: Double,
)

// 東京駅 → 皇居外苑 → 半蔵門 → 北の丸公園 → 神田 → 東京駅 の周回（約 5km）。
private val NMEA_SIMULATION_WAYPOINTS = listOf(
    NmeaSimulationWaypoint(NmeaLocation(35.68124, 139.76712), 0.0, 4.0),
    NmeaSimulationWaypoint(NmeaLocation(35.67900, 139.76200), 12.0, 3.5),
    NmeaSimulationWaypoint(NmeaLocation(35.67760, 139.75750), 18.0, 3.0),
    NmeaSimulationWaypoint(NmeaLocation(35.67980, 139.75280), 22.0, 4.0),
    NmeaSimulationWaypoint(NmeaLocation(35.68440, 139.75130), 16.0, 6.0),
    NmeaSimulationWaypoint(NmeaLocation(35.68830, 139.75490), 11.0, 9.0),
    NmeaSimulationWaypoint(NmeaLocation(35.69000, 139.76020), 14.0, 12.0),
    NmeaSimulationWaypoint(NmeaLocation(35.68710, 139.76510), 20.0, 8.0),
    NmeaSimulationWaypoint(NmeaLocation(35.68300, 139.76760), 9.0, 5.0),
    NmeaSimulationWaypoint(NmeaLocation(35.68124, 139.76712), 0.0, 4.0),
)

private const val NMEA_SIMULATION_STEPS_PER_SEGMENT = 10
private const val NMEA_SIMULATION_START_SECONDS = 12 * 3600

/**
 * 疑似的な NMEA ストリーム。GGA と RMC を 1 サンプル 1 秒で交互に並べる。
 * UI の再生ボタンはこのリストを先頭から流すだけ。
 */
internal fun simulatedNmeaStream(): List<String> {
    val sentences = ArrayList<String>()
    var sampleIndex = 0
    NMEA_SIMULATION_WAYPOINTS.zipWithNext().forEach { (from, to) ->
        val course = nmeaInitialBearing(from.location, to.location)
        for (step in 0 until NMEA_SIMULATION_STEPS_PER_SEGMENT) {
            val ratio = step.toDouble() / NMEA_SIMULATION_STEPS_PER_SEGMENT
            val location = NmeaLocation(
                latitude = from.location.latitude + (to.location.latitude - from.location.latitude) * ratio,
                longitude = from.location.longitude + (to.location.longitude - from.location.longitude) * ratio,
            )
            val speedKmh = from.speedKmh + (to.speedKmh - from.speedKmh) * ratio
            val altitude = from.altitudeMeters + (to.altitudeMeters - from.altitudeMeters) * ratio
            val seconds = NMEA_SIMULATION_START_SECONDS + sampleIndex
            val utcTime = formatNmeaTime(seconds)
            val speedKnots = speedKmh / NMEA_KNOTS_TO_KMH
            sentences += nmeaSentenceWithChecksum(
                buildGgaBody(
                    utcTime = utcTime,
                    location = location,
                    satellites = 11,
                    altitudeMeters = altitude,
                ),
            )
            sentences += nmeaSentenceWithChecksum(
                buildRmcBody(
                    utcTime = utcTime,
                    location = location,
                    speedKnots = speedKnots,
                    courseDegrees = course,
                ),
            )
            sampleIndex += 1
        }
    }
    return sentences
}

private fun formatNmeaTime(totalSeconds: Int): String {
    val secondsOfDay = totalSeconds % (24 * 3600)
    val hour = secondsOfDay / 3600
    val minute = (secondsOfDay % 3600) / 60
    val second = secondsOfDay % 60
    return String.format(Locale.US, "%02d%02d%02d.00", hour, minute, second)
}

private fun buildGgaBody(
    utcTime: String,
    location: NmeaLocation,
    satellites: Int,
    altitudeMeters: Double,
): String {
    val (latitudeText, ns) = formatNmeaCoordinate(location.latitude, degreeDigits = 2)
    val (longitudeText, ew) = formatNmeaCoordinate(location.longitude, degreeDigits = 3)
    return "GPGGA,$utcTime,$latitudeText,$ns,$longitudeText,$ew,1," +
        String.format(
            Locale.US,
            "%02d,0.9,%.1f,M,46.9,M,,",
            satellites,
            altitudeMeters,
        )
}

private fun buildRmcBody(
    utcTime: String,
    location: NmeaLocation,
    speedKnots: Double,
    courseDegrees: Double,
): String {
    val (latitudeText, ns) = formatNmeaCoordinate(location.latitude, degreeDigits = 2)
    val (longitudeText, ew) = formatNmeaCoordinate(location.longitude, degreeDigits = 3)
    return String.format(
        Locale.US,
        "GPRMC,%s,A,%s,%s,%s,%s,%.2f,%.1f,101226,0.0,W,A",
        utcTime,
        latitudeText,
        ns,
        longitudeText,
        ew,
        speedKnots,
        nmeaNormalizeDegrees(courseDegrees),
    )
}

private fun formatNmeaCoordinate(value: Double, degreeDigits: Int): Pair<String, String> {
    val absolute = abs(value)
    val degrees = absolute.toInt()
    val minutes = (absolute - degrees) * 60.0
    val hemisphere = when {
        degreeDigits == 2 && value < 0 -> "S"
        degreeDigits == 2 -> "N"
        value < 0 -> "W"
        else -> "E"
    }
    val text = String.format(Locale.US, "%0${degreeDigits}d%07.4f", degrees, minutes)
    return text to hemisphere
}
