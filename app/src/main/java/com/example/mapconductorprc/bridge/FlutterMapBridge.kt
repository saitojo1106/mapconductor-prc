package com.example.mapconductorprc.bridge

// Issue #33: Dart (Flutter) <-> Android (MapConductor) のプロトコルと状態ブリッジ。
// Flutter エンジンには依存せず、MethodChannel の StandardMessageCodec が運ぶ
// Map<String, Any?> 表現と JSON 文字列の相互変換、およびブリッジ状態の遷移だけを
// Android 標準ライブラリのみで実装する。PlatformView / MethodChannel への配線は
// 記事 (article/issue-33-flutter-platformview.md) のグルーコードが担当する。

internal class BridgeProtocolException(message: String) : IllegalArgumentException(message)

// イベントキューは画面側が毎フレーム drain する想定。消費が止まっても
// 無限に伸びないよう上限を設ける。
internal const val BRIDGE_MAX_PENDING_EVENTS = 64

internal enum class BridgeProvider(val wireName: String) {
    MAPLIBRE("maplibre"),
    OPEN_MOBILE_MAPS("openMobileMaps"),
    ;

    companion object {
        fun fromWireName(wireName: String): BridgeProvider =
            entries.firstOrNull { it.wireName == wireName }
                ?: throw BridgeProtocolException("Unknown provider: $wireName")
    }
}

internal data class BridgeCameraPosition(
    val latitude: Double,
    val longitude: Double,
    val zoom: Double,
    val bearing: Double = 0.0,
    val tilt: Double = 0.0,
)

internal data class BridgeMarker(
    val id: String,
    val latitude: Double,
    val longitude: Double,
    val title: String? = null,
)

internal data class BridgeMoveCamera(
    val latitude: Double,
    val longitude: Double,
    val zoom: Double? = null,
    val bearing: Double? = null,
    val tilt: Double? = null,
    val durationMillis: Long? = null,
)

internal data class BridgeSnapshot(
    val provider: BridgeProvider,
    val camera: BridgeCameraPosition,
    val markers: List<BridgeMarker>,
    val selectedMarkerId: String?,
)

internal sealed interface BridgeCommand {
    data class MoveCamera(val move: BridgeMoveCamera) : BridgeCommand
    data class SetMarkers(val markers: List<BridgeMarker>) : BridgeCommand
    data class SwitchProvider(val provider: BridgeProvider) : BridgeCommand
}

internal sealed interface BridgeEvent {
    data class MarkerClick(
        val markerId: String,
        val latitude: Double,
        val longitude: Double,
    ) : BridgeEvent

    data class CameraIdle(val camera: BridgeCameraPosition) : BridgeEvent
}

internal object FlutterMapBridgeProtocol {

    const val METHOD_MOVE_CAMERA = "moveCamera"
    const val METHOD_SET_MARKERS = "setMarkers"
    const val METHOD_SWITCH_PROVIDER = "switchProvider"
    const val EVENT_MARKER_CLICK = "onMarkerClick"
    const val EVENT_CAMERA_IDLE = "onCameraIdle"

    const val MAX_ZOOM = 22.0

    fun commandToMethodChannelArgs(command: BridgeCommand): Map<String, Any?> = when (command) {
        is BridgeCommand.MoveCamera -> {
            val move = command.move
            mutableMapOf<String, Any?>(
                "latitude" to move.latitude,
                "longitude" to move.longitude,
            ).apply {
                move.zoom?.let { put("zoom", it) }
                move.bearing?.let { put("bearing", it) }
                move.tilt?.let { put("tilt", it) }
                move.durationMillis?.let { put("durationMillis", it) }
            }
        }
        is BridgeCommand.SetMarkers -> mapOf(
            "markers" to command.markers.map { marker ->
                mutableMapOf<String, Any?>(
                    "id" to marker.id,
                    "latitude" to marker.latitude,
                    "longitude" to marker.longitude,
                ).apply { marker.title?.let { put("title", it) } }
            },
        )
        is BridgeCommand.SwitchProvider -> mapOf("provider" to command.provider.wireName)
    }

