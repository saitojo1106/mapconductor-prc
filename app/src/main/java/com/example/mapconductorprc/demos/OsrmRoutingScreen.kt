package com.example.mapconductorprc.demos

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonColors
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mapconductor.compose.MapViewScope
import com.mapconductor.compose.marker.Marker
import com.mapconductor.compose.polyline.Polyline
import com.mapconductor.core.features.GeoPoint
import com.mapconductor.core.features.GeoRectBounds
import com.mapconductor.core.map.MapCameraPosition
import com.mapconductor.core.marker.ColorDefaultIcon
import com.mapconductor.core.marker.MarkerState
import com.mapconductor.core.polyline.PolylineState
import com.mapconductor.maplibre.MapLibreDesign
import com.mapconductor.maplibre.MapLibreMapView
import com.mapconductor.maplibre.rememberMapLibreMapViewState
import com.mapconductor.openmobilemaps.OpenMobileMapsDesign
import com.mapconductor.openmobilemaps.OpenMobileMapsMapView
import com.mapconductor.openmobilemaps.rememberOpenMobileMapsMapViewState
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import kotlin.math.sin
import kotlin.math.sqrt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * OSRM のレスポンスを扱うための最小限のデータホルダー。
 * 緯度経度の順序を OSRM（GeoJSON）と揃えて lon, lat の取り違えを防ぐ。
 */
internal data class LatLon(
    val latitude: Double,
    val longitude: Double,
)

internal data class OsrmRoute(
    val points: List<LatLon>,
    val distanceMeters: Double,
    val durationSeconds: Double,
)

internal sealed interface OsrmParseResult {
    data class Success(val route: OsrmRoute) : OsrmParseResult
    data class Failure(val code: String, val message: String?) : OsrmParseResult
}

internal sealed interface RouteLoadState {
    data object Loading : RouteLoadState
    data object Live : RouteLoadState
    data class Fallback(val reason: String) : RouteLoadState
}

internal const val OSRM_ROUTE_ENDPOINT = "https://router.project-osrm.org/route/v1/driving"

// オフライン時の概算。直線距離に対する道路の迂回率と、市街地の平均速度から出す。
internal const val FALLBACK_ROAD_FACTOR = 1.2
internal const val FALLBACK_SPEED_METERS_PER_SECOND = 11.1

private const val REQUEST_TIMEOUT_MS = 8_000
private const val FIT_BOUNDS_PADDING_PX = 96

private val TOKYO_STATION = LatLon(35.681236, 139.767125)
private val SHIBUYA_STATION = LatLon(35.658034, 139.701636)
private val ASAKUSA_TEMPLE = LatLon(35.714765, 139.796655)
private val SHINJUKU_STATION = LatLon(35.689592, 139.700413)

private val INITIAL_CAMERA = MapCameraPosition(
    position = GeoPoint(35.6696, 139.7418),
    zoom = 11.5,
)

private data class RoutePreset(
    val label: String,
    val from: LatLon,
    val to: LatLon,
)

private val ROUTE_PRESETS = listOf(
    RoutePreset("東京→渋谷", TOKYO_STATION, SHIBUYA_STATION),
    RoutePreset("東京→浅草", TOKYO_STATION, ASAKUSA_TEMPLE),
    RoutePreset("渋谷→新宿", SHIBUYA_STATION, SHINJUKU_STATION),
)

private enum class PickTarget { START, END }

internal fun formatCoordinate(value: Double): String =
    String.format(Locale.US, "%.6f", value)

/**
 * OSRM の座標は `lon,lat` の順。クエリも `{lon},{lat};{lon},{lat}` で組み立てる。
 */
internal fun buildOsrmRouteUrl(from: LatLon, to: LatLon): String =
    "$OSRM_ROUTE_ENDPOINT/${formatCoordinate(from.longitude)}," +
        "${formatCoordinate(from.latitude)};${formatCoordinate(to.longitude)}," +
        "${formatCoordinate(to.latitude)}" +
        "?overview=full&geometries=geojson&alternatives=false&steps=false"

