package com.example.mapconductorprc.demos

import com.mapconductor.core.features.GeoPoint
import com.mapconductor.core.features.GeoPointInterface
import com.mapconductor.core.features.GeoRectBounds
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

// LoRa / Meshtastic オフラインメッシュ画面の純粋ロジック。
// Compose / Android API に依存させず、JVM ユニットテストでパケット解析・電波品質・
// 生存タイムアウト・メッシュリンク生成・疑似受信シミュレーションを検証する。

internal const val LORA_EARTH_RADIUS_METERS = 6_371_008.8

// Meshtastic の Position は緯度経度を 1e-7 度の整数で運ぶ（latitudeI / longitudeI）。
internal const val LORA_POSITION_SCALE = 10_000_000.0

internal const val LORA_ONLINE_WINDOW_SECONDS = 120L
internal const val LORA_DELAYED_WINDOW_SECONDS = 600L
internal const val LORA_PEER_LINK_RANGE_METERS = 1_500.0

internal const val LORA_SELF_NODE_ID = "!00000001"

// デモのシミュレーション時計。実時刻に依存させず、テストと画面で同じ値を使う。
internal const val LORA_SIM_START_EPOCH_SECONDS = 1_765_000_000L
internal const val LORA_SIM_SECONDS_PER_TICK = 60L
internal const val LORA_TICK_INTERVAL_MS = 2_000L

internal enum class LoraSignalRank(
    val label: String,
    val shortLabel: String,
    val bars: Int,
) {
    EXCELLENT("良好", "強", 4),
    GOOD("安定", "良", 3),
    FAIR("弱め", "中", 2),
    POOR("微弱", "弱", 1),
    UNKNOWN("不明", "—", 0),
    ;
}

// RSSI と SNR をそれぞれ 4 段階に落とし、悪い方（min）を総合ランクにする。
// LoRa は RSSI が良くても SNR が崩れると復調できないため、片方だけで判断しない。
internal fun loraRssiScore(rssiDbm: Int?): Int? = when {
    rssiDbm == null -> null
    rssiDbm >= -85 -> 3
    rssiDbm >= -100 -> 2
    rssiDbm >= -115 -> 1
    else -> 0
}

internal fun loraSnrScore(snrDb: Double?): Int? = when {
    snrDb == null -> null
    snrDb >= 5.0 -> 3
    snrDb >= 0.0 -> 2
    snrDb >= -7.0 -> 1
    else -> 0
}

internal fun loraSignalRank(rssiDbm: Int?, snrDb: Double?): LoraSignalRank {
    val rssi = loraRssiScore(rssiDbm)
    val snr = loraSnrScore(snrDb)
    val score = when {
        rssi != null && snr != null -> minOf(rssi, snr)
        rssi != null -> rssi
        snr != null -> snr
        else -> return LoraSignalRank.UNKNOWN
    }
    return when (score) {
        3 -> LoraSignalRank.EXCELLENT
        2 -> LoraSignalRank.GOOD
        1 -> LoraSignalRank.FAIR
        else -> LoraSignalRank.POOR
    }
}

// ノード同士の距離から推定するリンク品質。RSSI は受信側（自分）基準の実測値なので、
// 仲間同士のリンクは距離による推定であることを estimated=true で区別する。
internal fun loraEstimatedLinkRank(
    distanceMeters: Double,
    rangeMeters: Double = LORA_PEER_LINK_RANGE_METERS,
): LoraSignalRank {
    if (!distanceMeters.isFinite() || distanceMeters < 0.0 || rangeMeters <= 0.0) {
        return LoraSignalRank.UNKNOWN
    }
    if (distanceMeters > rangeMeters) {
        return LoraSignalRank.UNKNOWN
    }
    val ratio = distanceMeters / rangeMeters
    return when {
        ratio <= 0.25 -> LoraSignalRank.EXCELLENT
        ratio <= 0.5 -> LoraSignalRank.GOOD
        ratio <= 0.75 -> LoraSignalRank.FAIR
        else -> LoraSignalRank.POOR
    }
}

internal enum class LoraNodeStatus(val label: String) {
    ONLINE("オンライン"),
    DELAYED("遅延"),
    LOST("ロスト"),
    ;
}

internal fun loraElapsedSeconds(nowEpochSeconds: Long, lastSeenEpochSeconds: Long): Long =
    (nowEpochSeconds - lastSeenEpochSeconds).coerceAtLeast(0L)

