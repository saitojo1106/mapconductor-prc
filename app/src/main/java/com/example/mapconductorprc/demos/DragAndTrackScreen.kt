package com.example.mapconductorprc.demos

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonColors
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.mapconductor.compose.MapViewScope
import com.mapconductor.compose.marker.Marker
import com.mapconductor.compose.polyline.Polyline
import com.mapconductor.core.features.GeoPoint
import com.mapconductor.core.features.GeoPointInterface
import com.mapconductor.core.map.MapCameraPosition
import com.mapconductor.core.map.MapCapability
import com.mapconductor.core.map.MapCapabilityStatus
import com.mapconductor.core.map.MapViewStateInterface
import com.mapconductor.core.marker.ColorDefaultIcon
import com.mapconductor.core.marker.MarkerState
import com.mapconductor.core.polyline.PolylineState
import com.mapconductor.maplibre.MapLibreDesign
import com.mapconductor.maplibre.MapLibreMapView
import com.mapconductor.maplibre.rememberMapLibreMapViewState
import com.mapconductor.openmobilemaps.OpenMobileMapsDesign
import com.mapconductor.openmobilemaps.OpenMobileMapsMapView
import com.mapconductor.openmobilemaps.rememberOpenMobileMapsMapViewState
import java.util.Locale
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

// 東京駅 → 皇居外苑 → 日比谷 → 有楽町 → 東京駅 の周回ルート（擬似 GPS 用）。
// 最後の東京駅は始点と同じで、周回するたびに先頭へ戻る。
private val ROUTE = listOf(
    GeoPoint(35.68124, 139.76712),
    GeoPoint(35.67977, 139.75689),
    GeoPoint(35.67286, 139.75964),
    GeoPoint(35.67512, 139.76302),
)

private const val SMOOTHING_STEPS_PER_SEGMENT = 24
private const val TRAIL_STEP_METERS = 3.0
private const val MAX_TRAIL_POINTS = 5000
private const val EARTH_RADIUS_METERS = 6_371_000.0

private val INITIAL_CAMERA = MapCameraPosition(
    position = ROUTE.first(),
    zoom = 14.2,
)

private val SPEED_OPTIONS = listOf(
    "ゆっくり" to 4.0,
    "ふつう" to 15.0,
    "はやい" to 50.0,
)

private fun catmullRom(
    p0: GeoPoint,
    p1: GeoPoint,
    p2: GeoPoint,
    p3: GeoPoint,
    t: Double,
): GeoPoint {
    fun spline(a: Double, b: Double, c: Double, d: Double): Double {
        val t2 = t * t
        val t3 = t2 * t
        return 0.5 * (2 * b + (-a + c) * t + (2 * a - 5 * b + 4 * c - d) * t2 + (-a + 3 * b - 3 * c + d) * t3)
    }

    return GeoPoint(
        spline(p0.latitude, p1.latitude, p2.latitude, p3.latitude),
        spline(p0.longitude, p1.longitude, p2.longitude, p3.longitude),
    )
}

// 角で速度が折れないよう、Catmull-Rom で周回ルートを滑らかに補間して点列を密にする。
private fun smoothClosedLoop(points: List<GeoPoint>, stepsPerSegment: Int): List<GeoPoint> {
    val result = ArrayList<GeoPoint>(points.size * stepsPerSegment + 1)
    for (index in points.indices) {
        val p0 = points[(index - 1 + points.size) % points.size]
        val p1 = points[index]
        val p2 = points[(index + 1) % points.size]
        val p3 = points[(index + 2) % points.size]
        for (step in 0 until stepsPerSegment) {
            result += catmullRom(p0, p1, p2, p3, step.toDouble() / stepsPerSegment)
        }
    }
    result += points.first()
    return result
}

private val SMOOTH_ROUTE = smoothClosedLoop(ROUTE, SMOOTHING_STEPS_PER_SEGMENT)

