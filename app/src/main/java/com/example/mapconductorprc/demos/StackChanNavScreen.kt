package com.example.mapconductorprc.demos

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonColors
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mapconductor.compose.MapViewScope
import com.mapconductor.compose.marker.Marker
import com.mapconductor.compose.polyline.Polyline
import com.mapconductor.core.features.GeoPoint
import com.mapconductor.core.features.GeoRectBounds
import com.mapconductor.core.map.MapCameraPosition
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
import kotlin.math.roundToInt

// 現在地はデモ用に東京駅へ固定する。実機では DeviceLocationSource の値を差し込む。
private val SIMULATED_CURRENT = GeoPoint(35.681236, 139.767125)
private val INITIAL_DESTINATION = GeoPoint(35.658581, 139.745433)
private const val INITIAL_DESTINATION_NAME = "東京タワー"

private val INITIAL_CAMERA = MapCameraPosition(
    position = GeoPoint(35.6699, 139.7563),
    zoom = 13.8,
)

private const val FIT_BOUNDS_PADDING_PX = 120

private val NAV_ACCENT = Color(0xFF1E88E5)
private val DESTINATION_RED = Color(0xFFC62828)
private val CURRENT_GREEN = Color(0xFF2E7D32)

private fun formatCoordinatePair(point: GeoPoint): String =
    String.format(Locale.US, "%.5f, %.5f", point.latitude, point.longitude)

private fun formatDegrees(value: Double): String =
    String.format(Locale.US, "%.1f°", value)

@Composable
private fun toggleButtonColors(active: Boolean): ButtonColors =
    if (active) {
        ButtonDefaults.buttonColors()
    } else {
        ButtonDefaults.buttonColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }

@Composable
fun StackChanNavScreen(modifier: Modifier = Modifier) {
    var useOpenMobileMaps by remember { mutableStateOf(false) }
    var destination by remember { mutableStateOf(INITIAL_DESTINATION) }
    var destinationName by remember { mutableStateOf(INITIAL_DESTINATION_NAME) }
    var headingDegrees by remember { mutableFloatStateOf(0f) }
    var sentSeq by remember { mutableIntStateOf(0) }
    var sentJson by remember { mutableStateOf<String?>(null) }
    var lastAck by remember { mutableStateOf<StackChanAck?>(null) }

    val mapLibreState = rememberMapLibreMapViewState(
        cameraPosition = INITIAL_CAMERA,
        mapDesign = MapLibreDesign.OsmBrightJa,
    )
    val openMobileMapsState = rememberOpenMobileMapsMapViewState(
        cameraPosition = INITIAL_CAMERA,
        mapDesign = OpenMobileMapsDesign.OpenStreetMapJapan,
    )
    val activeState: MapViewStateInterface<*> =
        if (useOpenMobileMaps) openMobileMapsState else mapLibreState

    val command = buildStackChanNavCommand(
        current = SIMULATED_CURRENT,
        destination = destination,
        destinationName = destinationName,
        headingDegrees = headingDegrees.toDouble(),
    )

    fun fitBothPoints() {
        val bounds = GeoRectBounds()
        bounds.extend(SIMULATED_CURRENT)
        bounds.extend(destination)
        activeState.fitBounds(bounds, padding = FIT_BOUNDS_PADDING_PX)
    }

    LaunchedEffect(destination) {
        fitBothPoints()
    }

    // 切り替え先に、いま見ていたカメラ位置を引き継ぐ
    LaunchedEffect(useOpenMobileMaps) {
        if (useOpenMobileMaps) {
            openMobileMapsState.moveCameraTo(mapLibreState.cameraPosition)
        } else {
            mapLibreState.moveCameraTo(openMobileMapsState.cameraPosition)
        }
    }

    fun handleMapClick(point: GeoPoint) {
        destination = point
        destinationName = "タップ地点"
    }

    val currentMarker = remember {
        MarkerState(
            position = SIMULATED_CURRENT,
            id = "stackchan-current",
            icon = ColorDefaultIcon(
                fillColor = CURRENT_GREEN,
                strokeColor = Color.White,
                strokeWidth = 2.dp,
                label = "自",
                labelTextColor = Color.White,
                labelTextSize = 13.sp,
            ),
            clickable = false,
        )
    }
    val destinationMarker = remember(destination) {
        MarkerState(
            position = destination,
            id = "stackchan-destination",
            icon = ColorDefaultIcon(
                fillColor = DESTINATION_RED,
                strokeColor = Color.White,
                strokeWidth = 2.dp,
                label = "至",
                labelTextColor = Color.White,
                labelTextSize = 13.sp,
            ),
            clickable = false,
        )
    }
    val navPoints = remember(destination) {
        listOf(SIMULATED_CURRENT, destination)
    }
    val lineCasing = remember(destination) {
        PolylineState(
            points = navPoints,
            id = "stackchan-nav-casing",
            strokeColor = Color.White,
            strokeWidth = 9.dp,
            zIndex = 1,
        )
    }
    val line = remember(destination) {
        PolylineState(
            points = navPoints,
            id = "stackchan-nav-line",
            strokeColor = NAV_ACCENT,
            strokeWidth = 5.dp,
            zIndex = 2,
        )
    }

    val mapContent: @Composable MapViewScope.() -> Unit = {
        Polyline(lineCasing)
        Polyline(line)
        Marker(currentMarker)
        Marker(destinationMarker)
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
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
            tonalElevation = 2.dp,
            shadowElevation = 4.dp,
        ) {
            Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                Text(
                    text = if (useOpenMobileMaps) "Open Mobile Maps" else "MapLibre",
                    style = MaterialTheme.typography.titleSmall,
                )
                Text(
                    text = "地図をタップして目的地を設定",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = "現在地（デモ固定）: ${formatCoordinatePair(SIMULATED_CURRENT)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        Surface(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(8.dp)
                .fillMaxWidth()
                .heightIn(max = 380.dp),
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
            tonalElevation = 3.dp,
            shadowElevation = 6.dp,
        ) {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 12.dp, vertical = 10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    VirtualStackChan(
                        panDegrees = command.panDegrees,
                        tiltDegrees = command.tiltDegrees,
                        modifier = Modifier.size(104.dp),
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = destinationName,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = "方位 ${formatDegrees(command.bearingDegrees)} " +
                                "(${command.direction.label} / ${command.direction.englishLabel})",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Text(
                            text = "相対 ${formatDegrees(command.relativeDegrees)} / " +
                                "距離 ${formatNavDistance(command.distanceMeters)}",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Text(
                            text = "Pan ${formatDegrees(command.panDegrees)} / " +
                                "Tilt ${formatDegrees(command.tiltDegrees)}" +
                                if (isPanReachable(command.relativeDegrees)) "" else "（±90° でクランプ）",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Text(
                            text = "目的地 ${formatCoordinatePair(destination)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                Text(
                    text = "端末の向き（コンパス方位）: ${headingDegrees.roundToInt()}°",
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(top = 6.dp),
                )
                Slider(
                    value = headingDegrees,
                    onValueChange = { value -> headingDegrees = value },
                    valueRange = 0f..360f,
                    steps = 23,
                )

                Text(
                    text = "「${command.speech}」",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.primary,
                )

                Text(
                    text = "次に送る JSON（seq = ${sentSeq + 1} / モック）",
                    style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier.padding(top = 8.dp),
                )
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 2.dp),
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
                ) {
                    Text(
                        text = command.toJson(seq = sentSeq + 1),
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontFamily = FontFamily.Monospace,
                            fontSize = 10.sp,
                        ),
                        maxLines = 4,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(8.dp),
                    )
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Button(
                        onClick = {
                            val nextSeq = sentSeq + 1
                            sentJson = command.toJson(seq = nextSeq)
                            lastAck = parseStackChanAck(
                                String.format(
                                    Locale.US,
                                    "{\"type\":\"ack\",\"seq\":%d,\"pan\":%.1f,\"tilt\":%.1f}",
                                    nextSeq,
                                    command.panDegrees.roundToInt().toDouble(),
                                    command.tiltDegrees.roundToInt().toDouble(),
                                ),
                            )
                            sentSeq = nextSeq
                        },
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                    ) {
                        Text(
                            "JSON 送信",
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1,
                        )
                    }
                    Button(
                        onClick = {
                            destination = INITIAL_DESTINATION
                            destinationName = INITIAL_DESTINATION_NAME
                        },
                        modifier = Modifier.weight(1f),
                        colors = toggleButtonColors(active = false),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                    ) {
                        Text(
                            "目的地リセット",
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1,
                        )
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Button(
                        onClick = { useOpenMobileMaps = !useOpenMobileMaps },
                        modifier = Modifier.weight(1f),
                        colors = toggleButtonColors(active = false),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                    ) {
                        Text(
                            text = if (useOpenMobileMaps) "MapLibre へ" else "OMM へ",
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1,
                        )
                    }
                    Button(
                        onClick = { fitBothPoints() },
                        modifier = Modifier.weight(1f),
                        colors = toggleButtonColors(active = false),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                    ) {
                        Text(
                            "現在地と目的地を表示",
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1,
                        )
                    }
                }

                sentJson?.let { json ->
                    Text(
                        text = "送信ログ（双方向）",
                        style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                    Text(
                        text = "TX #$sentSeq → M5Stack: $json",
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    lastAck?.let { ack ->
                        Text(
                            text = "RX #${ack.seq} ← ack: pan ${formatDegrees(ack.panDegrees)} / " +
                                "tilt ${formatDegrees(ack.tiltDegrees)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = CURRENT_GREEN,
                        )
                    }
                }

                Text(
                    text = "現在地はデモ用に東京駅へ固定しています。実機では位置情報の値を差し込んでください。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
        }
    }
}

/**
 * 仮想ｽﾀｯｸﾁｬﾝ。真上から見たヘッドを Pan 角で回し、Tilt 角は首の傾きとして表示する。
 */
@Composable
private fun VirtualStackChan(
    panDegrees: Double,
    tiltDegrees: Double,
    modifier: Modifier = Modifier,
) {
    val bodyColor = MaterialTheme.colorScheme.surfaceVariant
    val headColor = Color(0xFFF5F5F5)
    val outlineColor = MaterialTheme.colorScheme.outline
    val eyeColor = Color(0xFF263238)
    val accent = NAV_ACCENT
    val tiltRatio = (tiltDegrees / TILT_LIMIT_DEGREES).toFloat().coerceIn(0f, 1f)

    Canvas(modifier = modifier) {
        val width = size.width
        val height = size.height
        val centerX = width / 2f
        val headCenter = Offset(centerX, height * 0.36f)
        val headRadius = width * 0.23f

        // 首（チルトの傾きを横方向のオフセットで表現）
        val neckTop = Offset(
            centerX + width * 0.12f * tiltRatio,
            headCenter.y + headRadius * 0.72f,
        )
        drawLine(
            color = outlineColor,
            start = neckTop,
            end = Offset(centerX, height * 0.66f),
            strokeWidth = width * 0.05f,
        )

        // 胴体
        drawRoundRect(
            color = bodyColor,
            topLeft = Offset(width * 0.20f, height * 0.64f),
            size = Size(width * 0.60f, height * 0.30f),
            cornerRadius = CornerRadius(width * 0.14f),
        )
        drawCircle(
            color = accent,
            radius = width * 0.035f,
            center = Offset(centerX, height * 0.80f),
        )

        // ヘッドは Pan 角ぶん回転。0° で画面上（北）を向く。
        rotate(degrees = panDegrees.toFloat(), pivot = headCenter) {
            drawCircle(
                color = headColor,
                radius = headRadius,
                center = headCenter,
            )
            drawCircle(
                color = outlineColor,
                radius = headRadius,
                center = headCenter,
                style = androidx.compose.ui.graphics.drawscope.Stroke(width = width * 0.012f),
            )

            // 顔（前方 = 上）: 目 2 つと鼻先の三角
            val eyeRadius = width * 0.026f
            val eyeY = headCenter.y - headRadius * 0.30f
            drawCircle(eyeColor, eyeRadius, Offset(headCenter.x - headRadius * 0.34f, eyeY))
            drawCircle(eyeColor, eyeRadius, Offset(headCenter.x + headRadius * 0.34f, eyeY))

            val nose = Path().apply {
                moveTo(headCenter.x, headCenter.y - headRadius * 1.05f)
                lineTo(headCenter.x - headRadius * 0.18f, headCenter.y - headRadius * 0.62f)
                lineTo(headCenter.x + headRadius * 0.18f, headCenter.y - headRadius * 0.62f)
                close()
            }
            drawPath(path = nose, color = accent)
        }

        // Pan の可動範囲 ±90° を表す目盛り
        drawLine(
            color = outlineColor,
            start = Offset(width * 0.08f, height * 0.10f),
            end = Offset(width * 0.92f, height * 0.10f),
            strokeWidth = width * 0.008f,
        )
        listOf(0.08f, 0.5f, 0.92f).forEach { x ->
            drawLine(
                color = outlineColor,
                start = Offset(width * x, height * 0.06f),
                end = Offset(width * x, height * 0.14f),
                strokeWidth = width * 0.008f,
            )
        }
    }
}