internal fun loraNodeStatus(elapsedSeconds: Long): LoraNodeStatus = when {
    elapsedSeconds <= LORA_ONLINE_WINDOW_SECONDS -> LoraNodeStatus.ONLINE
    elapsedSeconds <= LORA_DELAYED_WINDOW_SECONDS -> LoraNodeStatus.DELAYED
    else -> LoraNodeStatus.LOST
}

// Meshtastic は hopStart（送信時の hop limit）と hopLimit（受信時の残り）の差で
// 何回中継されたかを推定できる。値が欠けていれば null。
internal fun loraHopsAway(hopStart: Int?, hopLimit: Int?): Int? {
    if (hopStart == null || hopLimit == null) return null
    if (hopStart < 0 || hopLimit < 0) return null
    return (hopStart - hopLimit).coerceAtLeast(0)
}

internal data class LoraPositionPacket(
    val nodeId: String,
    val shortName: String?,
    val position: GeoPoint,
    val rssiDbm: Int?,
    val snrDb: Double?,
    val batteryPercent: Int?,
    val lastSeenEpochSeconds: Long,
    val hopsAway: Int?,
    val packetId: Long?,
)

internal data class LoraNode(
    val nodeId: String,
    val shortName: String,
    val position: GeoPoint,
    val rssiDbm: Int?,
    val snrDb: Double?,
    val batteryPercent: Int?,
    val lastSeenEpochSeconds: Long,
    val hopsAway: Int?,
) {
    fun signalRank(): LoraSignalRank = loraSignalRank(rssiDbm, snrDb)

    fun status(nowEpochSeconds: Long): LoraNodeStatus =
        loraNodeStatus(loraElapsedSeconds(nowEpochSeconds, lastSeenEpochSeconds))
}

// Meshtastic の `from` は 32bit のノード番号。慣例に合わせて 8 桁小文字 hex の
// "!a1b2c3d4" 形式へ変換する。
internal fun loraNodeIdFromNumber(nodeNumber: Long): String =
    "!" + (nodeNumber and 0xFFFF_FFFFL).toString(16).padStart(8, '0')

internal fun loraDistanceMeters(
    from: GeoPointInterface,
    to: GeoPointInterface,
): Double {
    val dLat = Math.toRadians(to.latitude - from.latitude)
    val dLon = Math.toRadians(to.longitude - from.longitude)
    val lat1 = Math.toRadians(from.latitude)
    val lat2 = Math.toRadians(to.latitude)
    val h = sin(dLat / 2) * sin(dLat / 2) +
        cos(lat1) * cos(lat2) * sin(dLon / 2) * sin(dLon / 2)
    return 2 * LORA_EARTH_RADIUS_METERS * asin(sqrt(h.coerceIn(0.0, 1.0)))
}

// --- JSON パース -------------------------------------------------------------
// Android の org.json は JVM ユニットテストでスタブになるため、必要な範囲だけを
// 標準ライブラリで読む小さな JSON リーダーを同梱する。

private class LoraJsonReader(private val text: String) {
    private var index = 0

    fun parse(): Any? {
        val value = parseValue()
        skipWhitespace()
        if (index != text.length) fail("末尾に余分な文字があります")
        return value
    }

    private fun parseValue(): Any? {
        skipWhitespace()
        if (index >= text.length) fail("JSON が途中で終わっています")
        return when (text[index]) {
            '{' -> parseObject()
            '[' -> parseArray()
            '"' -> parseString()
            't' -> parseLiteral("true", true)
            'f' -> parseLiteral("false", false)
            'n' -> parseLiteral("null", null)
            else -> parseNumber()
        }
    }

    private fun parseObject(): Map<String, Any?> {
        expect('{')
        val map = linkedMapOf<String, Any?>()
        skipWhitespace()
        if (peek() == '}') {
            index += 1
            return map
        }
        while (true) {
            skipWhitespace()
            val key = parseString()
            skipWhitespace()
            expect(':')
            map[key] = parseValue()
            skipWhitespace()
            when (peek()) {
                ',' -> index += 1
                '}' -> {
                    index += 1
                    return map
                }
                else -> fail("オブジェクトの区切りが不正です")
            }
        }
    }

