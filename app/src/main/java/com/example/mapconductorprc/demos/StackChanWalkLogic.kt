package com.example.mapconductorprc.demos

import com.mapconductor.core.features.GeoPoint
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sin

// ｽﾀｯｸﾁｬﾝおさんぽ画面の純粋ロジック。Compose / Android API に依存させず JVM テストで検証する。
// ファームウェアは BLE / WebSocket で 1 行 JSON を送るだけなので、
// 受信側は「JSON → テレメトリ」「テレメトリ → 地図状態」の2段の純粋関数に寄せている。

internal const val STACK_CHAN_MAX_SPEECH_LENGTH = 60
internal const val STACK_CHAN_MIN_TRACK_MOVE_METERS = 1.2
internal const val STACK_CHAN_DEFAULT_MAX_TRACK_POINTS = 240
internal const val STACK_CHAN_LOW_BATTERY_PERCENT = 12
internal const val STACK_CHAN_SIMULATION_INTERVAL_MS = 900L

internal val STACK_CHAN_SIMULATION_START = GeoPoint(35.6812, 139.7671)

internal enum class StackChanMood(
    val jsonKey: String,
    val label: String,
    val emoji: String,
) {
    HAPPY("happy", "ごきげん", "😊"),
    EXCITED("excited", "わくわく", "🤩"),
    CALM("calm", "のんびり", "🙂"),
    SLEEPY("sleepy", "ねむねむ", "😴"),
    TIRED("tired", "おつかれ", "😪"),
    SURPRISED("surprised", "びっくり", "😲"),
    ;

    companion object {
        val fallback: StackChanMood get() = CALM
    }
}

internal fun stackChanMoodFromKey(key: String?): StackChanMood? {
    val normalized = key?.trim()?.lowercase(Locale.US) ?: return null
    return StackChanMood.entries.firstOrNull { it.jsonKey == normalized }
}

internal enum class StackChanTransport(
    val label: String,
    val note: String,
) {
    BLE(
        label = "BLE",
        note = "Nordic UART 風の Notify を想定。ファームウェア側は 20 バイト分割で送信",
    ),
    WEB_SOCKET(
        label = "WebSocket",
        note = "Wi-Fi 接続時に ws://<PC>:8765/ へ 1 秒ごとに JSON を送る想定",
    ),
}

internal data class StackChanTelemetry(
    val position: GeoPoint,
    val headingDegrees: Double,
    val mood: StackChanMood,
    val speech: String,
    // 取得できなかったパケットは null。UI では「--%」と表示する。
    val batteryPercent: Int?,
) {
    val latitude: Double get() = position.latitude
    val longitude: Double get() = position.longitude
}

internal sealed interface StackChanPacketResult {
    data class Accepted(
        val telemetry: StackChanTelemetry,
        val warnings: List<String> = emptyList(),
    ) : StackChanPacketResult

    data class Rejected(
        val reason: String,
    ) : StackChanPacketResult
}

internal fun normalizeHeading(heading: Double): Double {
    if (!heading.isFinite()) return 0.0
    return ((heading % 360.0) + 360.0) % 360.0
}

internal fun shortestHeadingDelta(from: Double, to: Double): Double {
    val normalizedFrom = normalizeHeading(from)
    return ((normalizeHeading(to) - normalizedFrom + 540.0) % 360.0) - 180.0
}

// 機首の向きが 359°→0° をまたいでも逆回転しないよう、最短差分で補間する。
internal fun smoothHeading(previous: Double?, next: Double, factor: Double = 0.45): Double {
    if (previous == null || !previous.isFinite()) return normalizeHeading(next)
    val clampedFactor = factor.coerceIn(0.0, 1.0)
    return normalizeHeading(previous + shortestHeadingDelta(previous, next) * clampedFactor)
}

internal fun effectiveMood(mood: StackChanMood, batteryPercent: Int?): StackChanMood =
    if (batteryPercent != null && batteryPercent <= STACK_CHAN_LOW_BATTERY_PERCENT) {
        StackChanMood.SLEEPY
    } else {
        mood
    }

internal fun stackChanBatteryLabel(batteryPercent: Int?): String =
    batteryPercent?.let { "$it%" } ?: "--%"

internal fun stackChanQuip(mood: StackChanMood, variant: Int): String {
    val lines = when (mood) {
        StackChanMood.HAPPY -> listOf(
            "おさんぽ、たのしいね！",
            "いい風だね〜",
            "きょうも元気にいこう！",
        )
        StackChanMood.EXCITED -> listOf(
            "わあ、お城が見えてきた！",
            "はやくはやく！",
            "ここ、すき！",
        )
        StackChanMood.CALM -> listOf(
            "のんびり歩こうね",
            "空がきれいだね",
            "いっしょだと、うれしいな",
        )
        StackChanMood.SLEEPY -> listOf(
            "ねむくなってきちゃった…",
            "ふわぁ…",
            "おうち帰ったらねようね",
        )
        StackChanMood.TIRED -> listOf(
            "ちょっと休憩しようか",
            "つかれたよぉ…",
            "ベンチ、さがそ？",
        )
        StackChanMood.SURPRISED -> listOf(
            "えっ、なにかいた！",
            "びっくりした！",
            "いまの、なに？",
        )
    }
    val index = ((variant % lines.size) + lines.size) % lines.size
    return lines[index]
}