/**
 * OSRM の `/route/v1` レスポンス（geometries=geojson）をパースする。
 * Android の org.json はユニットテストでスタブになるため、依存を増やさず
 * 小さな JSON リーダーを自前で持つ。
 */
internal fun parseOsrmRouteResponse(body: String): OsrmParseResult {
    val root = try {
        JsonReader(body).parse()
    } catch (e: Exception) {
        return OsrmParseResult.Failure("InvalidResponse", e.message ?: "JSON を読めませんでした")
    }
    val json = root as? Map<*, *>
        ?: return OsrmParseResult.Failure("InvalidResponse", "レスポンスが JSON オブジェクトではありません")
    val code = json["code"] as? String
        ?: return OsrmParseResult.Failure("InvalidResponse", "code フィールドがありません")
    if (code != "Ok") {
        return OsrmParseResult.Failure(code, json["message"] as? String)
    }

    val routes = json["routes"] as? List<*>
        ?: return OsrmParseResult.Failure("NoRoute", "routes フィールドがありません")
    val route = routes.firstOrNull() as? Map<*, *>
        ?: return OsrmParseResult.Failure("NoRoute", "経路が見つかりませんでした")
    val geometry = route["geometry"] as? Map<*, *>
        ?: return OsrmParseResult.Failure("InvalidGeometry", "geometry フィールドがありません")
    val coordinates = geometry["coordinates"] as? List<*>
        ?: return OsrmParseResult.Failure("InvalidGeometry", "coordinates フィールドがありません")

    val points = buildList {
        coordinates.forEach { raw ->
            val pair = raw as? List<*> ?: return@forEach
            val lon = (pair.getOrNull(0) as? Number)?.toDouble() ?: return@forEach
            val lat = (pair.getOrNull(1) as? Number)?.toDouble() ?: return@forEach
            add(LatLon(latitude = lat, longitude = lon))
        }
    }
    if (points.size < 2) {
        return OsrmParseResult.Failure("InvalidGeometry", "座標が2点未満です")
    }

    val distance = (route["distance"] as? Number)?.toDouble() ?: 0.0
    val duration = (route["duration"] as? Number)?.toDouble() ?: 0.0
    return OsrmParseResult.Success(
        OsrmRoute(
            points = points,
            distanceMeters = distance,
            durationSeconds = duration,
        ),
    )
}

internal fun fetchOsrmRoute(
    from: LatLon,
    to: LatLon,
    timeoutMillis: Int = REQUEST_TIMEOUT_MS,
): OsrmParseResult {
    val connection = (URL(buildOsrmRouteUrl(from, to)).openConnection() as HttpURLConnection).apply {
        requestMethod = "GET"
        connectTimeout = timeoutMillis
        readTimeout = timeoutMillis
        setRequestProperty("Accept", "application/json")
        setRequestProperty("User-Agent", "MapConductorPrc-OSRM-Demo/1.0 (educational sample)")
    }
    return try {
        val status = connection.responseCode
        if (status in 200..299) {
            connection.inputStream.bufferedReader().use { reader ->
                parseOsrmRouteResponse(reader.readText())
            }
        } else {
            val detail = connection.errorStream
                ?.bufferedReader()
                ?.use { it.readText() }
                ?.replace('\n', ' ')
                ?.take(160)
            OsrmParseResult.Failure("Http$status", detail)
        }
    } catch (e: Exception) {
        OsrmParseResult.Failure("NetworkError", e.message ?: e.javaClass.simpleName)
    } finally {
        connection.disconnect()
    }
}

internal fun haversineMeters(from: LatLon, to: LatLon): Double {
    val earthRadiusMeters = 6_371_000.0
    val dLat = Math.toRadians(to.latitude - from.latitude)
    val dLon = Math.toRadians(to.longitude - from.longitude)
    val lat1 = Math.toRadians(from.latitude)
    val lat2 = Math.toRadians(to.latitude)
    val a = sin(dLat / 2).pow(2) + cos(lat1) * cos(lat2) * sin(dLon / 2).pow(2)
    return 2 * earthRadiusMeters * atan2(sqrt(a), sqrt(1 - a))
}