    private fun parseArray(): List<Any?> {
        expect('[')
        val list = mutableListOf<Any?>()
        skipWhitespace()
        if (peek() == ']') {
            index += 1
            return list
        }
        while (true) {
            list += parseValue()
            skipWhitespace()
            when (peek()) {
                ',' -> index += 1
                ']' -> {
                    index += 1
                    return list
                }
                else -> fail("配列の区切りが不正です")
            }
        }
    }

    private fun parseString(): String {
        expect('"')
        val builder = StringBuilder()
        while (index < text.length) {
            val char = text[index]
            index += 1
            when (char) {
                '"' -> return builder.toString()
                '\\' -> {
                    if (index >= text.length) fail("エスケープが途中で終わっています")
                    when (val escaped = text[index]) {
                        '"' -> builder.append('"')
                        '\\' -> builder.append('\\')
                        '/' -> builder.append('/')
                        'b' -> builder.append('\b')
                        'f' -> builder.append('\u000C')
                        'n' -> builder.append('\n')
                        'r' -> builder.append('\r')
                        't' -> builder.append('\t')
                        'u' -> {
                            if (index + 4 >= text.length) fail("Unicode エスケープが不正です")
                            val hex = text.substring(index + 1, index + 5)
                            val code = hex.toIntOrNull(16) ?: fail("Unicode エスケープが不正です")
                            builder.append(code.toChar())
                            index += 4
                        }
                        else -> fail("未対応のエスケープです: $escaped")
                    }
                    index += 1
                }
                else -> builder.append(char)
            }
        }
        fail("文字列が閉じられていません")
    }

    private fun parseNumber(): Any {
        val start = index
        if (peek() == '-') index += 1
        while (index < text.length && text[index].isDigit()) index += 1
        var isDouble = false
        if (index < text.length && text[index] == '.') {
            isDouble = true
            index += 1
            while (index < text.length && text[index].isDigit()) index += 1
        }
        if (index < text.length && (text[index] == 'e' || text[index] == 'E')) {
            isDouble = true
            index += 1
            if (index < text.length && (text[index] == '+' || text[index] == '-')) index += 1
            while (index < text.length && text[index].isDigit()) index += 1
        }
        val token = text.substring(start, index)
        if (token.isEmpty() || token == "-") fail("数値が不正です")
        return if (isDouble) token.toDouble() else token.toLongOrNull() ?: token.toDouble()
    }

    private fun parseLiteral(literal: String, value: Any?): Any? {
        if (!text.startsWith(literal, index)) fail("リテラルが不正です")
        index += literal.length
        return value
    }

    private fun skipWhitespace() {
        while (index < text.length && text[index].isWhitespace()) index += 1
    }

    private fun peek(): Char? = if (index < text.length) text[index] else null

    private fun expect(expected: Char) {
        skipWhitespace()
        if (peek() != expected) fail("'$expected' を期待しました")
        index += 1
    }

    private fun fail(message: String): Nothing =
        throw IllegalArgumentException("$message (index=$index)")
}

private fun loraJsonDocuments(text: String): List<Any?> {
    val trimmed = text.trim()
    if (trimmed.isEmpty()) return emptyList()
    val whole = runCatching { LoraJsonReader(trimmed).parse() }.getOrNull()
    if (whole is List<*>) return whole
    if (whole is Map<*, *>) return listOf(whole)
    // NDJSON（1 行 1 パケット）を想定し、壊れた行だけ捨てる。
    return trimmed.lineSequence()
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .mapNotNull { line -> runCatching { LoraJsonReader(line).parse() }.getOrNull() }
        .toList()
}

private fun loraNumber(map: Map<*, *>, vararg keys: String): Double? {
    keys.forEach { key ->
        when (val value = map[key]) {
            is Number -> if (value.toDouble().isFinite()) return value.toDouble()
            is String -> value.trim().toDoubleOrNull()?.takeIf { it.isFinite() }?.let { return it }
        }
    }
    return null
}

private fun loraInt(map: Map<*, *>, vararg keys: String): Int? =
    loraNumber(map, *keys)?.let { value ->
        if (value.isFinite() && value in Int.MIN_VALUE.toDouble()..Int.MAX_VALUE.toDouble()) {
            value.toInt()
        } else {
            null
        }
    }