    fun commandFromMethodChannel(
        method: String,
        arguments: Map<*, *>?,
    ): BridgeCommand = when (method) {
        METHOD_MOVE_CAMERA -> BridgeCommand.MoveCamera(parseMoveCamera(arguments))
        METHOD_SET_MARKERS -> BridgeCommand.SetMarkers(parseMarkers(arguments))
        METHOD_SWITCH_PROVIDER -> {
            val args = requireArguments(method, arguments)
            val provider = args["provider"] as? String
                ?: throw BridgeProtocolException("$method requires a string 'provider'")
            BridgeCommand.SwitchProvider(BridgeProvider.fromWireName(provider))
        }
        else -> throw BridgeProtocolException("Unknown method: $method")
    }

    fun eventToMethodChannel(event: BridgeEvent): Pair<String, Map<String, Any?>> = when (event) {
        is BridgeEvent.MarkerClick -> EVENT_MARKER_CLICK to mapOf(
            "markerId" to event.markerId,
            "latitude" to event.latitude,
            "longitude" to event.longitude,
        )
        is BridgeEvent.CameraIdle -> EVENT_CAMERA_IDLE to mapOf(
            "latitude" to event.camera.latitude,
            "longitude" to event.camera.longitude,
            "zoom" to event.camera.zoom,
            "bearing" to event.camera.bearing,
            "tilt" to event.camera.tilt,
        )
    }

    fun eventFromMethodChannel(
        method: String,
        arguments: Map<*, *>?,
    ): BridgeEvent = when (method) {
        EVENT_MARKER_CLICK -> {
            val args = requireArguments(method, arguments)
            val markerId = args["markerId"] as? String
                ?: throw BridgeProtocolException("$method requires a string 'markerId'")
            if (markerId.isBlank()) {
                throw BridgeProtocolException("$method requires a non-blank 'markerId'")
            }
            BridgeEvent.MarkerClick(
                markerId = markerId,
                latitude = parseLatitude(args["latitude"], "latitude"),
                longitude = parseLongitude(args["longitude"], "longitude"),
            )
        }
        EVENT_CAMERA_IDLE -> {
            val args = requireArguments(method, arguments)
            BridgeEvent.CameraIdle(
                camera = BridgeCameraPosition(
                    latitude = parseLatitude(args["latitude"], "latitude"),
                    longitude = parseLongitude(args["longitude"], "longitude"),
                    zoom = parseZoom(args["zoom"], "zoom"),
                    bearing = parseFiniteDouble(args["bearing"], "bearing") ?: 0.0,
                    tilt = parseFiniteDouble(args["tilt"], "tilt") ?: 0.0,
                ),
            )
        }
        else -> throw BridgeProtocolException("Unknown event: $method")
    }

    fun commandToJson(command: BridgeCommand): String {
        val (method, args) = when (command) {
            is BridgeCommand.MoveCamera -> METHOD_MOVE_CAMERA to commandToMethodChannelArgs(command)
            is BridgeCommand.SetMarkers -> METHOD_SET_MARKERS to commandToMethodChannelArgs(command)
            is BridgeCommand.SwitchProvider ->
                METHOD_SWITCH_PROVIDER to commandToMethodChannelArgs(command)
        }
        return BridgeJson.stringify(mapOf("method" to method, "args" to args))
    }

    fun commandFromJson(json: String): BridgeCommand {
        val (method, args) = parseEnvelope(json)
        return commandFromMethodChannel(method, args)
    }

    fun eventToJson(event: BridgeEvent): String {
        val (method, args) = eventToMethodChannel(event)
        return BridgeJson.stringify(mapOf("method" to method, "args" to args))
    }

    fun eventFromJson(json: String): BridgeEvent {
        val (method, args) = parseEnvelope(json)
        return eventFromMethodChannel(method, args)
    }

    fun snapshotToMethodChannelMap(snapshot: BridgeSnapshot): Map<String, Any?> = mapOf(
        "provider" to snapshot.provider.wireName,
        "latitude" to snapshot.camera.latitude,
        "longitude" to snapshot.camera.longitude,
        "zoom" to snapshot.camera.zoom,
        "bearing" to snapshot.camera.bearing,
        "tilt" to snapshot.camera.tilt,
        "markerCount" to snapshot.markers.size,
        "selectedMarkerId" to snapshot.selectedMarkerId,
    )

