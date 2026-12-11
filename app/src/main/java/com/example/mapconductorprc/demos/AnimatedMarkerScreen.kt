package com.example.mapconductorprc.demos

import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mapconductor.compose.MapViewScope
import com.mapconductor.compose.circle.Circle
import com.mapconductor.compose.marker.Marker
import com.mapconductor.compose.polyline.Polyline
import com.mapconductor.core.circle.CircleState
import com.mapconductor.core.features.GeoPoint
import com.mapconductor.core.features.GeoPointInterface
import com.mapconductor.core.map.MapCameraPosition
import com.mapconductor.core.marker.ColorDefaultIcon
import com.mapconductor.core.marker.MarkerAnimation
import com.mapconductor.core.marker.MarkerState
import com.mapconductor.core.polyline.PolylineState
import com.mapconductor.maplibre.MapLibreDesign
import com.mapconductor.maplibre.MapLibreMapView
import com.mapconductor.maplibre.rememberMapLibreMapViewState
import com.mapconductor.openmobilemaps.OpenMobileMapsDesign
import com.mapconductor.openmobilemaps.OpenMobileMapsMapView
import com.mapconductor.openmobilemaps.rememberOpenMobileMapsMapViewState
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.pow

private val START_POINT = GeoPoint(35.6812, 139.7671)
private val END_POINT = GeoPoint(35.6984, 139.7731)
private val FIXED_POINT = GeoPoint(35.6752, 139.7633)

private val INITIAL_CAMERA = MapCameraPosition(
    position = GeoPoint(35.6868, 139.7682),
    zoom = 13.2,
)

private const val PULSE_PERIOD_MS = 1600L
private const val PULSE_MIN_RADIUS_METERS = 80.0
private const val PULSE_MAX_RADIUS_METERS = 400.0
private val PULSE_COLOR = Color(0xFFE65100)

internal enum class MoveEasing(val label: String) {
    LINEAR("線形"),
    EASE_IN_OUT_CUBIC("EaseInOutCubic"),
    EASE_OUT_CUBIC("EaseOutCubic"),
}

private val MOVE_DURATION_OPTIONS = listOf(
    "2秒" to 2000L,
    "4秒" to 4000L,
)

internal fun applyEasing(easing: MoveEasing, fraction: Float): Float {
    val t = fraction.coerceIn(0f, 1f)
    return when (easing) {
        MoveEasing.LINEAR -> t
        MoveEasing.EASE_IN_OUT_CUBIC ->
            if (t < 0.5f) {
                4f * t.pow(3)
            } else {
                1f - ((-2f * t + 2f).pow(3)) / 2f
            }

        MoveEasing.EASE_OUT_CUBIC -> 1f - (1f - t).pow(3)
    }
}

internal fun lerpGeoPoint(
    from: GeoPointInterface,
    to: GeoPointInterface,
    fraction: Float,
): GeoPoint {
    val t = fraction.coerceIn(0f, 1f).toDouble()
    return GeoPoint(
        from.latitude + (to.latitude - from.latitude) * t,
        from.longitude + (to.longitude - from.longitude) * t,
    )
}

internal fun pulseRadiusMeters(phase: Float): Double {
    val t = phase.coerceIn(0f, 1f).toDouble()
    return PULSE_MIN_RADIUS_METERS + (PULSE_MAX_RADIUS_METERS - PULSE_MIN_RADIUS_METERS) * t
}

internal fun pulseAlpha(phase: Float): Float =
    0.35f * (1f - phase.coerceIn(0f, 1f))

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