private fun loraLong(map: Map<*, *>, vararg keys: String): Long? =
    loraNumber(map, *keys)?.let { value ->
        if (value.isFinite() && value in Long.MIN_VALUE.toDouble()..Long.MAX_VALUE.toDouble()) {
            value.toLong()
        } else {
            null
        }
    }

private fun loraString(map: Map<*, *>, vararg keys: String): String? {
    keys.forEach { key ->
        (map[key] as? String)?.trim()?.takeIf { it.isNotEmpty() }?.let { return it }
    }
    return null
}

private fun loraObject(map: Map<*, *>, vararg keys: String): Map<*, *>? {
    keys.forEach { key ->
        (map[key] as? Map<*, *>)?.let { return it }
    }
    return null
}

// Meshtastic の「from radio」形式と、フラットな簡易形式の両方を受け付ける。
internal fun parseLoraPacket(
    raw: Map<*, *>,
    fallbackTimestampSeconds: Long = 0L,
): LoraPositionPacket? {
    val decoded = loraObject(raw, "decoded")
    val position = loraObject(decoded ?: emptyMap<String, Any?>(), "position")
        ?: loraObject(raw, "position")
    val user = loraObject(decoded ?: emptyMap<String, Any?>(), "user")
        ?: loraObject(raw, "user")
    val metrics = loraObject(decoded ?: emptyMap<String, Any?>(), "deviceMetrics")
        ?: loraObject(raw, "deviceMetrics")

    val latitude = (loraNumber(position ?: emptyMap<String, Any?>(), "latitudeI")
        ?.div(LORA_POSITION_SCALE))
        ?: loraNumber(position ?: emptyMap<String, Any?>(), "latitude", "lat")
        ?: loraNumber(raw, "latitude", "lat")
        ?: return null
    val longitude = (loraNumber(position ?: emptyMap<String, Any?>(), "longitudeI")
        ?.div(LORA_POSITION_SCALE))
        ?: loraNumber(position ?: emptyMap<String, Any?>(), "longitude", "lon", "lng")
        ?: loraNumber(raw, "longitude", "lon", "lng")
        ?: return null

    if (!latitude.isFinite() || !longitude.isFinite()) return null
    if (latitude !in -90.0..90.0 || longitude !in -180.0..180.0) return null
    // Meshtastic は未測位だと (0,0) を送ることがある。地図上では使わない。
    if (latitude == 0.0 && longitude == 0.0) return null

    val nodeNumber = loraLong(raw, "from", "fromNum", "nodeNum")
    val nodeId = loraString(raw, "nodeId", "node_id", "fromId")
        ?: nodeNumber?.let(::loraNodeIdFromNumber)
        ?: return null

    val shortName = loraString(raw, "shortName", "short_name")
        ?: loraString(user ?: emptyMap<String, Any?>(), "shortName", "short_name")
    val timestamp = loraLong(position ?: emptyMap<String, Any?>(), "time")
        ?: loraLong(raw, "rxTime", "timestamp", "time")
        ?: fallbackTimestampSeconds
    val lastSeen = if (timestamp > 0L) timestamp else fallbackTimestampSeconds

    val hopStart = loraInt(raw, "hopStart")
    val hopLimit = loraInt(raw, "hopLimit")

    return LoraPositionPacket(
        nodeId = nodeId,
        shortName = shortName,
        position = GeoPoint(latitude, longitude),
        rssiDbm = loraInt(raw, "rssi", "rxRssi"),
        snrDb = loraNumber(raw, "snr", "rxSnr"),
        batteryPercent = loraInt(raw, "batteryPercent", "battery", "batteryLevel")
            ?: loraInt(metrics ?: emptyMap<String, Any?>(), "batteryLevel"),
        lastSeenEpochSeconds = lastSeen,
        hopsAway = loraHopsAway(hopStart, hopLimit),
        packetId = loraLong(raw, "id", "packetId"),
    )
}

// JSON 1 個・配列・NDJSON のいずれも受け付け、解析できない要素だけを捨てる。
internal fun parseLoraPackets(
    text: String,
    fallbackTimestampSeconds: Long = 0L,
): List<LoraPositionPacket> = loraJsonDocuments(text).mapNotNull { document ->
    (document as? Map<*, *>)?.let { parseLoraPacket(it, fallbackTimestampSeconds) }
}