private fun distanceMeters(a: GeoPointInterface, b: GeoPointInterface): Double {
    val dLat = Math.toRadians(b.latitude - a.latitude)
    val dLon = Math.toRadians(b.longitude - a.longitude)
    val lat1 = Math.toRadians(a.latitude)
    val lat2 = Math.toRadians(b.latitude)
    val h = sin(dLat / 2).pow(2) + cos(lat1) * cos(lat2) * sin(dLon / 2).pow(2)
    return 2 * EARTH_RADIUS_METERS * asin(sqrt(h.coerceIn(0.0, 1.0)))
}

private val ROUTE_CUMULATIVE_METERS: DoubleArray = buildList {
    add(0.0)
    for (index in 1 until SMOOTH_ROUTE.size) {
        add(last() + distanceMeters(SMOOTH_ROUTE[index - 1], SMOOTH_ROUTE[index]))
    }
}.toDoubleArray()

private val ROUTE_TOTAL_METERS: Double = ROUTE_CUMULATIVE_METERS.last()

private fun wrapDistance(distanceMeters: Double): Double =
    ((distanceMeters % ROUTE_TOTAL_METERS) + ROUTE_TOTAL_METERS) % ROUTE_TOTAL_METERS

// 経路の先頭からの距離（メートル）を、密にした点列上の座標へ変換する。
private fun positionAt(distanceMeters: Double): GeoPoint {
    val distance = wrapDistance(distanceMeters)
    var index = 1
    while (index < ROUTE_CUMULATIVE_METERS.size && ROUTE_CUMULATIVE_METERS[index] < distance) {
        index++
    }
    if (index >= SMOOTH_ROUTE.size) return SMOOTH_ROUTE.last()

    val previousDistance = ROUTE_CUMULATIVE_METERS[index - 1]
    val segment = ROUTE_CUMULATIVE_METERS[index] - previousDistance
    val fraction = if (segment <= 0.0) 0.0 else (distance - previousDistance) / segment
    val from = SMOOTH_ROUTE[index - 1]
    val to = SMOOTH_ROUTE[index]
    return GeoPoint(
        from.latitude + (to.latitude - from.latitude) * fraction,
        from.longitude + (to.longitude - from.longitude) * fraction,
    )
}

private fun formatPosition(position: GeoPointInterface): String =
    String.format(Locale.US, "%.5f, %.5f", position.latitude, position.longitude)

@Composable
private fun selectionButtonColors(selected: Boolean): ButtonColors =
    if (selected) {
        ButtonDefaults.buttonColors()
    } else {
        ButtonDefaults.buttonColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }

private fun dragCapabilityLabel(state: MapViewStateInterface<*>): String {
    val status = state.serviceRegistry.capabilityStatus(MapCapability.MarkerDrag)
    return when (status) {
        MapCapabilityStatus.Supported -> "Supported（宣言あり）"
        is MapCapabilityStatus.Degraded -> "Degraded: ${status.reason}"
        is MapCapabilityStatus.Approximated -> "Approximated: ${status.reason}"
        is MapCapabilityStatus.Unsupported -> "Unsupported: ${status.reason}"
        MapCapabilityStatus.Unknown -> "未宣言（長押しドラッグで動作）"
    }
}

