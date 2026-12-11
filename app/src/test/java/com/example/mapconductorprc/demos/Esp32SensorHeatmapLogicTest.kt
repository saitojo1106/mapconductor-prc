package com.example.mapconductorprc.demos

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class Esp32SensorHeatmapLogicTest {

    private fun packet(
        sequence: Int = 7,
        latitude: Double = 35.6812,
        longitude: Double = 139.7671,
        temperature: Double = 26.4,
        humidity: Double = 58.2,
        co2: Int = 820,
        battery: Int = 87,
    ): Esp32SensorPacket = Esp32SensorPacket(
        sequence = sequence,
        position = com.mapconductor.core.features.GeoPoint(latitude, longitude),
        temperatureCelsius = temperature,
        humidityPercent = humidity,
        co2Ppm = co2,
        batteryPercent = battery,
        format = Esp32PayloadFormat.BINARY,
        payloadSize = ESP32_BLE_BINARY_SIZE,
    )

    private fun parsed(payload: ByteArray): Esp32SensorPacket {
        val result = parseEsp32Payload(payload)
        assertTrue("parse failed: $result", result is Esp32PacketParseResult.Parsed)
        return (result as Esp32PacketParseResult.Parsed).packet
    }

    private fun binaryFrame(
        magic: Int = ESP32_BLE_MAGIC,
        version: Int = ESP32_BLE_VERSION,
        sequence: Int = 3,
        latitudeE6: Int = 35_681_200,
        longitudeE6: Int = 139_767_100,
        temperatureX100: Int = 2_640,
        humidityX100: Int = 5_820,
        co2: Int = 820,
        battery: Int = 87,
    ): ByteArray {
        val buffer = ByteBuffer.allocate(ESP32_BLE_BINARY_SIZE).order(ByteOrder.LITTLE_ENDIAN)
        buffer.put(magic.toByte())
        buffer.put(version.toByte())
        buffer.put(sequence.toByte())
        buffer.putInt(latitudeE6)
        buffer.putInt(longitudeE6)
        buffer.putShort(temperatureX100.toShort())
        buffer.putShort(humidityX100.toShort())
        buffer.putShort(co2.toShort())
        buffer.put(battery.toByte())
        return buffer.array()
    }

    private fun rejectionReason(payload: ByteArray): String {
        val result = parseEsp32Payload(payload)
        assertTrue("expected rejection: $result", result is Esp32PacketParseResult.Rejected)
        return (result as Esp32PacketParseResult.Rejected).reason
    }

    // ---- バイナリパーサ ----

    @Test
    fun binaryFrameIsEighteenBytes() {
        assertEquals(18, encodeEsp32Binary(packet()).size)
    }

    @Test
    fun binaryRoundTripPreservesFields() {
        val source = packet(sequence = 42, temperature = -3.25, humidity = 99.99, co2 = 1234, battery = 61)

        val result = parsed(encodeEsp32Binary(source))

        assertEquals(42, result.sequence)
        assertEquals(35.6812, result.position.latitude, 1e-6)
        assertEquals(139.7671, result.position.longitude, 1e-6)
        assertEquals(-3.25, result.temperatureCelsius, 1e-9)
        assertEquals(99.99, result.humidityPercent, 1e-9)
        assertEquals(1234, result.co2Ppm)
        assertEquals(61, result.batteryPercent)
        assertEquals(Esp32PayloadFormat.BINARY, result.format)
    }

    @Test
    fun binaryAcceptsTrailingBytesForFutureExtension() {
        val payload = encodeEsp32Binary(packet()) + byteArrayOf(0x00, 0x00)

        val result = parsed(payload)

        assertEquals(20, result.payloadSize)
        assertEquals(26.4, result.temperatureCelsius, 1e-9)
    }

    @Test
    fun binaryRejectsTooShortPayload() {
        val reason = rejectionReason(encodeEsp32Binary(packet()).copyOf(10))
        assertTrue(reason.contains("バイナリ長"))
    }

    @Test
    fun binaryRejectsWrongMagic() {
        val reason = rejectionReason(binaryFrame(magic = 0x00))
        assertTrue(reason.contains("magic"))
    }

    @Test
    fun binaryRejectsUnsupportedVersion() {
        val reason = rejectionReason(binaryFrame(version = 9))
        assertTrue(reason.contains("バージョン"))
    }

    @Test
    fun binaryRejectsOutOfRangeLatitude() {
        val reason = rejectionReason(binaryFrame(latitudeE6 = 100_000_000))
        assertTrue(reason.contains("緯度"))
    }

    @Test
    fun binaryRejectsOutOfRangeHumidity() {
        val reason = rejectionReason(binaryFrame(humidityX100 = 15_000))
        assertTrue(reason.contains("湿度"))
    }

    @Test
    fun binaryRejectsOutOfRangeCo2() {
        val reason = rejectionReason(binaryFrame(co2 = 20_000))
        assertTrue(reason.contains("CO2"))
    }

    @Test
    fun binaryClampsBatteryAboveHundred() {
        val result = parsed(binaryFrame(battery = 250))
        assertEquals(100, result.batteryPercent)
    }

    // ---- JSON パーサ ----

    @Test
    fun jsonRoundTripPreservesFields() {
        val source = packet(sequence = 11, temperature = 31.5, humidity = 44.25, co2 = 1450, battery = 55)

        val result = parsed(encodeEsp32Json(source))

        assertEquals(11, result.sequence)
        assertEquals(31.5, result.temperatureCelsius, 1e-9)
        assertEquals(44.25, result.humidityPercent, 1e-9)
        assertEquals(1450, result.co2Ppm)
        assertEquals(55, result.batteryPercent)
        assertEquals(Esp32PayloadFormat.JSON, result.format)
        assertTrue(result.payloadSize > ESP32_BLE_BINARY_SIZE)
    }

    @Test
    fun jsonAcceptsLongFieldAliases() {
        val json = """
            {"sequence": 12, "latitude": 35.6700, "longitude": 139.7700,
             "temperature": 22.75, "humidity": 61.5, "co2_ppm": 900, "battery": 72}
        """.trimIndent()

        val result = parsed(json.toByteArray())

        assertEquals(12, result.sequence)
        assertEquals(35.67, result.position.latitude, 1e-9)
        assertEquals(22.75, result.temperatureCelsius, 1e-9)
        assertEquals(72, result.batteryPercent)
    }

    @Test
    fun jsonDefaultsSequenceAndBatteryWhenOmitted() {
        val json = """{"lat":35.68,"lon":139.76,"t":25.0,"h":50.0,"co2":700}"""

        val result = parsed(json.toByteArray())

        assertEquals(0, result.sequence)
        assertEquals(100, result.batteryPercent)
    }

    @Test
    fun jsonRejectsMissingCo2() {
        val json = """{"seq":1,"lat":35.68,"lon":139.76,"t":25.0,"h":50.0}"""
        assertTrue(rejectionReason(json.toByteArray()).contains("CO2"))
    }

    @Test
    fun jsonRejectsWhenNoNumericFieldsExist() {
        assertTrue(rejectionReason("{broken}".toByteArray()).contains("JSON"))
    }

    @Test
    fun emptyPayloadIsRejected() {
        assertTrue(rejectionReason(ByteArray(0)).contains("空"))
    }

    @Test
    fun whitespaceOnlyPayloadIsRejected() {
        assertTrue(rejectionReason("  \n\t".toByteArray()).contains("空白"))
    }

    // ---- 正規化と重み ----

    @Test
    fun temperatureNormalizationClampsToUnitRange() {
        assertEquals(0.0, esp32NormalizedValue(packet(temperature = -5.0), Esp32SensorType.TEMPERATURE), 1e-9)
        assertEquals(0.5, esp32NormalizedValue(packet(temperature = 20.0), Esp32SensorType.TEMPERATURE), 1e-9)
        assertEquals(1.0, esp32NormalizedValue(packet(temperature = 50.0), Esp32SensorType.TEMPERATURE), 1e-9)
    }

    @Test
    fun humidityNormalizationUsesPercentRange() {
        assertEquals(0.0, esp32NormalizedValue(packet(humidity = 0.0), Esp32SensorType.HUMIDITY), 1e-9)
        assertEquals(0.25, esp32NormalizedValue(packet(humidity = 25.0), Esp32SensorType.HUMIDITY), 1e-9)
        assertEquals(1.0, esp32NormalizedValue(packet(humidity = 120.0), Esp32SensorType.HUMIDITY), 1e-9)
    }

    @Test
    fun co2NormalizationUsesFourHundredToTwoThousandPpm() {
        assertEquals(0.0, esp32NormalizedValue(packet(co2 = 400), Esp32SensorType.CO2), 1e-9)
        assertEquals(0.5, esp32NormalizedValue(packet(co2 = 1200), Esp32SensorType.CO2), 1e-9)
        assertEquals(1.0, esp32NormalizedValue(packet(co2 = 5000), Esp32SensorType.CO2), 1e-9)
    }

    @Test
    fun heatmapWeightNeverDropsToZero() {
        val cold = esp32HeatmapWeight(packet(temperature = -20.0), Esp32SensorType.TEMPERATURE)
        val hot = esp32HeatmapWeight(packet(temperature = 60.0), Esp32SensorType.TEMPERATURE)

        assertEquals(ESP32_MIN_HEATMAP_WEIGHT, cold, 1e-9)
        assertEquals(1.0, hot, 1e-9)
    }

    @Test
    fun heatmapWeightIsMonotonicForEachSensor() {
        val samples = listOf(500, 800, 1200, 1800, 2500)
        val weights = samples.map { esp32HeatmapWeight(packet(co2 = it), Esp32SensorType.CO2) }

        weights.zipWithNext().forEach { (low, high) ->
            assertTrue("weights must be non-decreasing: $weights", high >= low)
        }
    }

    @Test
    fun weightUsesSelectedSensorOnly() {
        val sample = packet(temperature = 40.0, humidity = 0.0, co2 = 400)

        assertEquals(1.0, esp32HeatmapWeight(sample, Esp32SensorType.TEMPERATURE), 1e-9)
        assertEquals(ESP32_MIN_HEATMAP_WEIGHT, esp32HeatmapWeight(sample, Esp32SensorType.HUMIDITY), 1e-9)
        assertEquals(ESP32_MIN_HEATMAP_WEIGHT, esp32HeatmapWeight(sample, Esp32SensorType.CO2), 1e-9)
    }

    @Test
    fun sensorValueOfReadsMatchingField() {
        val sample = packet(temperature = 21.5, humidity = 63.5, co2 = 999)

        assertEquals(21.5, Esp32SensorType.TEMPERATURE.valueOf(sample), 1e-9)
        assertEquals(63.5, Esp32SensorType.HUMIDITY.valueOf(sample), 1e-9)
        assertEquals(999.0, Esp32SensorType.CO2.valueOf(sample), 1e-9)
    }

    @Test
    fun formattedValuesIncludeUnits() {
        val sample = packet(temperature = 21.5, humidity = 63.5, co2 = 999)

        assertEquals("21.5 °C", formatEsp32SensorValue(sample, Esp32SensorType.TEMPERATURE))
        assertEquals("63.5 %", formatEsp32SensorValue(sample, Esp32SensorType.HUMIDITY))
        assertEquals("999 ppm", formatEsp32SensorValue(sample, Esp32SensorType.CO2))
    }

    @Test
    fun payloadSummaryShowsCoreReadings() {
        val summary = formatEsp32PayloadSummary(packet(sequence = 5, co2 = 777))
        assertTrue(summary.contains("#5"))
        assertTrue(summary.contains("777ppm"))
    }

    @Test
    fun payloadHexIsUppercaseAndSpaced() {
        val hex = esp32PayloadHex(byteArrayOf(0xE5.toByte(), 0x01, 0x0A))
        assertEquals("E5 01 0A", hex)
    }

    // ---- 疑似ストリーム ----

    @Test
    fun sameSeedProducesSameStream() {
        val first = Esp32SimulatedStream(seed = 7L)
        val second = Esp32SimulatedStream(seed = 7L)

        repeat(5) {
            val a = first.next()
            val b = second.next()
            assertEquals(a.sequence, b.sequence)
            assertEquals(a.position.latitude, b.position.latitude, 0.0)
            assertEquals(a.position.longitude, b.position.longitude, 0.0)
            assertEquals(a.temperatureCelsius, b.temperatureCelsius, 0.0)
            assertEquals(a.humidityPercent, b.humidityPercent, 0.0)
            assertEquals(a.co2Ppm, b.co2Ppm)
        }
    }

    @Test
    fun streamSequenceWrapsAtByteBoundary() {
        val stream = Esp32SimulatedStream(seed = 1L, startSequence = 255)

        assertEquals(255, stream.next().sequence)
        assertEquals(0, stream.next().sequence)
        assertEquals(1, stream.next().sequence)
    }

    @Test
    fun streamPositionsStayNearDemoRoute() {
        val stream = Esp32SimulatedStream(seed = 11L)
        val latitudes = ESP32_DEMO_ROUTE.map { it.latitude }
        val longitudes = ESP32_DEMO_ROUTE.map { it.longitude }

        repeat(200) {
            val position = stream.next().position
            assertTrue(position.latitude in latitudes.min()..latitudes.max())
            assertTrue(position.longitude in longitudes.min()..longitudes.max())
        }
    }

    @Test
    fun streamValuesStayInsideSensorRanges() {
        val stream = Esp32SimulatedStream(seed = 12L)

        repeat(200) {
            val sample = stream.next()
            Esp32SensorType.entries.forEach { sensor ->
                val normalized = esp32NormalizedValue(sample, sensor)
                assertTrue("$sensor out of range: $normalized", normalized in 0.0..1.0)
            }
            assertTrue(sample.batteryPercent in 20..100)
        }
    }

    @Test
    fun prefillReturnsRequestedCountAndAdvancesStream() {
        val stream = Esp32SimulatedStream(seed = 13L)

        assertEquals(0, stream.prefill(0).size)
        assertEquals(4, stream.prefill(4).size)
        assertEquals(5, stream.next().sequence)
    }

    @Test
    fun routePositionStartsAtTokyoStationAndPingPongs() {
        val start = esp32RoutePosition(0)
        assertEquals(ESP32_DEMO_ROUTE.first().latitude, start.latitude, 1e-9)
        assertEquals(ESP32_DEMO_ROUTE.first().longitude, start.longitude, 1e-9)

        val turnaround = esp32RoutePosition(50)
        assertEquals(ESP32_DEMO_ROUTE.last().latitude, turnaround.latitude, 1e-9)
        assertEquals(ESP32_DEMO_ROUTE.last().longitude, turnaround.longitude, 1e-9)

        // 折り返しの前後で端点から離れず、逆向きに戻り始める。
        val before = esp32RoutePosition(49)
        val after = esp32RoutePosition(51)
        assertTrue(before.latitude > turnaround.latitude)
        assertTrue(after.latitude > turnaround.latitude)
        assertTrue(turnaround.latitude - before.latitude < 0.001)
        assertTrue(turnaround.latitude - after.latitude < 0.001)
    }

    @Test
    fun historyIsTrimmedToLimit() {
        val history = (1..5).map { packet(sequence = it) }

        val appended = appendEsp32Sample(history, packet(sequence = 6), limit = 3)

        assertEquals(3, appended.size)
        assertEquals(listOf(4, 5, 6), appended.map { it.sequence })
    }

    @Test
    fun historyAcceptsNonPositiveLimitAsEmpty() {
        assertTrue(appendEsp32Sample(emptyList(), packet(), limit = 0).isEmpty())
        assertTrue(appendEsp32Sample(emptyList(), packet(), limit = -1).isEmpty())
    }

    @Test
    fun historyKeepsInsertionOrderBelowLimit() {
        val appended = appendEsp32Sample(emptyList(), packet(sequence = 1), limit = 10) +
            packet(sequence = 2)

        assertEquals(listOf(1, 2), appended.map { it.sequence })
    }

    // ---- カメラ引き継ぎ ----

    @Test
    fun cameraHandoffWithinLimitsIsLossless() {
        val camera = Esp32CameraSnapshot(35.6812, 139.7671, zoom = 13.5, tilt = 0.0, bearing = 45.0)

        val handoff = esp32CameraHandoff(
            from = Esp32MapProvider.MAPLIBRE,
            to = Esp32MapProvider.OPEN_MOBILE_MAPS,
            camera = camera,
        )

        assertTrue(handoff.isLossless)
        assertEquals(camera, handoff.after)
        assertEquals("カメラをそのまま引き継ぎました。", handoff.summary)
    }

    @Test
    fun cameraHandoffClampsZoomAndTiltForOpenMobileMaps() {
        val camera = Esp32CameraSnapshot(35.6812, 139.7671, zoom = 23.0, tilt = 45.0, bearing = 10.0)

        val handoff = esp32CameraHandoff(
            from = Esp32MapProvider.MAPLIBRE,
            to = Esp32MapProvider.OPEN_MOBILE_MAPS,
            camera = camera,
        )

        assertFalse(handoff.isLossless)
        assertEquals(21.0, handoff.after.zoom, 1e-9)
        assertEquals(0.0, handoff.after.tilt, 1e-9)
        assertTrue(handoff.summary.contains("ズーム"))
        assertTrue(handoff.summary.contains("チルト"))
    }

    @Test
    fun cameraHandoffNormalizesNegativeBearing() {
        val handoff = esp32CameraHandoff(
            from = Esp32MapProvider.OPEN_MOBILE_MAPS,
            to = Esp32MapProvider.MAPLIBRE,
            camera = Esp32CameraSnapshot(35.0, 139.0, 10.0, 0.0, -30.0),
        )

        assertEquals(330.0, handoff.after.bearing, 1e-9)
        assertTrue(handoff.summary.contains("方位"))
    }

    @Test
    fun cameraHandoffNormalizesLongitudeIntoMinus180To180() {
        val handoff = esp32CameraHandoff(
            from = Esp32MapProvider.MAPLIBRE,
            to = Esp32MapProvider.MAPLIBRE,
            camera = Esp32CameraSnapshot(35.0, 190.0, 10.0, 0.0, 0.0),
        )

        assertEquals(-170.0, handoff.after.longitude, 1e-9)
        assertTrue(handoff.summary.contains("経度"))
        assertEquals(180.0, esp32NormalizeLongitude(180.0), 1e-9)
        assertEquals(-180.0, esp32NormalizeLongitude(-180.0), 1e-9)
        assertEquals(170.0, esp32NormalizeLongitude(-190.0), 1e-9)
        assertEquals(0.0, esp32NormalizeLongitude(0.0), 1e-9)
    }

    @Test
    fun cameraHandoffReplacesNonFiniteValues() {
        val handoff = esp32CameraHandoff(
            from = Esp32MapProvider.MAPLIBRE,
            to = Esp32MapProvider.MAPLIBRE,
            camera = Esp32CameraSnapshot(Double.NaN, Double.NaN, Double.NaN, Double.NaN, Double.NaN),
        )

        assertEquals(0.0, handoff.after.latitude, 1e-9)
        assertEquals(0.0, handoff.after.longitude, 1e-9)
        assertEquals(0.0, handoff.after.zoom, 1e-9)
        assertEquals(0.0, handoff.after.tilt, 1e-9)
        assertEquals(0.0, handoff.after.bearing, 1e-9)
    }

    @Test
    fun cameraHandoffClampsLatitudeToMercatorLimit() {
        val handoff = esp32CameraHandoff(
            from = Esp32MapProvider.MAPLIBRE,
            to = Esp32MapProvider.MAPLIBRE,
            camera = Esp32CameraSnapshot(89.0, 139.0, 10.0, 0.0, 0.0),
        )

        assertEquals(85.0, handoff.after.latitude, 1e-9)
        assertTrue(handoff.summary.contains("緯度"))
    }

    @Test
    fun coordinateAndZoomFormattersUseStablePrecision() {
        assertEquals("35.68123", formatEsp32Coordinate(35.68123456))
        assertEquals("13.5", formatEsp32Zoom(13.46))
    }
}