    private fun parseEnvelope(json: String): Pair<String, Map<*, *>?> {
        val root = BridgeJson.parse(json)
        val envelope = root as? Map<*, *>
            ?: throw BridgeProtocolException("Envelope must be a JSON object")
        val method = envelope["method"] as? String
            ?: throw BridgeProtocolException("Envelope requires a string 'method'")
        val args = envelope["args"]
        if (args != null && args !is Map<*, *>) {
            throw BridgeProtocolException("Envelope 'args' must be an object")
        }
        return method to args
    }

    private fun parseMoveCamera(arguments: Map<*, *>?): BridgeMoveCamera {
        val args = requireArguments(METHOD_MOVE_CAMERA, arguments)
        val duration = args["durationMillis"]?.let { parseDurationMillis(it) }
        return BridgeMoveCamera(
            latitude = parseLatitude(args["latitude"], "latitude"),
            longitude = parseLongitude(args["longitude"], "longitude"),
            zoom = parseZoomOrNull(args["zoom"]),
            bearing = parseFiniteDouble(args["bearing"], "bearing"),
            tilt = parseFiniteDouble(args["tilt"], "tilt"),
            durationMillis = duration,
        )
    }

    private fun parseMarkers(arguments: Map<*, *>?): List<BridgeMarker> {
        val args = requireArguments(METHOD_SET_MARKERS, arguments)
        val raw = args["markers"] as? List<*>
            ?: throw BridgeProtocolException("$METHOD_SET_MARKERS requires a list 'markers'")
        return raw.mapIndexed { index, element ->
            val marker = element as? Map<*, *>
                ?: throw BridgeProtocolException("markers[$index] must be an object")
            val id = marker["id"] as? String
                ?: throw BridgeProtocolException("markers[$index] requires a string 'id'")
            if (id.isBlank()) {
                throw BridgeProtocolException("markers[$index] requires a non-blank 'id'")
            }
            val title = when (val rawTitle = marker["title"]) {
                null -> null
                is String -> rawTitle
                else -> throw BridgeProtocolException("markers[$index].title must be a string")
            }
            BridgeMarker(
                id = id,
                latitude = parseLatitude(marker["latitude"], "markers[$index].latitude"),
                longitude = parseLongitude(marker["longitude"], "markers[$index].longitude"),
                title = title,
            )
        }
    }

    private fun requireArguments(method: String, arguments: Map<*, *>?): Map<*, *> =
        arguments ?: throw BridgeProtocolException("$method requires arguments")

    private fun parseLatitude(value: Any?, field: String): Double {
        val latitude = parseFiniteDouble(value, field)
            ?: throw BridgeProtocolException("$field is required")
        if (latitude !in -90.0..90.0) {
            throw BridgeProtocolException("$field must be in [-90, 90]: $latitude")
        }
        return latitude
    }

    private fun parseLongitude(value: Any?, field: String): Double {
        val longitude = parseFiniteDouble(value, field)
            ?: throw BridgeProtocolException("$field is required")
        if (longitude !in -180.0..180.0) {
            throw BridgeProtocolException("$field must be in [-180, 180]: $longitude")
        }
        return longitude
    }

    private fun parseZoom(value: Any?, field: String): Double {
        val zoom = parseFiniteDouble(value, field)
            ?: throw BridgeProtocolException("$field is required")
        requireZoomRange(zoom, field)
        return zoom
    }

    private fun parseZoomOrNull(value: Any?): Double? {
        val zoom = parseFiniteDouble(value, "zoom") ?: return null
        requireZoomRange(zoom, "zoom")
        return zoom
    }

    private fun requireZoomRange(zoom: Double, field: String) {
        if (zoom !in 0.0..MAX_ZOOM) {
            throw BridgeProtocolException("$field must be in [0, $MAX_ZOOM]: $zoom")
        }
    }

