package com.example.mapconductorprc.demos

import com.mapconductor.core.features.GeoPoint
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

// Issue #43 の ESP32 × BLE × ヒートマップ用の純粋ロジック。
// Compose / Android API に依存させず、BLE ペイロードの解析・センサー値の正規化・
// 疑似ストリーム・プロバイダ間カメラ引き継ぎを JVM テストで固定する。

// ---- BLE ペイロード仕様 ----------------------------------------------------

internal const val ESP32_BLE_MAGIC = 0xE5
internal const val ESP32_BLE_VERSION = 1

// magic(1) + version(1) + seq(1) + latE6(4) + lonE6(4) + tempX100(2) +
// humidityX100(2) + co2(2) + battery(1) = 18 bytes。
// 既定 MTU 23 の Notify ペイロード上限 20 bytes に収まる固定長フレーム。
internal const val ESP32_BLE_BINARY_SIZE = 18

internal enum class Esp32PayloadFormat(val label: String) {
    BINARY("バイナリ 18 byte"),
    JSON("JSON (UTF-8)"),
}

internal enum class Esp32SensorType(
    val label: String,
    val unit: String,
    val minValue: Double,
    val maxValue: Double,
    val description: String,
) {
    TEMPERATURE(
        label = "温度",
        unit = "°C",
        minValue = 0.0,
        maxValue = 40.0,
        description = "0〜40°C を 0〜1 に正規化。高温ほど濃く描画する。",
    ),
    HUMIDITY(
        label = "湿度",
        unit = "%",
        minValue = 0.0,
        maxValue = 100.0,
        description = "0〜100% を 0〜1 に正規化。乾燥・多湿の両端が濃くなる。",
    ),
    CO2(
        label = "CO2",
        unit = "ppm",
        minValue = 400.0,
        maxValue = 2000.0,
        description = "400〜2000ppm を 0〜1 に正規化。換気不足ほど濃く描画する。",
    ),
    ;

    fun valueOf(packet: Esp32SensorPacket): Double = when (this) {
        TEMPERATURE -> packet.temperatureCelsius
        HUMIDITY -> packet.humidityPercent
        CO2 -> packet.co2Ppm.toDouble()
    }
}

internal data class Esp32SensorPacket(
    val sequence: Int,
    val position: GeoPoint,
    val temperatureCelsius: Double,
    val humidityPercent: Double,
    val co2Ppm: Int,
    val batteryPercent: Int,
    val format: Esp32PayloadFormat,
    val payloadSize: Int,
)

internal sealed interface Esp32PacketParseResult {
    data class Parsed(val packet: Esp32SensorPacket) : Esp32PacketParseResult

    data class Rejected(val reason: String) : Esp32PacketParseResult
}

private const val ESP32_MIN_LATITUDE = -90.0
private const val ESP32_MAX_LATITUDE = 90.0
private const val ESP32_MIN_LONGITUDE = -180.0
private const val ESP32_MAX_LONGITUDE = 180.0
private const val ESP32_MIN_TEMPERATURE = -40.0
private const val ESP32_MAX_TEMPERATURE = 85.0
private const val ESP32_MIN_HUMIDITY = 0.0
private const val ESP32_MAX_HUMIDITY = 100.0
private const val ESP32_MIN_CO2 = 0
private const val ESP32_MAX_CO2 = 10_000

private val ESP32_JSON_FIELD_REGEX =
    Regex("\"([A-Za-z][A-Za-z0-9_]*)\"\\s*:\\s*(-?\\d+(?:\\.\\d+)?(?:[eE][+-]?\\d+)?)")

private val ESP32_JSON_SEQUENCE_KEYS = setOf("seq", "sequence")
private val ESP32_JSON_LATITUDE_KEYS = setOf("lat", "latitude")
private val ESP32_JSON_LONGITUDE_KEYS = setOf("lon", "lng", "longitude")
private val ESP32_JSON_TEMPERATURE_KEYS = setOf("t", "temp", "temperature")
private val ESP32_JSON_HUMIDITY_KEYS = setOf("h", "humi", "humidity")
private val ESP32_JSON_CO2_KEYS = setOf("co2", "co2_ppm")
private val ESP32_JSON_BATTERY_KEYS = setOf("bat", "battery")