internal fun stackChanSpeech(telemetry: StackChanTelemetry): String {
    if (telemetry.speech.isNotBlank()) return telemetry.speech
    val seed = (telemetry.latitude * 10_000 + telemetry.longitude * 10_000).roundToInt()
    return stackChanQuip(telemetry.mood, abs(seed))
}

internal fun formatStackChanDistance(meters: Double): String =
    if (meters >= 1000.0) {
        String.format(Locale.US, "%.2f km", meters / 1000.0)
    } else {
        String.format(Locale.US, "%.0f m", meters)
    }

internal fun formatStackChanCoordinate(telemetry: StackChanTelemetry): String =
    String.format(Locale.US, "%.5f, %.5f", telemetry.latitude, telemetry.longitude)

// ---- JSON パース ----------------------------------------------------------
// 依存を増やさないため、トップレベルがフラットなオブジェクトだけを読む小さなスキャナを持つ。
// ネストしたオブジェクト／配列は「未対応」として拒否し、中途半端に解釈しない。

private sealed interface StackChanJsonValue {
    data class Text(val value: String) : StackChanJsonValue
    data class Number(val value: Double) : StackChanJsonValue
    data class Flag(val value: Boolean) : StackChanJsonValue
    data object Null : StackChanJsonValue
}

private class FlatJsonScanner(private val source: String) {
    private var index = 0

    fun parseTopLevelObject(): Map<String, StackChanJsonValue>? {
        skipWhitespace()
        if (!consume('{')) return null
        skipWhitespace()
        val values = LinkedHashMap<String, StackChanJsonValue>()
        if (consume('}')) return finish(values)

        while (true) {
            skipWhitespace()
            val key = readQuotedString() ?: return null
            skipWhitespace()
            if (!consume(':')) return null
            skipWhitespace()
            values[key] = readValue() ?: return null
            skipWhitespace()
            when {
                consume(',') -> Unit
                consume('}') -> return finish(values)
                else -> return null
            }
        }
    }

    private fun finish(values: Map<String, StackChanJsonValue>): Map<String, StackChanJsonValue>? {
        skipWhitespace()
        return if (index == source.length) values else null
    }

    private fun readValue(): StackChanJsonValue? {
        if (index >= source.length) return null
        return when (source[index]) {
            '"' -> readQuotedString()?.let { StackChanJsonValue.Text(it) }
            't' -> readLiteral("true")?.let { StackChanJsonValue.Flag(true) }
            'f' -> readLiteral("false")?.let { StackChanJsonValue.Flag(false) }
            'n' -> readLiteral("null")?.let { StackChanJsonValue.Null }
            '{', '[' -> null
            else -> readNumber()?.let { StackChanJsonValue.Number(it) }
        }
    }

    private fun readLiteral(literal: String): Unit? {
        if (!source.startsWith(literal, index)) return null
        index += literal.length
        return Unit
    }

    private fun readNumber(): Double? {
        val start = index
        while (index < source.length && source[index] in "-+.eE0123456789") {
            index += 1
        }
        if (start == index) return null
        val token = source.substring(start, index)
        val value = token.toDoubleOrNull() ?: return null
        return if (value.isFinite()) value else null
    }

    private fun readQuotedString(): String? {
        if (!consume('"')) return null
        val builder = StringBuilder()
        while (index < source.length) {
            val char = source[index++]
            when (char) {
                '"' -> return builder.toString()
                '\\' -> {
                    if (index >= source.length) return null
                    when (val escaped = source[index++]) {
                        '"', '\\', '/' -> builder.append(escaped)
                        'b' -> builder.append('\b')
                        'f' -> builder.append('\u000C')
                        'n' -> builder.append('\n')
                        'r' -> builder.append('\r')
                        't' -> builder.append('\t')
                        'u' -> {
                            if (index + 4 > source.length) return null
                            val hex = source.substring(index, index + 4)
                            val code = hex.toIntOrNull(16) ?: return null
                            builder.append(code.toChar())
                            index += 4
                        }
                        else -> return null
                    }
                }
                else -> {
                    if (char < ' ') return null
                    builder.append(char)
                }
            }
        }
        return null
    }

    private fun skipWhitespace() {
        while (index < source.length && source[index].isWhitespace()) {
            index += 1
        }
    }