    private fun parseDurationMillis(value: Any?): Long {
        val number = value as? Number
            ?: throw BridgeProtocolException("durationMillis must be a number")
        if (number is Double && !number.isFinite()) {
            throw BridgeProtocolException("durationMillis must be finite")
        }
        val duration = number.toLong()
        if (duration < 0L) {
            throw BridgeProtocolException("durationMillis must be >= 0: $duration")
        }
        return duration
    }

    // Dart の int はコーデックで Integer / Long になり、double は Double になる。
    // どちらでも受けられるよう Number として読み、文字列などは拒否する。
    private fun parseFiniteDouble(value: Any?, field: String): Double? {
        if (value == null) return null
        val number = value as? Number
            ?: throw BridgeProtocolException("$field must be a number")
        val double = number.toDouble()
        if (!double.isFinite()) {
            throw BridgeProtocolException("$field must be finite")
        }
        return double
    }

    internal fun requireValidCamera(camera: BridgeCameraPosition) {
        parseLatitude(camera.latitude, "latitude")
        parseLongitude(camera.longitude, "longitude")
        requireZoomRange(camera.zoom, "zoom")
        if (!camera.bearing.isFinite()) {
            throw BridgeProtocolException("bearing must be finite")
        }
        if (!camera.tilt.isFinite()) {
            throw BridgeProtocolException("tilt must be finite")
        }
    }

    internal fun requireValidMarker(marker: BridgeMarker) {
        if (marker.id.isBlank()) {
            throw BridgeProtocolException("marker id must be non-blank")
        }
        parseLatitude(marker.latitude, "latitude")
        parseLongitude(marker.longitude, "longitude")
    }
}

// プラットフォームスレッド（メインスレッド）からのみ触る前提の状態ブリッジ。
// MethodChannel のハンドラと Compose 側コールバックはどちらもメインスレッドで
// 発火するため、ロックは不要。
internal class FlutterMapBridge(
    initialCamera: BridgeCameraPosition = DEFAULT_CAMERA,
    initialProvider: BridgeProvider = BridgeProvider.MAPLIBRE,
) {

    var provider: BridgeProvider = initialProvider
        private set

    var camera: BridgeCameraPosition = initialCamera.also {
        FlutterMapBridgeProtocol.requireValidCamera(it)
    }
        private set

    var markers: List<BridgeMarker> = emptyList()
        private set

    var selectedMarkerId: String? = null
        private set

    private val pendingEvents = ArrayDeque<BridgeEvent>()

    fun snapshot(): BridgeSnapshot = BridgeSnapshot(
        provider = provider,
        camera = camera,
        markers = markers,
        selectedMarkerId = selectedMarkerId,
    )

    fun handleMethodCall(method: String, arguments: Map<*, *> ?): Map<String, Any?> {
        val command = FlutterMapBridgeProtocol.commandFromMethodChannel(method, arguments)
        return FlutterMapBridgeProtocol.snapshotToMethodChannelMap(handleCommand(command))
    }

    fun handleCommand(command: BridgeCommand): BridgeSnapshot {
        when (command) {
            is BridgeCommand.MoveCamera -> applyMoveCamera(command.move)
            is BridgeCommand.SetMarkers -> applySetMarkers(command.markers)
            is BridgeCommand.SwitchProvider -> applySwitchProvider(command.provider)
        }
        return snapshot()
    }

    fun applyMoveCamera(move: BridgeMoveCamera) {
        val next = BridgeCameraPosition(
            latitude = move.latitude,
            longitude = move.longitude,
            zoom = move.zoom ?: camera.zoom,
            bearing = move.bearing ?: camera.bearing,
            tilt = move.tilt ?: camera.tilt,
        )
        FlutterMapBridgeProtocol.requireValidCamera(next)
        camera = next
    }

    // setMarkers は全置き換え。重複 ID は最後のものを採用し、消えた選択は解除する。
    fun applySetMarkers(newMarkers: List<BridgeMarker>) {
        newMarkers.forEach { FlutterMapBridgeProtocol.requireValidMarker(it) }
        val byId = LinkedHashMap<String, BridgeMarker>()
        newMarkers.forEach { byId[it.id] = it }
        markers = byId.values.toList()
        if (selectedMarkerId != null && markers.none { it.id == selectedMarkerId }) {
            selectedMarkerId = null
        }
    }

    // カメラとマーカーは保持したまま切り替える。実カメラへの引き継ぎは
    // Compose 側グルー (moveCameraTo) の責務。
    fun applySwitchProvider(newProvider: BridgeProvider) {
        provider = newProvider
    }

    fun notifyMarkerClicked(markerId: String): Boolean {
        val marker = markers.firstOrNull { it.id == markerId } ?: return false
        selectedMarkerId = marker.id
        enqueueEvent(
            BridgeEvent.MarkerClick(
                markerId = marker.id,
                latitude = marker.latitude,
                longitude = marker.longitude,
            ),
        )
        return true
    }

    fun notifyCameraIdle(newCamera: BridgeCameraPosition) {
        FlutterMapBridgeProtocol.requireValidCamera(newCamera)
        camera = newCamera
        enqueueEvent(BridgeEvent.CameraIdle(newCamera))
    }

    // 消費側が停止したままイベントが積み上がるとメモリを圧迫するため、
    // 上限を超えた分は古いものから捨てる。
    private fun enqueueEvent(event: BridgeEvent) {
        if (pendingEvents.size >= BRIDGE_MAX_PENDING_EVENTS) {
            pendingEvents.removeFirst()
        }
        pendingEvents.addLast(event)
    }

    fun drainEvents(): List<BridgeEvent> {
        val drained = pendingEvents.toList()
        pendingEvents.clear()
        return drained
    }

    companion object {
        val DEFAULT_CAMERA = BridgeCameraPosition(
            latitude = 35.6812,
            longitude = 139.7671,
            zoom = 13.5,
        )
    }
}