internal fun parseEsp32Payload(payload: ByteArray): Esp32PacketParseResult {
    if (payload.isEmpty()) {
        return Esp32PacketParseResult.Rejected("空のペイロードです")
    }
    val firstMeaningful = payload.firstOrNull { byte ->
        val char = byte.toInt().toChar()
        !char.isWhitespace()
    } ?: return Esp32PacketParseResult.Rejected("空白だけのペイロードです")

    return if (firstMeaningful.toInt() == '{'.code) {
        parseEsp32Json(payload)
    } else {
        parseEsp32Binary(payload)
    }
}

private fun parseEsp32Binary(payload: ByteArray): Esp32PacketParseResult {
    if (payload.size < ESP32_BLE_BINARY_SIZE) {
        return Esp32PacketParseResult.Rejected(
            "バイナリ長が不足しています（${payload.size} < $ESP32_BLE_BINARY_SIZE byte）",
        )
    }
    val magic = payload[0].toInt() and 0xFF
    if (magic != ESP32_BLE_MAGIC) {
        return Esp32PacketParseResult.Rejected(
            "magic が一致しません（0x${magic.toString(16).uppercase()}）",
        )
    }
    val version = payload[1].toInt() and 0xFF
    if (version != ESP32_BLE_VERSION) {
        return Esp32PacketParseResult.Rejected("未対応のバージョンです（v$version）")
    }

    val buffer = ByteBuffer.wrap(payload).order(ByteOrder.LITTLE_ENDIAN)
    val sequence = buffer.get(2).toInt() and 0xFF
    val latitude = buffer.getInt(3) / 1_000_000.0
    val longitude = buffer.getInt(7) / 1_000_000.0
    val temperature = buffer.getShort(11) / 100.0
    val humidity = (buffer.getShort(13).toInt() and 0xFFFF) / 100.0
    val co2 = buffer.getShort(15).toInt() and 0xFFFF
    val battery = (buffer.get(17).toInt() and 0xFF).coerceAtMost(100)

    return validateEsp32Packet(
        sequence = sequence,
        latitude = latitude,
        longitude = longitude,
        temperature = temperature,
        humidity = humidity,
        co2 = co2,
        battery = battery,
        format = Esp32PayloadFormat.BINARY,
        payloadSize = payload.size,
    )
}

private fun parseEsp32Json(payload: ByteArray): Esp32PacketParseResult {
    val text = payload.toString(Charsets.UTF_8)
    val fields = ESP32_JSON_FIELD_REGEX.findAll(text).associate { match ->
        match.groupValues[1].lowercase() to match.groupValues[2].toDouble()
    }
    if (fields.isEmpty()) {
        return Esp32PacketParseResult.Rejected("JSON の数値フィールドを読み取れません")
    }

    fun firstValue(keys: Set<String>): Double? =
        keys.firstNotNullOfOrNull { key -> fields[key] }

    val latitude = firstValue(ESP32_JSON_LATITUDE_KEYS)
        ?: return Esp32PacketParseResult.Rejected("緯度 lat がありません")
    val longitude = firstValue(ESP32_JSON_LONGITUDE_KEYS)
        ?: return Esp32PacketParseResult.Rejected("経度 lon がありません")
    val temperature = firstValue(ESP32_JSON_TEMPERATURE_KEYS)
        ?: return Esp32PacketParseResult.Rejected("温度 t がありません")
    val humidity = firstValue(ESP32_JSON_HUMIDITY_KEYS)
        ?: return Esp32PacketParseResult.Rejected("湿度 h がありません")
    val co2 = firstValue(ESP32_JSON_CO2_KEYS)
        ?: return Esp32PacketParseResult.Rejected("CO2 がありません")

    return validateEsp32Packet(
        sequence = firstValue(ESP32_JSON_SEQUENCE_KEYS)?.roundToInt() ?: 0,
        latitude = latitude,
        longitude = longitude,
        temperature = temperature,
        humidity = humidity,
        co2 = co2.roundToInt(),
        battery = (firstValue(ESP32_JSON_BATTERY_KEYS)?.roundToInt() ?: 100).coerceAtMost(100),
        format = Esp32PayloadFormat.JSON,
        payloadSize = payload.size,
    )
}