@Composable
private fun StatusPanel(
    position: () -> GeoPointInterface,
    standardAnimation: () -> MarkerAnimation?,
    lastEvent: () -> String,
    moveProgress: () -> Float,
    isMoving: () -> Boolean,
    pulseEnabled: () -> Boolean,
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
            text = "標準 ${standardAnimation()?.name ?: "なし"} / 直近 ${lastEvent()}",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2,
        )
        Text(
            text = "移動 ${if (isMoving()) "実行中 " + String.format(Locale.US, "%.0f%%", moveProgress() * 100f) else "停止"} " +
                "/ パルス ${if (pulseEnabled()) "ON" else "OFF"}",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
fun AnimatedMarkerScreen(modifier: Modifier = Modifier) {
    var useOpenMobileMaps by remember { mutableStateOf(false) }
    var pulseEnabled by remember { mutableStateOf(false) }
    var isMoving by remember { mutableStateOf(false) }
    var moveProgress by remember { mutableFloatStateOf(0f) }
    var moveEasing by remember { mutableStateOf(MoveEasing.EASE_IN_OUT_CUBIC) }
    var moveDurationMs by remember { mutableLongStateOf(MOVE_DURATION_OPTIONS[0].second) }
    var targetIsEnd by remember { mutableStateOf(true) }
    var lastEvent by remember { mutableStateOf("なし") }
    var moveJob by remember { mutableStateOf<Job?>(null) }

    val coroutineScope = rememberCoroutineScope()

    val mapLibreState = rememberMapLibreMapViewState(
        cameraPosition = INITIAL_CAMERA,
        mapDesign = MapLibreDesign.OsmBrightJa,
    )
    val openMobileMapsState = rememberOpenMobileMapsMapViewState(
        cameraPosition = INITIAL_CAMERA,
        mapDesign = OpenMobileMapsDesign.OpenStreetMapJapan,
    )

    // 1.3.1 の標準アニメーションは Drop と Bounce の2種のみ（MarkerAnimation）。
    // animation= は追加時の初期アニメーション、animate() は実行中の再トリガー用。
    // パルス・スムーズ移動のように種類が無いものは Compose 側で自作する。
    val markerState = remember {
        MarkerState(
            position = START_POINT,
            id = "animated-marker",
            icon = ColorDefaultIcon(
                fillColor = Color(0xFFE65100),
                strokeColor = Color.White,
                strokeWidth = 2.dp,
                scale = 1.15f,
                label = "移動",
                labelTextColor = Color.White,
                labelTextSize = 15.sp,
                labelStrokeColor = Color.Black,
            ),
            clickable = true,
            onClick = { it.animate(MarkerAnimation.Bounce) },
            onAnimateStart = { state ->
                lastEvent = "${state.id}: ${state.getAnimation()?.name} 開始"
            },
            onAnimateEnd = { state ->
                lastEvent = "${state.id}: ${state.getAnimation()?.name} 終了"
            },
        )
    }

    val fixedMarkerState = remember {
        MarkerState(
            position = FIXED_POINT,
            id = "fixed-drop-marker",
            icon = ColorDefaultIcon(
                fillColor = Color(0xFF1976D2),
                strokeColor = Color.White,
                strokeWidth = 2.dp,
                scale = 1.05f,
                label = "Drop",
                labelTextColor = Color.White,
                labelTextSize = 14.sp,
                labelStrokeColor = Color.Black,
            ),
            animation = MarkerAnimation.Drop,
            clickable = true,
            onClick = { it.animate(MarkerAnimation.Drop) },
            onAnimateStart = { state ->
                lastEvent = "${state.id}: ${state.getAnimation()?.name} 開始"
            },
            onAnimateEnd = { state ->
                lastEvent = "${state.id}: ${state.getAnimation()?.name} 終了"
            },
        )
    }

    val routeState = remember {
        PolylineState(
            points = listOf(START_POINT, END_POINT),
            id = "animated-route",
            strokeColor = Color(0xFF90A4AE).copy(alpha = 0.7f),
            strokeWidth = 3.dp,
            geodesic = false,
            clickable = false,
            zIndex = 1,
        )
    }

    // パルスは標準 API に無いため、広がって消える CircleState のリングで代用する。
    // アイコンを毎フレーム差し替える方法と違い、ビットマップの作り直しが起きない。
    val pulseRingState = remember {
        CircleState(
            center = START_POINT,
            radiusMeters = PULSE_MIN_RADIUS_METERS,
            fillColor = PULSE_COLOR.copy(alpha = 0.35f),
            strokeColor = PULSE_COLOR.copy(alpha = 0.6f),
            strokeWidth = 2.dp,
            id = "pulse-ring",
            clickable = false,
            zIndex = 1,
        )
    }

    LaunchedEffect(pulseEnabled) {
        if (!pulseEnabled) return@LaunchedEffect
        var startNanos = 0L
        while (true) {
            withFrameNanos { frameNanos ->
                if (startNanos == 0L) startNanos = frameNanos
                val elapsedMs = (frameNanos - startNanos) / 1_000_000L
                val phase = ((elapsedMs % PULSE_PERIOD_MS).toFloat() / PULSE_PERIOD_MS.toFloat())
                pulseRingState.center = GeoPoint(
                    markerState.position.latitude,
                    markerState.position.longitude,
                )
                pulseRingState.radiusMeters = pulseRadiusMeters(phase)
                pulseRingState.fillColor = PULSE_COLOR.copy(alpha = pulseAlpha(phase))
                pulseRingState.strokeColor =
                    PULSE_COLOR.copy(alpha = (pulseAlpha(phase) * 1.7f).coerceAtMost(0.6f))
            }
        }
    }

    fun startSmoothMove() {
        moveJob?.cancel()
        val destination = if (targetIsEnd) END_POINT else START_POINT
        val from = GeoPoint(markerState.position.latitude, markerState.position.longitude)
        val easing = moveEasing
        val durationMs = moveDurationMs
        targetIsEnd = !targetIsEnd
        isMoving = true
        moveProgress = 0f
        lastEvent = "スムーズ移動 開始 (${easing.label})"
        moveJob = coroutineScope.launch {
            var startNanos = -1L
            while (true) {
                var finished = false
                withFrameNanos { frameNanos ->
                    if (startNanos < 0L) startNanos = frameNanos
                    val elapsedMs = (frameNanos - startNanos) / 1_000_000L
                    val rawFraction = (elapsedMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
                    val easedFraction = applyEasing(easing, rawFraction)
                    markerState.position = lerpGeoPoint(from, destination, easedFraction)
                    moveProgress = rawFraction
                    finished = rawFraction >= 1f
                }
                if (finished) break
            }
            isMoving = false
            lastEvent = "スムーズ移動 終了 (${easing.label})"
        }
    }

    fun stopSmoothMove() {
        moveJob?.cancel()
        moveJob = null
        isMoving = false
        lastEvent = "スムーズ移動 停止"
    }

    val mapContent: @Composable MapViewScope.() -> Unit = {
        Polyline(state = routeState)
        if (pulseEnabled) {
            Circle(state = pulseRingState)
        }
        Marker(state = fixedMarkerState)
        Marker(state = markerState)
    }

    LaunchedEffect(useOpenMobileMaps) {
        if (useOpenMobileMaps) {
            openMobileMapsState.moveCameraTo(mapLibreState.cameraPosition)
        } else {
            mapLibreState.moveCameraTo(openMobileMapsState.cameraPosition)
        }
    }

    Box(modifier = modifier) {
        if (useOpenMobileMaps) {
            OpenMobileMapsMapView(
                modifier = Modifier.fillMaxSize(),
                state = openMobileMapsState,
                content = mapContent,
            )
        } else {
            MapLibreMapView(
                modifier = Modifier.fillMaxSize(),
                state = mapLibreState,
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
                    standardAnimation = { markerState.getAnimation() },
                    lastEvent = { lastEvent },
                    moveProgress = { moveProgress },
                    isMoving = { isMoving },
                    pulseEnabled = { pulseEnabled },
                )
                Button(
                    onClick = { useOpenMobileMaps = !useOpenMobileMaps },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    contentPadding = ANIM_BUTTON_PADDING,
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
                    text = "標準アニメーションと自作演出の比較",
                    style = MaterialTheme.typography.bodySmall,
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Button(
                        onClick = { markerState.animate(MarkerAnimation.Drop) },
                        modifier = Modifier.weight(1f),
                        contentPadding = ANIM_BUTTON_PADDING,
                    ) {
                        Text("ドロップ", style = MaterialTheme.typography.labelMedium, maxLines = 1)
                    }
                    Button(
                        onClick = { markerState.animate(MarkerAnimation.Bounce) },
                        modifier = Modifier.weight(1f),
                        contentPadding = ANIM_BUTTON_PADDING,
                    ) {
                        Text("バウンス", style = MaterialTheme.typography.labelMedium, maxLines = 1)
                    }
                    Button(
                        onClick = { pulseEnabled = !pulseEnabled },
                        modifier = Modifier.weight(1f),
                        contentPadding = ANIM_BUTTON_PADDING,
                        colors = selectionButtonColors(pulseEnabled),
                    ) {
                        Text(
                            if (pulseEnabled) "パルス ON" else "パルス OFF",
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1,
                        )
                    }
                    Button(
                        onClick = {
                            markerState.animate(null)
                            fixedMarkerState.animate(null)
                            lastEvent = "標準アニメーション停止"
                        },
                        modifier = Modifier.weight(1f),
                        contentPadding = ANIM_BUTTON_PADDING,
                        colors = selectionButtonColors(false),
                    ) {
                        Text("停止", style = MaterialTheme.typography.labelMedium, maxLines = 1)
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Button(
                        onClick = { startSmoothMove() },
                        modifier = Modifier.weight(1f),
                        contentPadding = ANIM_BUTTON_PADDING,
                    ) {
                        Text(
                            if (targetIsEnd) "東京駅へ移動" else "秋葉原へ移動",
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1,
                        )
                    }
                    Button(
                        onClick = { stopSmoothMove() },
                        modifier = Modifier.weight(1f),
                        contentPadding = ANIM_BUTTON_PADDING,
                        colors = selectionButtonColors(false),
                        enabled = isMoving,
                    ) {
                        Text("移動停止", style = MaterialTheme.typography.labelMedium, maxLines = 1)
                    }
                    Button(
                        onClick = {
                            stopSmoothMove()
                            markerState.animate(null)
                            pulseEnabled = false
                            targetIsEnd = true
                            moveProgress = 0f
                            markerState.position = START_POINT
                            lastEvent = "リセット"
                        },
                        modifier = Modifier.weight(1f),
                        contentPadding = ANIM_BUTTON_PADDING,
                        colors = selectionButtonColors(false),
                    ) {
                        Text("リセット", style = MaterialTheme.typography.labelMedium, maxLines = 1)
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp)
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    MoveEasing.entries.forEach { easing ->
                        Button(
                            onClick = { moveEasing = easing },
                            contentPadding = ANIM_BUTTON_PADDING,
                            colors = selectionButtonColors(moveEasing == easing),
                        ) {
                            Text(
                                easing.label,
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1,
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    MOVE_DURATION_OPTIONS.forEach { (label, durationMs) ->
                        Button(
                            onClick = { moveDurationMs = durationMs },
                            modifier = Modifier.weight(1f),
                            contentPadding = ANIM_BUTTON_PADDING,
                            colors = selectionButtonColors(moveDurationMs == durationMs),
                        ) {
                            Text(label, style = MaterialTheme.typography.labelMedium, maxLines = 1)
                        }
                    }
                }

                Text(
                    text = "固定マーカーは Drop で登場。オレンジをタップでバウンス。移動中もプロバイダ切替可。",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        }
    }
}

private val ANIM_BUTTON_PADDING = PaddingValues(horizontal = 4.dp, vertical = 6.dp)