// org.json は JVM ユニットテストではスタブとなり使えないため、必要な範囲の
// JSON 読み書きを標準ライブラリだけで実装する。
internal object BridgeJson {

    fun stringify(value: Any?): String {
        val builder = StringBuilder()
        writeValue(value, builder)
        return builder.toString()
    }

    fun parse(text: String): Any? = BridgeJsonParser(text).parseTopLevel()

    private fun writeValue(value: Any?, builder: StringBuilder) {
        when (value) {
            null -> builder.append("null")
            is Boolean -> builder.append(value.toString())
            is String -> writeString(value, builder)
            is Number -> writeNumber(value, builder)
            is Map<*, *> -> {
                builder.append('{')
                var first = true
                for ((key, entryValue) in value) {
                    if (!first) builder.append(',')
                    first = false
                    val stringKey = key as? String
                        ?: throw BridgeProtocolException("JSON object keys must be strings")
                    writeString(stringKey, builder)
                    builder.append(':')
                    writeValue(entryValue, builder)
                }
                builder.append('}')
            }
            is List<*> -> {
                builder.append('[')
                value.forEachIndexed { index, element ->
                    if (index > 0) builder.append(',')
                    writeValue(element, builder)
                }
                builder.append(']')
            }
            is Array<*> -> writeValue(value.toList(), builder)
            else -> throw BridgeProtocolException(
                "Unsupported JSON value type: ${value.javaClass.name}",
            )
        }
    }

    private fun writeNumber(value: Number, builder: StringBuilder) {
        if (value is Double && !value.isFinite()) {
            throw BridgeProtocolException("Non-finite numbers are not valid JSON")
        }
        if (value is Float && !value.isFinite()) {
            throw BridgeProtocolException("Non-finite numbers are not valid JSON")
        }
        builder.append(value.toString())
    }

    private fun writeString(value: String, builder: StringBuilder) {
        builder.append('"')
        for (char in value) {
            when (char) {
                '"' -> builder.append("\\\"")
                '\\' -> builder.append("\\\\")
                '\n' -> builder.append("\\n")
                '\r' -> builder.append("\\r")
                '\t' -> builder.append("\\t")
                else -> if (char.code < 0x20) {
                    builder.append("\\u")
                    builder.append(char.code.toString(16).padStart(4, '0'))
                } else {
                    builder.append(char)
                }
            }
        }
        builder.append('"')
    }
}