private fun validateEsp32Packet(
    sequence: Int,
    latitude: Double,
    longitude: Double,
    temperature: Double,
    humidity: Double,
    co2: Int,
    battery: Int,
    format: Esp32PayloadFormat,
    payloadSize: Int,
): Esp32PacketParseResult {
    if (!latitude.isFinite() || latitude !in ESP32_MIN_LATITUDE..ESP32_MAX_LATITUDE) {
        return Esp32PacketParseResult.Rejected("緯度が範囲外です（$latitude）")
    }
    if (!longitude.isFinite() || longitude !in ESP32_MIN_LONGITUDE..ESP32_MAX_LONGITUDE) {
        return Esp32PacketParseResult.Rejected("経度が範囲外です（$longitude）")
    }
    if (!temperature.isFinite() || temperature !in ESP32_MIN_TEMPERATURE..ESP32_MAX_TEMPERATURE) {
        return Esp32PacketParseResult.Rejected("温度が範囲外です（$temperature°C）")
    }
    if (!humidity.isFinite() || humidity !in ESP32_MIN_HUMIDITY..ESP32_MAX_HUMIDITY) {
        return Esp32PacketParseResult.Rejected("湿度が範囲外です（$humidity%）")
    }
    if (co2 !in ESP32_MIN_CO2..ESP32_MAX_CO2) {
        return Esp32PacketParseResult.Rejected("CO2 が範囲外です（$co2 ppm）")
    }

    return Esp32PacketParseResult.Parsed(
        Esp32SensorPacket(
            sequence = sequence,
            position = GeoPoint(latitude, longitude),
            temperatureCelsius = temperature,
            humidityPercent = humidity,
            co2Ppm = co2,
            batteryPercent = battery.coerceIn(0, 100),
            format = format,
            payloadSize = payloadSize,
        ),
    )
}

// ---- 送信側（デモ・テスト用エンコーダ） -------------------------------------

internal fun encodeEsp32Binary(packet: Esp32SensorPacket): ByteArray {
    val buffer = ByteBuffer.allocate(ESP32_BLE_BINARY_SIZE).order(ByteOrder.LITTLE_ENDIAN)
    buffer.put(ESP32_BLE_MAGIC.toByte())
    buffer.put(ESP32_BLE_VERSION.toByte())
    buffer.put((packet.sequence and 0xFF).toByte())
    buffer.putInt((packet.position.latitude * 1_000_000.0).roundToInt())
    buffer.putInt((packet.position.longitude * 1_000_000.0).roundToInt())
    buffer.putShort((packet.temperatureCelsius * 100.0).roundToInt().toShort())
    buffer.putShort((packet.humidityPercent * 100.0).roundToInt().toShort())
    buffer.putShort(packet.co2Ppm.toShort())
    buffer.put(packet.batteryPercent.coerceIn(0, 100).toByte())
    return buffer.array()
}

internal fun encodeEsp32Json(packet: Esp32SensorPacket): ByteArray {
    val json = String.format(
        Locale.US,
        "{\"seq\":%d,\"lat\":%.6f,\"lon\":%.6f,\"t\":%.2f,\"h\":%.2f,\"co2\":%d,\"bat\":%d}",
        packet.sequence and 0xFF,
        packet.position.latitude,
        packet.position.longitude,
        packet.temperatureCelsius,
        packet.humidityPercent,
        packet.co2Ppm,
        packet.batteryPercent,
    )
    return json.toByteArray(Charsets.UTF_8)
}

internal fun esp32PayloadHex(payload: ByteArray): String =
    payload.joinToString(separator = " ") { String.format(Locale.US, "%02X", it.toInt() and 0xFF) }

// ---- 重み正規化 -------------------------------------------------------------

// 重み 0 以下はヒートマップ側で描画対象外になるため、下限を切らない。
internal const val ESP32_MIN_HEATMAP_WEIGHT = 0.08

internal fun esp32NormalizedValue(packet: Esp32SensorPacket, sensor: Esp32SensorType): Double {
    val value = sensor.valueOf(packet)
    val span = sensor.maxValue - sensor.minValue
    if (span <= 0.0) return 0.0
    return ((value - sensor.minValue) / span).coerceIn(0.0, 1.0)
}

internal fun esp32HeatmapWeight(packet: Esp32SensorPacket, sensor: Esp32SensorType): Double =
    ESP32_MIN_HEATMAP_WEIGHT +
        (1.0 - ESP32_MIN_HEATMAP_WEIGHT) * esp32NormalizedValue(packet, sensor)