@Composable
private fun StatusPanel(
    position: () -> GeoPointInterface,
    travelledMeters: () -> Double,
    trailCount: () -> Int,
    providerName: String,
    dragCapability: String,
) {
    Column(
        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = "座標 ${formatPosition(position())}",
            style = MaterialTheme.typography.bodySmall,
            maxLines = 1,
        )
        Text(
            text = "軌跡 ${trailCount()}点 / 走行 " +
                String.format(Locale.US, "%.0fm", travelledMeters()) +
                " / 全長 " + String.format(Locale.US, "%.0fm", ROUTE_TOTAL_METERS),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = "$providerName / ドラッグ: $dragCapability",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
fun DragAndTrackScreen(modifier: Modifier = Modifier) {
    var useOpenMobileMaps by remember { mutableStateOf(false) }
    var isPlaying by remember { mutableStateOf(false) }
    var speedMps by remember { mutableDoubleStateOf(SPEED_OPTIONS[1].second) }
    var tapMoveMode by remember { mutableStateOf(false) }
    var isDragging by remember { mutableStateOf(false) }
    var travelledMeters by remember { mutableDoubleStateOf(0.0) }
    var trailCount by remember { mutableIntStateOf(0) }

    val mapLibreState = rememberMapLibreMapViewState(
        cameraPosition = INITIAL_CAMERA,
        mapDesign = MapLibreDesign.OsmBrightJa,
    )
    val openMobileMapsState = rememberOpenMobileMapsMapViewState(
        cameraPosition = INITIAL_CAMERA,
        mapDesign = OpenMobileMapsDesign.OpenStreetMapJapan,
    )

    val trailState = remember {
        PolylineState(
            points = emptyList(),
            id = "gps-trail",
            strokeColor = Color(0xFF1E88E5),
            strokeWidth = 4.dp,
            geodesic = false,
            clickable = false,
            zIndex = 1,
        )
    }

    fun appendTrail(point: GeoPoint) {
        if (trailState.points.size >= MAX_TRAIL_POINTS) return
        val last = trailState.points.lastOrNull()
        if (last != null && distanceMeters(last, point) < TRAIL_STEP_METERS) return
        trailState.points = trailState.points + point
        trailCount = trailState.points.size
    }

    fun clearTrail() {
        trailState.points = emptyList()
        trailCount = 0
    }

    // draggable / onDragStart / onDrag / onDragEnd は 1.3.1 の MarkerState に揃っている。
    // コールバックは MarkerState 自身を引数に受け取り、移動後の座標は state.position から読む。
    val markerState = remember {
        MarkerState(
            position = ROUTE.first(),
            id = "gps-presenter",
            icon = ColorDefaultIcon(
                fillColor = Color(0xFFFF6D00),
                strokeColor = Color.White,
                strokeWidth = 2.dp,
                scale = 1.15f,
                label = "GPS",
            ),
            clickable = true,
            draggable = true,
            onDragStart = { state ->
                isDragging = true
                isPlaying = false
                state.animate(null)
            },
            onDrag = { state ->
                appendTrail(GeoPoint(state.position.latitude, state.position.longitude))
            },
            onDragEnd = { state ->
                isDragging = false
                appendTrail(GeoPoint(state.position.latitude, state.position.longitude))
            },
        )
    }

    // 擬似 GPS。フレーム時刻で進めた距離から座標を引き、MarkerState.position を書き換える。
    // 軌跡は一定距離ごとに 1 点だけ足すので、点列が細かくなりすぎない。
    LaunchedEffect(isPlaying, speedMps) {
        if (!isPlaying) return@LaunchedEffect
        var lastFrameNanos = 0L
        while (true) {
            withFrameNanos { frameNanos ->
                if (lastFrameNanos != 0L) {
                    val deltaSeconds =
                        ((frameNanos - lastFrameNanos) / 1_000_000_000.0).coerceAtMost(0.1)
                    travelledMeters = wrapDistance(travelledMeters + speedMps * deltaSeconds)
                    val next = positionAt(travelledMeters)
                    markerState.position = next
                    appendTrail(next)
                }
                lastFrameNanos = frameNanos
            }
        }
    }

    // ドラッグ中は地図のクリックでマーカーを動かさない（タップ移動モードの誤爆を防ぐ）
    fun handleMapClick(point: GeoPoint) {
        if (!tapMoveMode || isDragging) return
        isPlaying = false
        markerState.position = point
        travelledMeters = 0.0
        appendTrail(point)
    }

    val mapContent: @Composable MapViewScope.() -> Unit = {
        if (trailState.points.size >= 2) {
            Polyline(state = trailState)
        }
        Marker(state = markerState)
    }

    // 切り替え先に、いま見ていたカメラ位置を引き継ぐ
    LaunchedEffect(useOpenMobileMaps) {
        if (useOpenMobileMaps) {
            openMobileMapsState.moveCameraTo(mapLibreState.cameraPosition)
        } else {
            mapLibreState.moveCameraTo(openMobileMapsState.cameraPosition)
        }
    }

    val dragCapability = if (useOpenMobileMaps) {
        dragCapabilityLabel(openMobileMapsState)
    } else {
        dragCapabilityLabel(mapLibreState)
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
                .padding(8.dp)
                .fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
            tonalElevation = 2.dp,
            shadowElevation = 4.dp,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                StatusPanel(
                    position = { markerState.position },
                    travelledMeters = { travelledMeters },
                    trailCount = { trailCount },
                    providerName = if (useOpenMobileMaps) "Open Mobile Maps" else "MapLibre",
                    dragCapability = dragCapability,
                )
                Button(
                    onClick = {
                        isPlaying = false
                        useOpenMobileMaps = !useOpenMobileMaps
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    contentPadding = DRAG_BUTTON_PADDING,
                ) {
                    Text(
                        if (useOpenMobileMaps) "MapLibre へ" else "OMM へ",
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                    )
                }
            }
        }

        Surface(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(12.dp)
                .fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
            tonalElevation = 2.dp,
            shadowElevation = 4.dp,
        ) {
            Column(modifier = Modifier.padding(12.dp)) {
                Text(
                    text = "擬似 GPS（東京駅→皇居外苑→日比谷→有楽町→東京駅）",
                    style = MaterialTheme.typography.bodySmall,
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Button(
                        onClick = { isPlaying = !isPlaying },
                        modifier = Modifier.weight(1f),
                        contentPadding = DRAG_BUTTON_PADDING,
                        colors = selectionButtonColors(isPlaying),
                    ) {
                        Text(
                            if (isPlaying) "停止" else "再生",
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1,
                        )
                    }
                    Button(
                        onClick = {
                            isPlaying = false
                            travelledMeters = 0.0
                            markerState.position = ROUTE.first()
                            clearTrail()
                            mapLibreState.moveCameraTo(
                                mapLibreState.cameraPosition.copy(position = ROUTE.first()),
                            )
                            openMobileMapsState.moveCameraTo(
                                openMobileMapsState.cameraPosition.copy(position = ROUTE.first()),
                            )
                        },
                        modifier = Modifier.weight(1f),
                        contentPadding = DRAG_BUTTON_PADDING,
                    ) {
                        Text(
                            "リセット",
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1,
                        )
                    }
                    Button(
                        onClick = { clearTrail() },
                        modifier = Modifier.weight(1.2f),
                        contentPadding = DRAG_BUTTON_PADDING,
                    ) {
                        Text(
                            "軌跡クリア",
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1,
                        )
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    SPEED_OPTIONS.forEach { (label, speed) ->
                        Button(
                            onClick = {
                                isPlaying = false
                                speedMps = speed
                            },
                            modifier = Modifier.weight(1f),
                            contentPadding = DRAG_BUTTON_PADDING,
                            colors = selectionButtonColors(speedMps == speed),
                        ) {
                            Text(
                                "$label ${speed.toInt()}m/s",
                                style = MaterialTheme.typography.labelMedium,
                                maxLines = 1,
                            )
                        }
                    }
                }

                Button(
                    onClick = { tapMoveMode = !tapMoveMode },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp),
                    contentPadding = DRAG_BUTTON_PADDING,
                    colors = selectionButtonColors(tapMoveMode),
                ) {
                    Text(
                        if (tapMoveMode) "タップ移動 ON" else "タップ移動 OFF",
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                    )
                }
                Text(
                    text = "長押しでマーカーをドラッグ。ドラッグ非対応のプロバイダでは" +
                        "「タップ移動」で代用できます（現在: ${if (isDragging) "ドラッグ中" else "待機"}）。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
        }
    }
}

private val DRAG_BUTTON_PADDING = PaddingValues(horizontal = 6.dp, vertical = 6.dp)