// 同じノードの複数パケットは最新（lastSeen が新しい）ものを採用する。
// 名前・バッテリーのように最新パケットで欠けることがある値は、古い値で補完する。
internal fun mergeLoraNodes(packets: List<LoraPositionPacket>): List<LoraNode> =
    packets.groupBy { it.nodeId }
        .map { (nodeId, group) ->
            val ordered = group.sortedWith(
                compareByDescending<LoraPositionPacket> { it.lastSeenEpochSeconds }
                    .thenByDescending { it.packetId ?: 0L },
            )
            val latest = ordered.first()
            LoraNode(
                nodeId = nodeId,
                shortName = ordered.firstNotNullOfOrNull { packet ->
                    packet.shortName?.takeIf { it.isNotBlank() }
                } ?: nodeId,
                position = latest.position,
                rssiDbm = latest.rssiDbm,
                snrDb = latest.snrDb,
                batteryPercent = ordered.firstNotNullOfOrNull { it.batteryPercent },
                lastSeenEpochSeconds = latest.lastSeenEpochSeconds,
                hopsAway = latest.hopsAway,
            )
        }
        .sortedBy { it.nodeId }

internal data class LoraMeshLink(
    val fromNodeId: String,
    val toNodeId: String,
    val distanceMeters: Double,
    val rank: LoraSignalRank,
    val estimated: Boolean,
) {
    val id: String
        get() = "lora-link-$fromNodeId-$toNodeId"
}

// 自分 ↔ 各ノードは受信 RSSI/SNR による実測リンク。
// 仲間同士は直接の RSSI が分からないため、距離から推定したリンク（estimated）を張る。
// ロストしたノードへのリンクは切断扱いで描かない。
internal fun buildLoraMeshLinks(
    nodes: List<LoraNode>,
    nowEpochSeconds: Long,
    selfNodeId: String? = LORA_SELF_NODE_ID,
    peerRangeMeters: Double = LORA_PEER_LINK_RANGE_METERS,
): List<LoraMeshLink> {
    if (nodes.isEmpty()) return emptyList()
    val alive = nodes.filter {
        it.nodeId != selfNodeId && it.status(nowEpochSeconds) != LoraNodeStatus.LOST
    }
    val links = mutableListOf<LoraMeshLink>()
    val self = selfNodeId?.let { id -> nodes.firstOrNull { it.nodeId == id } }
    if (self != null) {
        alive.forEach { node ->
            links += LoraMeshLink(
                fromNodeId = self.nodeId,
                toNodeId = node.nodeId,
                distanceMeters = loraDistanceMeters(self.position, node.position),
                rank = node.signalRank(),
                estimated = false,
            )
        }
    }
    for (i in alive.indices) {
        for (j in i + 1 until alive.size) {
            val from = alive[i]
            val to = alive[j]
            val distance = loraDistanceMeters(from.position, to.position)
            val rank = loraEstimatedLinkRank(distance, peerRangeMeters)
            if (rank == LoraSignalRank.UNKNOWN) continue
            links += LoraMeshLink(
                fromNodeId = from.nodeId,
                toNodeId = to.nodeId,
                distanceMeters = distance,
                rank = rank,
                estimated = true,
            )
        }
    }
    return links.sortedWith(
        compareBy<LoraMeshLink> { it.estimated }.thenBy { it.distanceMeters },
    )
}

internal fun sortLoraNodesForDisplay(
    nodes: List<LoraNode>,
    nowEpochSeconds: Long,
): List<LoraNode> = nodes.sortedWith(
    compareBy<LoraNode> { node ->
        when (node.status(nowEpochSeconds)) {
            LoraNodeStatus.ONLINE -> 0
            LoraNodeStatus.DELAYED -> 1
            LoraNodeStatus.LOST -> 2
        }
    }.thenBy { it.nodeId },
)

internal fun loraStatusCounts(
    nodes: List<LoraNode>,
    nowEpochSeconds: Long,
): Map<LoraNodeStatus, Int> =
    LoraNodeStatus.entries.associateWith { status ->
        nodes.count { it.status(nowEpochSeconds) == status }
    }

internal fun loraBounds(points: List<GeoPointInterface>): GeoRectBounds? {
    if (points.isEmpty()) return null
    val bounds = GeoRectBounds()
    points.forEach { bounds.extend(it) }
    return bounds
}