internal fun formatEsp32SensorValue(packet: Esp32SensorPacket, sensor: Esp32SensorType): String =
    when (sensor) {
        Esp32SensorType.TEMPERATURE -> String.format(Locale.US, "%.1f °C", packet.temperatureCelsius)
        Esp32SensorType.HUMIDITY -> String.format(Locale.US, "%.1f %%", packet.humidityPercent)
        Esp32SensorType.CO2 -> String.format(Locale.US, "%d ppm", packet.co2Ppm)
    }

internal fun formatEsp32PayloadSummary(packet: Esp32SensorPacket): String = String.format(
    Locale.US,
    "#%d / %.6f, %.6f / %.1f°C / %.1f%% / %dppm / 電池 %d%%",
    packet.sequence,
    packet.position.latitude,
    packet.position.longitude,
    packet.temperatureCelsius,
    packet.humidityPercent,
    packet.co2Ppm,
    packet.batteryPercent,
)

// ---- 疑似 BLE ストリーム ----------------------------------------------------

internal const val ESP32_STREAM_INTERVAL_MS = 400L
internal const val ESP32_HISTORY_LIMIT = 240

// 東京駅 → 丸の内 → 有楽町 → 銀座 → 築地 → 月島 を往復する想定のデモ経路。
internal val ESP32_DEMO_ROUTE: List<GeoPoint> = listOf(
    GeoPoint(35.6812, 139.7671),
    GeoPoint(35.6785, 139.7645),
    GeoPoint(35.6745, 139.7625),
    GeoPoint(35.6717, 139.7649),
    GeoPoint(35.6690, 139.7698),
    GeoPoint(35.6655, 139.7745),
)

private const val ESP32_SAMPLES_PER_LEG = 10

internal fun esp32RoutePosition(index: Int): GeoPoint {
    if (index <= 0) return ESP32_DEMO_ROUTE.first()
    val legCount = ESP32_DEMO_ROUTE.size - 1
    val cycle = legCount * 2
    val step = index / ESP32_SAMPLES_PER_LEG
    val phase = step % cycle
    val forward = phase < legCount
    val legIndex = if (forward) phase else cycle - phase - 1
    val rawFraction = (index % ESP32_SAMPLES_PER_LEG) / ESP32_SAMPLES_PER_LEG.toDouble()
    // 折り返しでは端点に到達してから逆向きに進む。
    val fraction = if (forward) rawFraction else 1.0 - rawFraction
    val from = ESP32_DEMO_ROUTE[legIndex]
    val to = ESP32_DEMO_ROUTE[legIndex + 1]
    return GeoPoint(
        latitude = from.latitude + (to.latitude - from.latitude) * fraction,
        longitude = from.longitude + (to.longitude - from.longitude) * fraction,
    )
}

internal class Esp32SimulatedStream(
    seed: Long = 43L,
    startSequence: Int = 1,
) {
    private val random = Random(seed)
    private var index = 0
    private var sequence = startSequence and 0xFF

    fun next(): Esp32SensorPacket {
        val phase = index * 0.23
        val temperature = (24.0 + 6.0 * sin(phase) + (random.nextDouble() - 0.5) * 0.8)
            .coerceIn(Esp32SensorType.TEMPERATURE.minValue, Esp32SensorType.TEMPERATURE.maxValue)
        val humidity = (55.0 + 18.0 * sin(phase * 0.7 + 1.2) + (random.nextDouble() - 0.5) * 3.0)
            .coerceIn(Esp32SensorType.HUMIDITY.minValue, Esp32SensorType.HUMIDITY.maxValue)
        val co2 = (700.0 + 600.0 * ((sin(phase * 0.5) + 1.0) / 2.0) + (random.nextDouble() - 0.5) * 60.0)
            .coerceIn(Esp32SensorType.CO2.minValue, Esp32SensorType.CO2.maxValue)
        val battery = (98 - index / 25).coerceAtLeast(20)

        val packet = Esp32SensorPacket(
            sequence = sequence,
            position = esp32RoutePosition(index),
            temperatureCelsius = (temperature * 100.0).roundToInt() / 100.0,
            humidityPercent = (humidity * 100.0).roundToInt() / 100.0,
            co2Ppm = co2.roundToInt(),
            batteryPercent = battery,
            format = Esp32PayloadFormat.BINARY,
            payloadSize = ESP32_BLE_BINARY_SIZE,
        )
        index += 1
        sequence = (sequence + 1) and 0xFF
        return packet
    }

    fun prefill(count: Int): List<Esp32SensorPacket> =
        if (count <= 0) emptyList() else List(count) { next() }
}