private class BridgeJsonParser(private val text: String) {

    private var index = 0

    fun parseTopLevel(): Any? {
        val value = parseValue()
        skipWhitespace()
        if (index != text.length) fail("Trailing characters")
        return value
    }

    private fun parseValue(): Any? {
        skipWhitespace()
        if (index >= text.length) fail("Unexpected end of input")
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
        val result = LinkedHashMap<String, Any?>()
        skipWhitespace()
        if (peek() == '}') {
            index++
            return result
        }
        while (true) {
            skipWhitespace()
            val key = parseString()
            skipWhitespace()
            expect(':')
            result[key] = parseValue()
            skipWhitespace()
            when (peek()) {
                ',' -> index++
                '}' -> {
                    index++
                    return result
                }
                else -> fail("Expected ',' or '}' in object")
            }
        }
    }

    private fun parseArray(): List<Any?> {
        expect('[')
        val result = mutableListOf<Any?>()
        skipWhitespace()
        if (peek() == ']') {
            index++
            return result
        }
        while (true) {
            result.add(parseValue())
            skipWhitespace()
            when (peek()) {
                ',' -> index++
                ']' -> {
                    index++
                    return result
                }
                else -> fail("Expected ',' or ']' in array")
            }
        }
    }

    private fun parseString(): String {
        expect('"')
        val builder = StringBuilder()
        while (true) {
            if (index >= text.length) fail("Unterminated string")
            val char = text[index++]
            when (char) {
                '"' -> return builder.toString()
                '\\' -> builder.append(parseEscape())
                else -> {
                    if (char.code < 0x20) fail("Unescaped control character in string")
                    builder.append(char)
                }
            }
        }
    }

    private fun parseEscape(): Char {
        if (index >= text.length) fail("Unterminated escape")
        return when (val escaped = text[index++]) {
            '"' -> '"'
            '\\' -> '\\'
            '/' -> '/'
            'b' -> '\b'
            'f' -> '\u000C'
            'n' -> '\n'
            'r' -> '\r'
            't' -> '\t'
            'u' -> parseUnicodeEscape()
            else -> fail("Invalid escape: \\$escaped")
        }
    }

    private fun parseUnicodeEscape(): Char {
        if (index + 4 > text.length) fail("Invalid unicode escape")
        val hex = text.substring(index, index + 4)
        index += 4
        val code = hex.toIntOrNull(16) ?: fail("Invalid unicode escape: $hex")
        return code.toChar()
    }

    private fun parseNumber(): Number {
        val start = index
        if (peek() == '-') index++
        while (index < text.length && text[index].isDigit()) index++
        var isDecimal = false
        if (index < text.length && text[index] == '.') {
            isDecimal = true
            index++
            while (index < text.length && text[index].isDigit()) index++
        }
        if (index < text.length && (text[index] == 'e' || text[index] == 'E')) {
            isDecimal = true
            index++
            if (index < text.length && (text[index] == '+' || text[index] == '-')) index++
            while (index < text.length && text[index].isDigit()) index++
        }
        val token = text.substring(start, index)
        if (token.isEmpty() || token == "-") fail("Invalid number")
        return if (isDecimal) {
            token.toDoubleOrNull() ?: fail("Invalid number: $token")
        } else {
            token.toLongOrNull() ?: token.toDoubleOrNull() ?: fail("Invalid number: $token")
        }
    }

    private fun parseLiteral(word: String, value: Any?): Any? {
        if (!text.regionMatches(index, word, 0, word.length)) {
            fail("Invalid literal, expected $word")
        }
        index += word.length
        return value
    }

    private fun expect(char: Char) {
        if (index >= text.length || text[index] != char) fail("Expected '$char'")
        index++
    }

    private fun peek(): Char? = if (index < text.length) text[index] else null

    private fun skipWhitespace() {
        while (index < text.length && text[index].isWhitespace()) index++
    }

    private fun fail(message: String): Nothing =
        throw BridgeProtocolException("Invalid JSON at index $index: $message")
}