internal fun formatLoraElapsed(seconds: Long): String {
    val value = seconds.coerceAtLeast(0L)
    return when {
        value < 60L -> "${value}秒前"
        value < 3_600L -> "${value / 60L}分前"
        value < 86_400L -> "${value / 3_600L}時間前"
        else -> "${value / 86_400L}日前"
    }
}

internal fun formatLoraBattery(percent: Int?): String = when {
    percent == null -> "不明"
    percent > 100 -> "外部電源"
    percent <= 0 -> "0%"
    else -> "$percent%"
}

internal fun formatLoraSignal(node: LoraNode): String {
    val rssi = node.rssiDbm?.let { "$it dBm" } ?: "-- dBm"
    val snr = node.snrDb?.let { String.format(Locale.US, "%.1f dB", it) } ?: "-- dB"
    return "RSSI $rssi / SNR $snr"
}

internal fun loraNodeSummary(node: LoraNode, nowEpochSeconds: Long): String {
    val elapsed = loraElapsedSeconds(nowEpochSeconds, node.lastSeenEpochSeconds)
    return "${node.shortName} / ${node.signalRank().label} / " +
        "${node.status(nowEpochSeconds).label} / ${formatLoraElapsed(elapsed)} / " +
        "電池 ${formatLoraBattery(node.batteryPercent)}"
}

private val LORA_CLOCK_FORMAT = DateTimeFormatter.ofPattern("HH:mm:ss")

internal fun formatLoraSimClock(epochSeconds: Long): String =
    Instant.ofEpochSecond(epochSeconds)
        .atOffset(ZoneOffset.ofHours(9))
        .format(LORA_CLOCK_FORMAT)

// --- デモデータと疑似受信シミュレーション ------------------------------------
// 北アルプス・涸沢カール周辺を模したデモ座標。実際の遭難・通信を再現するものではない。

internal val LORA_SELF_POSITION = GeoPoint(36.2897, 137.6479)

internal data class LoraNodeProfile(
    val nodeId: String,
    val shortName: String,
    val position: GeoPoint,
    val rssiDbm: Int,
    val snrDb: Double,
    val batteryPercent: Int,
    val hopsAway: Int,
    val transmitEveryTicks: Int,
    val driftMeters: Double,
    val initialAgeSeconds: Long,
    val silentAfterTick: Int = Int.MAX_VALUE,
)

internal val LORA_DEMO_PROFILES: List<LoraNodeProfile> = listOf(
    LoraNodeProfile(
        nodeId = "!a1b2c3d4",
        shortName = "TARO",
        position = GeoPoint(36.2810, 137.6540),
        rssiDbm = -72,
        snrDb = 9.5,
        batteryPercent = 86,
        hopsAway = 0,
        transmitEveryTicks = 1,
        driftMeters = 18.0,
        initialAgeSeconds = 18L,
    ),
    LoraNodeProfile(
        nodeId = "!b2c3d4e5",
        shortName = "HANA",
        position = GeoPoint(36.2912, 137.6496),
        rssiDbm = -88,
        snrDb = 4.0,
        batteryPercent = 64,
        hopsAway = 1,
        transmitEveryTicks = 2,
        driftMeters = 12.0,
        initialAgeSeconds = 45L,
    ),
    LoraNodeProfile(
        nodeId = "!c3d4e5f6",
        shortName = "KENTA",
        position = GeoPoint(36.2890, 137.6180),
        rssiDbm = -118,
        snrDb = -9.5,
        batteryPercent = 38,
        hopsAway = 2,
        transmitEveryTicks = 3,
        driftMeters = 25.0,
        initialAgeSeconds = 170L,
    ),
    LoraNodeProfile(
        nodeId = "!d4e5f6a7",
        shortName = "MIKI",
        position = GeoPoint(36.2933, 137.6456),
        rssiDbm = -104,
        snrDb = -2.0,
        batteryPercent = 72,
        hopsAway = 1,
        transmitEveryTicks = 2,
        driftMeters = 15.0,
        initialAgeSeconds = 95L,
    ),
    LoraNodeProfile(
        nodeId = "!e5f6a7b8",
        shortName = "SORA",
        position = GeoPoint(36.2889, 137.6478),
        rssiDbm = -96,
        snrDb = 1.5,
        batteryPercent = 55,
        hopsAway = 0,
        transmitEveryTicks = 2,
        driftMeters = 10.0,
        initialAgeSeconds = 900L,
        silentAfterTick = 0,
    ),
    LoraNodeProfile(
        nodeId = "!f6a7b8c9",
        shortName = "YUI",
        position = GeoPoint(36.2861, 137.6358),
        rssiDbm = -110,
        snrDb = -6.0,
        batteryPercent = 21,
        hopsAway = 2,
        transmitEveryTicks = 3,
        driftMeters = 20.0,
        initialAgeSeconds = 40L,
        silentAfterTick = 6,
    ),
)