internal fun appendEsp32Sample(
    history: List<Esp32SensorPacket>,
    packet: Esp32SensorPacket,
    limit: Int = ESP32_HISTORY_LIMIT,
): List<Esp32SensorPacket> {
    if (limit <= 0) return emptyList()
    val combined = history + packet
    return if (combined.size <= limit) combined else combined.takeLast(limit)
}

// ---- プロバイダ切替とカメラ引き継ぎ -----------------------------------------

internal enum class Esp32MapProvider(
    val label: String,
    val maxZoom: Double,
    val maxTilt: Double,
) {
    MAPLIBRE("MapLibre", maxZoom = 22.0, maxTilt = 60.0),
    OPEN_MOBILE_MAPS("Open Mobile Maps", maxZoom = 21.0, maxTilt = 0.0),
    ;

    val other: Esp32MapProvider
        get() = if (this == MAPLIBRE) OPEN_MOBILE_MAPS else MAPLIBRE
}

internal data class Esp32CameraSnapshot(
    val latitude: Double,
    val longitude: Double,
    val zoom: Double,
    val tilt: Double,
    val bearing: Double,
)

internal data class Esp32CameraHandoff(
    val from: Esp32MapProvider,
    val to: Esp32MapProvider,
    val before: Esp32CameraSnapshot,
    val after: Esp32CameraSnapshot,
    val adjustments: List<String>,
) {
    val isLossless: Boolean
        get() = adjustments.isEmpty()

    val summary: String
        get() = if (isLossless) {
            "カメラをそのまま引き継ぎました。"
        } else {
            adjustments.joinToString(separator = " / ")
        }
}

internal fun esp32NormalizeBearing(bearing: Double): Double {
    if (!bearing.isFinite()) return 0.0
    val modulo = bearing % 360.0
    return if (modulo < 0.0) modulo + 360.0 else modulo
}

internal fun esp32NormalizeLongitude(longitude: Double): Double {
    if (!longitude.isFinite()) return 0.0
    val modulo = longitude % 360.0
    return when {
        modulo > 180.0 -> modulo - 360.0
        modulo < -180.0 -> modulo + 360.0
        else -> modulo
    }
}

internal fun esp32CameraHandoff(
    from: Esp32MapProvider,
    to: Esp32MapProvider,
    camera: Esp32CameraSnapshot,
): Esp32CameraHandoff {
    val latitude = if (camera.latitude.isFinite()) {
        camera.latitude.coerceIn(-85.0, 85.0)
    } else {
        0.0
    }
    val longitude = esp32NormalizeLongitude(camera.longitude)
    val zoom = if (camera.zoom.isFinite()) {
        camera.zoom.coerceIn(0.0, to.maxZoom)
    } else {
        0.0
    }
    val tilt = if (camera.tilt.isFinite()) {
        camera.tilt.coerceIn(0.0, to.maxTilt)
    } else {
        0.0
    }
    val bearing = esp32NormalizeBearing(camera.bearing)

    val after = Esp32CameraSnapshot(
        latitude = latitude,
        longitude = longitude,
        zoom = zoom,
        tilt = tilt,
        bearing = bearing,
    )

    val adjustments = buildList {
        if (latitude != camera.latitude) add("緯度を ${formatEsp32Coordinate(latitude)} に補正")
        if (longitude != camera.longitude) add("経度を ${formatEsp32Coordinate(longitude)} に補正")
        if (zoom != camera.zoom) add("ズームを ${formatEsp32Zoom(zoom)} に補正")
        if (tilt != camera.tilt) add("チルトを ${formatEsp32Zoom(tilt)} に補正")
        if (bearing != camera.bearing) add("方位を 0〜360° に補正")
    }

    return Esp32CameraHandoff(
        from = from,
        to = to,
        before = camera,
        after = after,
        adjustments = adjustments,
    )
}

internal fun formatEsp32Coordinate(value: Double): String =
    String.format(Locale.US, "%.5f", value)

internal fun formatEsp32Zoom(value: Double): String =
    String.format(Locale.US, "%.1f", value)