/**
 * ネットワークが使えないときの代替経路。2地点を等間隔に補間した直線で、
 * 距離は道路の迂回率、所要時間は市街地の平均速度から概算する。
 */
internal fun fallbackRoute(from: LatLon, to: LatLon, segments: Int = 12): OsrmRoute {
    val stepCount = segments.coerceAtLeast(1)
    val points = (0..stepCount).map { index ->
        val t = index.toDouble() / stepCount
        LatLon(
            latitude = from.latitude + (to.latitude - from.latitude) * t,
            longitude = from.longitude + (to.longitude - from.longitude) * t,
        )
    }
    val distance = haversineMeters(from, to) * FALLBACK_ROAD_FACTOR
    return OsrmRoute(
        points = points,
        distanceMeters = distance,
        durationSeconds = distance / FALLBACK_SPEED_METERS_PER_SECOND,
    )
}

internal fun formatRouteDistance(meters: Double): String =
    if (meters >= 1000.0) {
        String.format(Locale.US, "%.1f km", meters / 1000.0)
    } else {
        String.format(Locale.US, "%.0f m", meters)
    }

internal fun formatRouteDuration(seconds: Double): String {
    val total = seconds.coerceAtLeast(0.0).roundToLong()
    if (total < 60) return "${total}秒"
    if (total < 3600) return "${(total / 60.0).roundToInt()}分"
    val hours = total / 3600
    val minutes = (total % 3600) / 60
    return if (minutes == 0L) "${hours}時間" else "${hours}時間${minutes}分"
}

internal fun OsrmRoute.toGeoPoints(): List<GeoPoint> =
    points.map { GeoPoint(it.latitude, it.longitude) }

@Composable
private fun toggleButtonColors(selected: Boolean): ButtonColors =
    if (selected) {
        ButtonDefaults.buttonColors()
    } else {
        ButtonDefaults.buttonColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }

@Composable
fun OsrmRoutingScreen(modifier: Modifier = Modifier) {
    var useOpenMobileMaps by remember { mutableStateOf(false) }
    var origin by remember { mutableStateOf(ROUTE_PRESETS.first().from) }
    var destination by remember { mutableStateOf(ROUTE_PRESETS.first().to) }
    var pickTarget by remember { mutableStateOf<PickTarget?>(null) }
    var requestSeq by remember { mutableIntStateOf(0) }
    var route by remember { mutableStateOf(fallbackRoute(origin, destination)) }
    var loadState by remember { mutableStateOf<RouteLoadState>(RouteLoadState.Loading) }
    var tappedPoint by remember { mutableStateOf<LatLon?>(null) }

    val mapLibreState = rememberMapLibreMapViewState(
        cameraPosition = INITIAL_CAMERA,
        mapDesign = MapLibreDesign.OsmBrightJa,
    )
    val openMobileMapsState = rememberOpenMobileMapsMapViewState(
        cameraPosition = INITIAL_CAMERA,
        mapDesign = OpenMobileMapsDesign.OpenStreetMapJapan,
    )

    val startMarker = remember {
        MarkerState(
            position = GeoPoint(origin.latitude, origin.longitude),
            id = "osrm-start",
            icon = ColorDefaultIcon(
                fillColor = Color(0xFF2E7D32),
                strokeColor = Color.White,
                strokeWidth = 2.dp,
                label = "発",
                labelTextColor = Color.White,
                labelTextSize = 13.sp,
            ),
        )
    }
    val endMarker = remember {
        MarkerState(
            position = GeoPoint(destination.latitude, destination.longitude),
            id = "osrm-end",
            icon = ColorDefaultIcon(
                fillColor = Color(0xFFC62828),
                strokeColor = Color.White,
                strokeWidth = 2.dp,
                label = "着",
                labelTextColor = Color.White,
                labelTextSize = 13.sp,
            ),
        )
    }

    // 白い縁取りを下に敷くと、地図スタイルが変わってもルートが読みやすい。
    val routeCasing = remember {
        PolylineState(
            points = route.toGeoPoints(),
            id = "osrm-route-casing",
            strokeColor = Color.White,
            strokeWidth = 9.dp,
            zIndex = 1,
        )
    }
    val routeLine = remember {
        PolylineState(
            points = route.toGeoPoints(),
            id = "osrm-route",
            strokeColor = Color(0xFF1E88E5),
            strokeWidth = 6.dp,
            zIndex = 2,
            clickable = true,
            onClick = { event -> tappedPoint = LatLon(event.clicked.latitude, event.clicked.longitude) },
        )
    }

    val activeState = if (useOpenMobileMaps) openMobileMapsState else mapLibreState

    fun fitBoundsOf(points: List<LatLon>) {
        if (points.isEmpty()) return
        val bounds = GeoRectBounds()
        points.forEach { bounds.extend(GeoPoint(it.latitude, it.longitude)) }
        activeState.fitBounds(bounds, padding = FIT_BOUNDS_PADDING_PX)
    }

    LaunchedEffect(origin, destination) {
        startMarker.position = GeoPoint(origin.latitude, origin.longitude)
        endMarker.position = GeoPoint(destination.latitude, destination.longitude)
    }

    // requestSeq を増やすと再検索する。初回もここから走る。
    LaunchedEffect(requestSeq) {
        val requestedFrom = origin
        val requestedTo = destination
        loadState = RouteLoadState.Loading
        val parsed = withContext(Dispatchers.IO) {
            runCatching { fetchOsrmRoute(requestedFrom, requestedTo) }
                .getOrElse { error ->
                    OsrmParseResult.Failure(
                        "NetworkError",
                        error.message ?: error.javaClass.simpleName,
                    )
                }
        }
        val resolved = when (parsed) {
            is OsrmParseResult.Success -> {
                loadState = RouteLoadState.Live
                parsed.route
            }
            is OsrmParseResult.Failure -> {
                loadState = RouteLoadState.Fallback(
                    "${parsed.code}: ${parsed.message ?: "経路を取得できませんでした"}",
                )
                fallbackRoute(requestedFrom, requestedTo)
            }
        }
        route = resolved
        val points = resolved.toGeoPoints()
        routeCasing.points = points
        routeLine.points = points
        routeLine.extra = "${formatRouteDistance(resolved.distanceMeters)} / " +
            formatRouteDuration(resolved.durationSeconds)
        fitBoundsOf(resolved.points)
    }

    // 切り替え先に、いま見ていたカメラ位置を引き継ぐ
    LaunchedEffect(useOpenMobileMaps) {
        if (useOpenMobileMaps) {
            openMobileMapsState.moveCameraTo(mapLibreState.cameraPosition)
        } else {
            mapLibreState.moveCameraTo(openMobileMapsState.cameraPosition)
        }
    }

    val mapContent: @Composable MapViewScope.() -> Unit = {
        Polyline(routeCasing)
        Polyline(routeLine)
        Marker(startMarker)
        Marker(endMarker)
    }

    fun handleMapClick(point: GeoPoint) {
        val target = pickTarget ?: return
        val picked = LatLon(point.latitude, point.longitude)
        when (target) {
            PickTarget.START -> {
                origin = picked
                pickTarget = PickTarget.END
            }
            PickTarget.END -> {
                destination = picked
                pickTarget = null
                requestSeq += 1
            }
        }
    }

    fun applyPreset(preset: RoutePreset) {
        origin = preset.from
        destination = preset.to
        pickTarget = null
        requestSeq += 1
    }

    Box(modifier = modifier) {
        if (useOpenMobileMaps) {
            OpenMobileMapsMapView(
                modifier = Modifier.fillMaxSize(),
                state = openMobileMapsState,
                onMapClick = { point -> handleMapClick(point) },
                content = mapContent,
            )
        } else {
            MapLibreMapView(
                modifier = Modifier.fillMaxSize(),
                state = mapLibreState,
                onMapClick = { point -> handleMapClick(point) },
                content = mapContent,
            )
        }

        Surface(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(8.dp),
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
            tonalElevation = 2.dp,
            shadowElevation = 4.dp,
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = "OSRM ルート検索（API キー不要） / " +
                        "プロバイダ: ${if (useOpenMobileMaps) "Open Mobile Maps" else "MapLibre"}",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                )
                RouteSourceLine(loadState = loadState)
                Text(
                    text = "距離 ${formatRouteDistance(route.distanceMeters)} / " +
                        "所要時間 ${formatRouteDuration(route.durationSeconds)} / " +
                        "${route.points.size}点",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(top = 4.dp),
                )
                Text(
                    text = String.format(
                        Locale.US,
                        "出発 %.4f, %.4f → 到着 %.4f, %.4f",
                        origin.latitude,
                        origin.longitude,
                        destination.latitude,
                        destination.longitude,
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                tappedPoint?.let { point ->
                    Text(
                        text = String.format(
                            Locale.US,
                            "ルートタップ: %.4f, %.4f",
                            point.latitude,
                            point.longitude,
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                Button(
                    onClick = { useOpenMobileMaps = !useOpenMobileMaps },
                    modifier = Modifier.padding(top = 6.dp),
                ) {
                    Text(if (useOpenMobileMaps) "MapLibre に切り替え" else "Open Mobile Maps に切り替え")
                }
            }
        }

        Surface(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(12.dp),
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
            tonalElevation = 2.dp,
            shadowElevation = 4.dp,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(12.dp),
            ) {
                Text(
                    text = "プリセット経路",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    ROUTE_PRESETS.forEach { preset ->
                        Button(
                            onClick = { applyPreset(preset) },
                            modifier = Modifier.weight(1f),
                        ) {
                            Text(preset.label)
                        }
                    }
                }

                Text(
                    text = "地図タップで地点を指定",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(top = 12.dp),
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Button(
                        onClick = {
                            pickTarget = if (pickTarget == PickTarget.START) null else PickTarget.START
                        },
                        colors = toggleButtonColors(pickTarget == PickTarget.START),
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("出発地をタップ")
                    }
                    Button(
                        onClick = {
                            pickTarget = if (pickTarget == PickTarget.END) null else PickTarget.END
                        },
                        colors = toggleButtonColors(pickTarget == PickTarget.END),
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("目的地をタップ")
                    }
                }
                Text(
                    text = when (pickTarget) {
                        PickTarget.START -> "地図をタップすると出発地を移動します（続けて目的地を選べます）"
                        PickTarget.END -> "地図をタップすると目的地を移動し、経路を再検索します"
                        null -> "ボタンを押してから地図をタップすると、プリセット以外の経路も検索できます"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp),
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Button(
                        onClick = { requestSeq += 1 },
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("再検索")
                    }
                    Button(
                        onClick = { fitBoundsOf(route.points) },
                        colors = toggleButtonColors(selected = false),
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("ルート全体を表示")
                    }
                }
            }
        }
    }
}

@Composable
private fun RouteSourceLine(loadState: RouteLoadState, modifier: Modifier = Modifier) {
    when (loadState) {
        RouteLoadState.Loading -> Row(
            modifier = modifier.padding(top = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
            Text(
                text = "router.project-osrm.org に問い合わせ中…",
                style = MaterialTheme.typography.bodySmall,
            )
        }
        RouteLoadState.Live -> Text(
            text = "取得元: OSRM 公開 API（driving）",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.primary,
            modifier = modifier.padding(top = 4.dp),
        )
        is RouteLoadState.Fallback -> Text(
            text = "取得元: フォールバック経路（${loadState.reason}）",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error,
            modifier = modifier.padding(top = 4.dp),
        )
    }
}

/**
 * OSRM のレスポンスを読むための最小限の JSON リーダー。
 * オブジェクト / 配列 / 文字列 / 数値 / 真偽値 / null だけを扱う。
 */
private class JsonReader(private val text: String) {
    private var index = 0

    fun parse(): Any? {
        skipWhitespace()
        val value = readValue()
        skipWhitespace()
        if (index != text.length) {
            error("Unexpected trailing characters at $index")
        }
        return value
    }

    private fun readValue(): Any? {
        skipWhitespace()
        require(index < text.length) { "Unexpected end of JSON" }
        return when (val c = text[index]) {
            '{' -> readObject()
            '[' -> readArray()
            '"' -> readString()
            't' -> readLiteral("true", true)
            'f' -> readLiteral("false", false)
            'n' -> readLiteral("null", null)
            else -> if (c == '-' || c.isDigit()) readNumber() else error("Unexpected character '$c' at $index")
        }
    }

    private fun readObject(): Map<String, Any?> {
        expect('{')
        val result = LinkedHashMap<String, Any?>()
        skipWhitespace()
        if (peek() == '}') {
            index += 1
            return result
        }
        while (true) {
            skipWhitespace()
            val key = readString()
            skipWhitespace()
            expect(':')
            result[key] = readValue()
            skipWhitespace()
            when (peek()) {
                ',' -> index += 1
                '}' -> {
                    index += 1
                    return result
                }
                else -> error("Expected ',' or '}' at $index")
            }
        }
    }

    private fun readArray(): List<Any?> {
        expect('[')
        val result = ArrayList<Any?>()
        skipWhitespace()
        if (peek() == ']') {
            index += 1
            return result
        }
        while (true) {
            result.add(readValue())
            skipWhitespace()
            when (peek()) {
                ',' -> index += 1
                ']' -> {
                    index += 1
                    return result
                }
                else -> error("Expected ',' or ']' at $index")
            }
        }
    }

    private fun readString(): String {
        expect('"')
        val builder = StringBuilder()
        while (true) {
            require(index < text.length) { "Unterminated string" }
            when (val c = text[index]) {
                '"' -> {
                    index += 1
                    return builder.toString()
                }
                '\\' -> {
                    index += 1
                    require(index < text.length) { "Unterminated escape" }
                    when (val escaped = text[index]) {
                        '"', '\\', '/' -> builder.append(escaped)
                        'b' -> builder.append('\b')
                        'f' -> builder.append('\u000C')
                        'n' -> builder.append('\n')
                        'r' -> builder.append('\r')
                        't' -> builder.append('\t')
                        'u' -> {
                            require(index + 4 < text.length) { "Invalid unicode escape" }
                            val code = text.substring(index + 1, index + 5).toInt(16)
                            builder.append(code.toChar())
                            index += 4
                        }
                        else -> error("Invalid escape '\\$escaped' at $index")
                    }
                    index += 1
                }
                else -> {
                    builder.append(c)
                    index += 1
                }
            }
        }
    }

    private fun readNumber(): Double {
        val start = index
        if (peek() == '-') index += 1
        while (index < text.length && text[index].isDigit()) index += 1
        if (index < text.length && text[index] == '.') {
            index += 1
            while (index < text.length && text[index].isDigit()) index += 1
        }
        if (index < text.length && (text[index] == 'e' || text[index] == 'E')) {
            index += 1
            if (index < text.length && (text[index] == '+' || text[index] == '-')) index += 1
            while (index < text.length && text[index].isDigit()) index += 1
        }
        require(index > start) { "Invalid number at $start" }
        return text.substring(start, index).toDouble()
    }

    private fun readLiteral(literal: String, value: Any?): Any? {
        require(text.startsWith(literal, index)) { "Expected '$literal' at $index" }
        index += literal.length
        return value
    }

    private fun expect(c: Char) {
        skipWhitespace()
        require(index < text.length && text[index] == c) { "Expected '$c' at $index" }
        index += 1
    }

    private fun peek(): Char {
        require(index < text.length) { "Unexpected end of JSON" }
        return text[index]
    }

    private fun skipWhitespace() {
        while (index < text.length && text[index].isWhitespace()) index += 1
    }
}