internal fun initialLoraNodes(
    nowEpochSeconds: Long = LORA_SIM_START_EPOCH_SECONDS,
): List<LoraNode> = buildList {
    add(
        LoraNode(
            nodeId = LORA_SELF_NODE_ID,
            shortName = "自分",
            position = LORA_SELF_POSITION,
            rssiDbm = null,
            snrDb = null,
            batteryPercent = 91,
            lastSeenEpochSeconds = nowEpochSeconds,
            hopsAway = 0,
        ),
    )
    LORA_DEMO_PROFILES.forEach { profile ->
        add(
            LoraNode(
                nodeId = profile.nodeId,
                shortName = profile.shortName,
                position = profile.position,
                rssiDbm = profile.rssiDbm,
                snrDb = profile.snrDb,
                batteryPercent = profile.batteryPercent,
                lastSeenEpochSeconds = nowEpochSeconds - profile.initialAgeSeconds,
                hopsAway = profile.hopsAway,
            ),
        )
    }
}.sortedBy { it.nodeId }

private fun loraPacketJitter(tick: Int, nodeId: String): Int =
    ((tick * 7 + nodeId.hashCode()) % 9 + 9) % 9 - 4

private fun driftedLoraPosition(profile: LoraNodeProfile, tick: Int): GeoPoint {
    if (profile.driftMeters <= 0.0) return profile.position
    val angle = tick * 0.4 + (profile.nodeId.hashCode() % 628) / 100.0
    val north = sin(angle) * profile.driftMeters
    val east = cos(angle) * profile.driftMeters
    val latitude = profile.position.latitude + north / 111_320.0
    val longitude = profile.position.longitude +
        east / (111_320.0 * cos(Math.toRadians(profile.position.latitude)))
    return GeoPoint(latitude, longitude)
}

// 1 tick 分の疑似受信。送信周期が来たノードだけ lastSeen を now へ進め、
// 電池を少しずつ減らし、座標を数十メートル揺らす。tick と now は呼び出し側が進める。
internal fun simulateLoraTick(
    profiles: List<LoraNodeProfile>,
    previousNodes: List<LoraNode>,
    tick: Int,
    nowEpochSeconds: Long,
    selfNodeId: String? = LORA_SELF_NODE_ID,
): List<LoraNode> {
    val previousById = previousNodes.associateBy { it.nodeId }
    val updatedById = previousById.toMutableMap()
    profiles.forEach { profile ->
        if (tick >= profile.silentAfterTick) return@forEach
        if (profile.transmitEveryTicks <= 0 || tick % profile.transmitEveryTicks != 0) {
            return@forEach
        }
        val previous = previousById[profile.nodeId]
        val jitter = loraPacketJitter(tick, profile.nodeId)
        val drain = if (tick > 0 && tick % 5 == 0) 1 else 0
        updatedById[profile.nodeId] = LoraNode(
            nodeId = profile.nodeId,
            shortName = previous?.shortName ?: profile.shortName,
            position = driftedLoraPosition(profile, tick),
            rssiDbm = profile.rssiDbm + jitter,
            snrDb = profile.snrDb + jitter / 4.0,
            batteryPercent = ((previous?.batteryPercent ?: profile.batteryPercent) - drain)
                .coerceAtLeast(1),
            lastSeenEpochSeconds = nowEpochSeconds,
            hopsAway = profile.hopsAway,
        )
    }
    // 自分（受信側）は常に生存している扱い。ここを更新しないと自分の表示だけが
    // 時間経過でロストしてしまう。
    selfNodeId?.let { id ->
        updatedById[id]?.let { self ->
            updatedById[id] = self.copy(lastSeenEpochSeconds = nowEpochSeconds)
        }
    }
    return updatedById.values.sortedBy { it.nodeId }
}