    private fun consume(expected: Char): Boolean {
        if (index >= source.length || source[index] != expected) return false
        index += 1
        return true
    }
}

private fun Map<String, StackChanJsonValue>.numberOrNull(key: String): Double? =
    (this[key] as? StackChanJsonValue.Number)?.value

private fun Map<String, StackChanJsonValue>.textOrNull(key: String): String? =
    (this[key] as? StackChanJsonValue.Text)?.value

internal fun parseStackChanPacket(json: String): StackChanPacketResult {
    val fields = FlatJsonScanner(json).parseTopLevelObject()
        ?: return StackChanPacketResult.Rejected("JSON オブジェクトとして解析できません（1行JSONを貼り付けてください）")

    val warnings = mutableListOf<String>()

    val latitude = fields.numberOrNull("lat")
        ?: return StackChanPacketResult.Rejected("lat が数値ではありません")
    if (latitude !in -90.0..90.0) {
        return StackChanPacketResult.Rejected("lat が範囲外です（$latitude）")
    }

    val longitude = fields.numberOrNull("lng")
        ?: return StackChanPacketResult.Rejected("lng が数値ではありません")
    if (longitude !in -180.0..180.0) {
        return StackChanPacketResult.Rejected("lng が範囲外です（$longitude）")
    }

    val rawHeading = fields.numberOrNull("heading")
    val heading = when {
        rawHeading == null -> {
            warnings += "heading が無いため 0° として扱います"
            0.0
        }
        rawHeading !in 0.0..360.0 -> {
            warnings += "heading ${rawHeading.roundToInt()}° を 0〜360° に正規化しました"
            normalizeHeading(rawHeading)
        }
        else -> normalizeHeading(rawHeading)
    }

    val rawMood = fields.textOrNull("mood")
    val mood = when {
        rawMood == null -> {
            warnings += "mood が無いため ${StackChanMood.fallback.label} として扱います"
            StackChanMood.fallback
        }
        else -> stackChanMoodFromKey(rawMood) ?: run {
            warnings += "mood \"$rawMood\" は不明なため ${StackChanMood.fallback.label} として扱います"
            StackChanMood.fallback
        }
    }

    var speech = fields.textOrNull("speech")?.trim().orEmpty()
    if (speech.length > STACK_CHAN_MAX_SPEECH_LENGTH) {
        speech = speech.take(STACK_CHAN_MAX_SPEECH_LENGTH)
        warnings += "speech を ${STACK_CHAN_MAX_SPEECH_LENGTH} 文字に切り詰めました"
    }

    val rawBattery = fields.numberOrNull("battery")
    val battery = when {
        rawBattery == null -> {
            warnings += "battery が無いため残量は未取得として扱います"
            null
        }
        rawBattery !in 0.0..100.0 -> {
            warnings += "battery ${rawBattery.roundToInt()}% を 0〜100% に丸めました"
            rawBattery.roundToInt().coerceIn(0, 100)
        }
        else -> rawBattery.roundToInt()
    }

    val moodAfterBattery = effectiveMood(mood, battery)
    if (moodAfterBattery != mood) {
        warnings += "電池残量が ${battery}% のため眠そうな表情に切り替えました"
    }

    return StackChanPacketResult.Accepted(
        telemetry = StackChanTelemetry(
            position = GeoPoint(latitude, longitude),
            headingDegrees = heading,
            mood = moodAfterBattery,
            speech = speech,
            batteryPercent = battery,
        ),
        warnings = warnings,
    )
}

// ---- 状態管理 --------------------------------------------------------------

internal data class StackChanWalkState(
    val telemetry: StackChanTelemetry? = null,
    val displayedHeading: Double = 0.0,
    val track: List<GeoPoint> = emptyList(),
    val acceptedPackets: Int = 0,
    val rejectedPackets: Int = 0,
    val droppedTrackPoints: Int = 0,
    val distanceMeters: Double = 0.0,
    val simulationIndex: Int = -1,
    val isSimulating: Boolean = false,
    val lastWarnings: List<String> = emptyList(),
    val lastRejection: String? = null,
) {
    val lastPosition: GeoPoint? get() = telemetry?.position
}

internal fun StackChanWalkState.receiveTelemetry(
    telemetry: StackChanTelemetry,
    maxTrackPoints: Int = STACK_CHAN_DEFAULT_MAX_TRACK_POINTS,
): StackChanWalkState {
    val limit = maxTrackPoints.coerceAtLeast(1)
    val previous = lastPosition
    val movedMeters = previous?.let { distanceMetersBetween(it, telemetry.position) }
    val moved = movedMeters == null || movedMeters >= STACK_CHAN_MIN_TRACK_MOVE_METERS

    val nextTrack = track.toMutableList()
    var dropped = droppedTrackPoints
    var addedDistance = distanceMeters
    if (nextTrack.isEmpty()) {
        nextTrack += telemetry.position
    } else if (moved) {
        nextTrack += telemetry.position
        addedDistance += movedMeters ?: 0.0
    } else {
        // GPS の微小な揺れは点を増やさず、終端だけ最新へ寄せる。
        nextTrack[nextTrack.lastIndex] = telemetry.position
    }
    if (nextTrack.size > limit) {
        dropped += nextTrack.size - limit
        while (nextTrack.size > limit) {
            nextTrack.removeAt(0)
        }
    }

    return copy(
        telemetry = telemetry,
        displayedHeading = smoothHeading(displayedHeading, telemetry.headingDegrees),
        track = nextTrack,
        acceptedPackets = acceptedPackets + 1,
        droppedTrackPoints = dropped,
        distanceMeters = addedDistance,
        lastRejection = null,
    )
}

internal fun StackChanWalkState.receive(
    result: StackChanPacketResult,
    maxTrackPoints: Int = STACK_CHAN_DEFAULT_MAX_TRACK_POINTS,
): StackChanWalkState = when (result) {
    is StackChanPacketResult.Accepted -> receiveTelemetry(result.telemetry, maxTrackPoints).copy(
        lastWarnings = result.warnings,
    )
    is StackChanPacketResult.Rejected -> copy(
        rejectedPackets = rejectedPackets + 1,
        lastRejection = result.reason,
    )
}

// ---- おさんぽシミュレーション ----------------------------------------------
// 東京駅から皇居の外周をなぞる周回路。1 フレーム = 約8m 進み、方位は進行方向から作る。

private data class SimulationLeg(
    val bearingDegrees: Double,
    val steps: Int,
    val metersPerStep: Double,
    val mood: StackChanMood,
)

private val SIMULATION_LEGS = listOf(
    SimulationLeg(bearingDegrees = 315.0, steps = 20, metersPerStep = 8.0, mood = StackChanMood.EXCITED),
    SimulationLeg(bearingDegrees = 270.0, steps = 24, metersPerStep = 8.0, mood = StackChanMood.EXCITED),
    SimulationLeg(bearingDegrees = 225.0, steps = 18, metersPerStep = 8.0, mood = StackChanMood.HAPPY),
    SimulationLeg(bearingDegrees = 180.0, steps = 20, metersPerStep = 8.0, mood = StackChanMood.CALM),
    SimulationLeg(bearingDegrees = 135.0, steps = 18, metersPerStep = 8.0, mood = StackChanMood.TIRED),
    SimulationLeg(bearingDegrees = 90.0, steps = 20, metersPerStep = 8.0, mood = StackChanMood.CALM),
    SimulationLeg(bearingDegrees = 45.0, steps = 20, metersPerStep = 8.0, mood = StackChanMood.HAPPY),
    SimulationLeg(bearingDegrees = 0.0, steps = 18, metersPerStep = 8.0, mood = StackChanMood.SLEEPY),
)

private fun buildSimulationFrames(): List<StackChanTelemetry> {
    val frames = mutableListOf(
        StackChanTelemetry(
            position = STACK_CHAN_SIMULATION_START,
            headingDegrees = SIMULATION_LEGS.first().bearingDegrees,
            mood = StackChanMood.CALM,
            speech = stackChanQuip(StackChanMood.CALM, 0),
            batteryPercent = 96,
        ),
    )
    var current = STACK_CHAN_SIMULATION_START
    var frameIndex = 0
    SIMULATION_LEGS.forEachIndexed { legIndex, leg ->
        repeat(leg.steps) { step ->
            current = destinationPoint(current, leg.bearingDegrees, leg.metersPerStep)
            frameIndex += 1
            val wobble = sin(frameIndex * 0.6) * 5.0
            frames += StackChanTelemetry(
                position = current,
                headingDegrees = normalizeHeading(leg.bearingDegrees + wobble),
                mood = leg.mood,
                speech = stackChanQuip(leg.mood, step + legIndex),
                batteryPercent = (96 - frameIndex / 4).coerceAtLeast(8),
            )
        }
    }
    return frames
}

internal val STACK_CHAN_SIMULATION_FRAMES: List<StackChanTelemetry> = buildSimulationFrames()

internal fun simulationFrame(index: Int): StackChanTelemetry {
    val size = STACK_CHAN_SIMULATION_FRAMES.size
    val wrapped = ((index % size) + size) % size
    return STACK_CHAN_SIMULATION_FRAMES[wrapped]
}

internal fun advanceSimulation(state: StackChanWalkState): StackChanWalkState {
    val nextIndex = state.simulationIndex + 1
    return state.receiveTelemetry(simulationFrame(nextIndex)).copy(
        simulationIndex = nextIndex,
        isSimulating = true,
    )
}
