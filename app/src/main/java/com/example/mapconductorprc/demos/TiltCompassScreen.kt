package com.example.mapconductorprc.demos

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mapconductor.compose.MapViewScope
import com.mapconductor.compose.info.InfoBubble
import com.mapconductor.compose.marker.Marker
import com.mapconductor.core.features.GeoPoint
import com.mapconductor.core.map.AttributionRule
import com.mapconductor.core.map.MapCameraPosition
import com.mapconductor.core.map.MapViewStateInterface
import com.mapconductor.core.marker.ColorDefaultIcon
import com.mapconductor.core.marker.MarkerState
import com.mapconductor.maplibre.MapLibreDesign
import com.mapconductor.maplibre.MapLibreMapView
import com.mapconductor.maplibre.rememberMapLibreMapViewState
import com.mapconductor.openmobilemaps.OpenMobileMapsDesign
import com.mapconductor.openmobilemaps.OpenMobileMapsMapView
import com.mapconductor.openmobilemaps.rememberOpenMobileMapsMapViewState
import java.util.Locale
import kotlin.math.roundToInt

private val TOKYO_STATION = GeoPoint(35.6812, 139.7671)

private val INITIAL_CAMERA = MapCameraPosition(
    position = TOKYO_STATION,
    zoom = 16.0,
    bearing = 0.0,
    tilt = 45.0,
)

internal const val MAX_TILT_DEGREES = 60.0

private const val PRESET_ANIMATION_MS = 900L
private const val COMPASS_RESET_MS = 700L

private const val LIBERTY_STYLE_URL = "https://tiles.openfreemap.org/styles/liberty"

// OpenMapTiles 系の fill-extrusion（建物の高さ）を持つ公開スタイル。
// 既存デモで使う osm-bright-ja には fill-extrusion レイヤーが無いため、
// 3D 建物を見せる用途だけカスタムデザインとして渡す。
private val MAPLIBRE_3D_DESIGN = MapLibreDesign(
    id = "openfreemap-liberty-3d",
    styleJsonURL = LIBERTY_STYLE_URL,
    attributionRules = listOf(
        AttributionRule(attribution = "© OpenStreetMap contributors / OpenFreeMap"),
    ),
)

internal data class TiltPreset(
    val id: String,
    val label: String,
    val zoom: Double,
    val tilt: Double,
    val bearing: Double,
)

internal val TILT_PRESETS: List<TiltPreset> = listOf(
    TiltPreset(
        id = "top-down",
        label = "2D 真上",
        zoom = 15.5,
        tilt = 0.0,
        bearing = 0.0,
    ),
    TiltPreset(
        id = "marunouchi-3d",
        label = "3D 俯瞰（東京駅・丸の内）",
        zoom = 16.0,
        tilt = 55.0,
        bearing = 0.0,
    ),
)

private data class Landmark(
    val id: String,
    val name: String,
    val shortLabel: String,
    val position: GeoPoint,
    val color: Color,
)

private val MARUNOUCHI_LANDMARKS = listOf(
    Landmark("tokyo-station", "東京駅", "東京", GeoPoint(35.6812, 139.7671), Color(0xFFE60012)),
    Landmark("marunouchi-building", "丸ビル", "丸ビル", GeoPoint(35.6814, 139.7639), Color(0xFF1565C0)),
    Landmark("kitte", "KITTE", "KITTE", GeoPoint(35.6797, 139.7649), Color(0xFF2E7D32)),
)

/**
 * bearing を 0〜360 に正規化する。
 * Kotlin の Double.mod は除数の符号に合わせるため、負の角度でも 0〜360 に収まる。
 */
internal fun normalizeBearing(degrees: Double): Double {
    if (!degrees.isFinite()) return 0.0
    return degrees.mod(360.0)
}

/** チルトを 0〜60° に正規化する。 */
internal fun normalizeTilt(degrees: Double): Double {
    if (!degrees.isFinite()) return 0.0
    return degrees.coerceIn(0.0, MAX_TILT_DEGREES)
}

/**
 * コンパスの針の回転角（Compose の rotate は時計回りが正）。
 * bearing は「地図の上端が向いている方位」なので、北の針は -bearing 回転させる。
 * 例: bearing = 90（東が上）なら北は画面左 → 270°。
 */
internal fun compassNeedleRotation(bearing: Double): Float =
    normalizeBearing(-normalizeBearing(bearing)).toFloat()

/** 現在の bearing から時計回りに delta 度回した bearing を返す。 */
internal fun rotateBearingBy(current: Double, delta: Double): Double =
    normalizeBearing(normalizeBearing(current) + delta)

@Composable
fun TiltCompassScreen(modifier: Modifier = Modifier) {
    var useOpenMobileMaps by remember { mutableStateOf(false) }
    var use3dBuildings by remember { mutableStateOf(true) }
    var selectedMarker by remember { mutableStateOf<MarkerState?>(null) }
    var lastRequest by remember { mutableStateOf<MapCameraPosition?>(null) }

    var tiltSlider by remember { mutableFloatStateOf(INITIAL_CAMERA.tilt.toFloat()) }
    var bearingSlider by remember { mutableFloatStateOf(INITIAL_CAMERA.bearing.toFloat()) }
    var isSliding by remember { mutableStateOf(false) }

    val mapLibreState = rememberMapLibreMapViewState(
        cameraPosition = INITIAL_CAMERA,
        mapDesign = MAPLIBRE_3D_DESIGN,
    )
    val openMobileMapsState = rememberOpenMobileMapsMapViewState(
        cameraPosition = INITIAL_CAMERA,
        mapDesign = OpenMobileMapsDesign.OpenStreetMapJapan,
    )

    val activeState: MapViewStateInterface<*> =
        if (useOpenMobileMaps) openMobileMapsState else mapLibreState
    val camera = activeState.cameraPosition

    // 3D 建物スタイルは MapLibre だけで意味を持つ（OMM はラスタータイル）。
    // mapDesignType の setter は毎回スタイルを読み直すので、id が変わるときだけ差し替える。
    LaunchedEffect(use3dBuildings) {
        val design = if (use3dBuildings) MAPLIBRE_3D_DESIGN else MapLibreDesign.OsmBrightJa
        if (mapLibreState.mapDesignType.id != design.id) {
            mapLibreState.mapDesignType = design
        }
    }

    // ジェスチャで地図を回したときもスライダーとコンパスが追従する。
    // ドラッグ中は moveCameraTo の結果が返ってくる前の値で上書きしない。
    LaunchedEffect(useOpenMobileMaps, camera.tilt, camera.bearing) {
        if (!isSliding) {
            tiltSlider = camera.tilt.toFloat()
            bearingSlider = camera.bearing.toFloat()
        }
    }

    // 切り替え先に、いま見ていたカメラ位置を引き継ぐ
    LaunchedEffect(useOpenMobileMaps) {
        if (useOpenMobileMaps) {
            openMobileMapsState.moveCameraTo(mapLibreState.cameraPosition)
        } else {
            mapLibreState.moveCameraTo(openMobileMapsState.cameraPosition)
        }
    }

    fun applyCamera(
        tilt: Double,
        bearing: Double,
        zoom: Double,
        animate: Boolean,
    ) {
        val target = camera.copy(
            zoom = zoom,
            tilt = normalizeTilt(tilt),
            bearing = normalizeBearing(bearing),
        )
        lastRequest = target
        activeState.moveCameraTo(
            target,
            durationMillis = if (animate) PRESET_ANIMATION_MS else 0L,
        )
    }

    val markers = remember {
        MARUNOUCHI_LANDMARKS.map { landmark ->
            MarkerState(
                position = landmark.position,
                id = landmark.id,
                icon = ColorDefaultIcon(
                    fillColor = landmark.color,
                    strokeColor = Color.White,
                    strokeWidth = 2.dp,
                    label = landmark.shortLabel,
                    labelTextColor = Color.White,
                    labelTextSize = 12.sp,
                    labelStrokeColor = Color.Black,
                ),
                onClick = { clicked -> selectedMarker = clicked },
            )
        }
    }

    val mapContent: @Composable MapViewScope.() -> Unit = {
        markers.forEach { marker -> Marker(marker) }

        selectedMarker?.let { marker ->
            val landmark = MARUNOUCHI_LANDMARKS.firstOrNull { it.id == marker.id }
            InfoBubble(marker = marker) {
                Column {
                    Text(landmark?.name ?: "地点", fontWeight = FontWeight.Bold)
                    Text(
                        String.format(
                            Locale.US,
                            "%.5f, %.5f",
                            marker.position.latitude,
                            marker.position.longitude,
                        ),
                    )
                }
            }
        }
    }

    Box(modifier = modifier) {
        if (useOpenMobileMaps) {
            OpenMobileMapsMapView(
                modifier = Modifier.fillMaxSize(),
                state = openMobileMapsState,
                onMapClick = { selectedMarker = null },
                content = mapContent,
            )
        } else {
            MapLibreMapView(
                modifier = Modifier.fillMaxSize(),
                state = mapLibreState,
                onMapClick = { selectedMarker = null },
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
            Row(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (useOpenMobileMaps) "Open Mobile Maps" else "MapLibre",
                        style = MaterialTheme.typography.titleSmall,
                    )
                    Text(
                        text = String.format(
                            Locale.US,
                            "tilt %.1f° / bearing %.1f° / zoom %.2f",
                            camera.tilt,
                            camera.bearing,
                            camera.zoom,
                        ),
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Text(
                        text = if (useOpenMobileMaps) {
                            "チルト: 疑似（ビューを X 軸回転）"
                        } else {
                            "チルト: ネイティブ pitch"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = when {
                            useOpenMobileMaps -> "建物: ラスター（3D 建物なし）"
                            use3dBuildings -> "建物: fill-extrusion（3D）"
                            else -> "建物: フラット（3D OFF）"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    lastRequest?.let { request ->
                        Text(
                            text = String.format(
                                Locale.US,
                                "要求 tilt %.1f° / bearing %.1f° → 実測 tilt %.1f° / bearing %.1f°",
                                request.tilt,
                                request.bearing,
                                camera.tilt,
                                camera.bearing,
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
                CompassButton(
                    bearing = camera.bearing,
                    onClick = {
                        val target = camera.copy(bearing = 0.0, tilt = 0.0)
                        lastRequest = target
                        activeState.moveCameraTo(target, durationMillis = COMPASS_RESET_MS)
                    },
                )
            }
        }

        Surface(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(12.dp),
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
            tonalElevation = 2.dp,
            shadowElevation = 4.dp,
        ) {
            Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                Text(
                    text = "チルト: ${tiltSlider.roundToInt()}°（0〜60°）",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Slider(
                    value = tiltSlider,
                    onValueChange = { value ->
                        isSliding = true
                        tiltSlider = value
                        applyCamera(
                            tilt = value.toDouble(),
                            bearing = bearingSlider.toDouble(),
                            zoom = camera.zoom,
                            animate = false,
                        )
                    },
                    onValueChangeFinished = {
                        isSliding = false
                    },
                    valueRange = 0f..MAX_TILT_DEGREES.toFloat(),
                    steps = 11,
                )
                Text(
                    text = "ベアリング: ${bearingSlider.roundToInt()}°（0〜360°）",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Slider(
                    value = bearingSlider,
                    onValueChange = { value ->
                        isSliding = true
                        bearingSlider = value
                        applyCamera(
                            tilt = tiltSlider.toDouble(),
                            bearing = value.toDouble(),
                            zoom = camera.zoom,
                            animate = false,
                        )
                    },
                    onValueChangeFinished = {
                        isSliding = false
                    },
                    valueRange = 0f..360f,
                    steps = 23,
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    TILT_PRESETS.forEach { preset ->
                        Button(
                            onClick = {
                                applyCamera(
                                    tilt = preset.tilt,
                                    bearing = preset.bearing,
                                    zoom = preset.zoom,
                                    animate = true,
                                )
                            },
                            modifier = Modifier.weight(1f),
                            contentPadding = TILT_BUTTON_PADDING,
                        ) {
                            Text(
                                preset.label,
                                style = MaterialTheme.typography.labelMedium,
                                maxLines = 2,
                            )
                        }
                    }
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Button(
                        onClick = {
                            applyCamera(
                                tilt = camera.tilt,
                                bearing = rotateBearingBy(camera.bearing, 90.0),
                                zoom = camera.zoom,
                                animate = true,
                            )
                        },
                        modifier = Modifier.weight(1.1f),
                        contentPadding = TILT_BUTTON_PADDING,
                    ) {
                        Text(
                            "90° 回転",
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1,
                        )
                    }
                    Button(
                        onClick = { useOpenMobileMaps = !useOpenMobileMaps },
                        modifier = Modifier.weight(1.3f),
                        contentPadding = TILT_BUTTON_PADDING,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.surfaceVariant,
                            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        ),
                    ) {
                        Text(
                            if (useOpenMobileMaps) "MapLibre へ" else "OMM へ",
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1,
                        )
                    }
                    Button(
                        onClick = { use3dBuildings = !use3dBuildings },
                        enabled = !useOpenMobileMaps,
                        modifier = Modifier.weight(1.2f),
                        contentPadding = TILT_BUTTON_PADDING,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.surfaceVariant,
                            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        ),
                    ) {
                        Text(
                            if (use3dBuildings) "3D 建物 OFF" else "3D 建物 ON",
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1,
                        )
                    }
                }
                Text(
                    text = "コンパスをタップすると bearing 0°・チルト 0° へ戻ります。" +
                        "スライダーは地図ジェスチャにも追従します。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
        }
    }
}

@Composable
private fun CompassButton(
    bearing: Double,
    onClick: () -> Unit,
) {
    val needleRotation = compassNeedleRotation(bearing)
    val ringColor = MaterialTheme.colorScheme.outlineVariant
    val tickColor = MaterialTheme.colorScheme.onSurfaceVariant
    val southColor = MaterialTheme.colorScheme.onSurfaceVariant
    val northColor = Color(0xFFD32F2F)
    val centerColor = MaterialTheme.colorScheme.surface

    Surface(
        modifier = Modifier
            .size(96.dp)
            .clickable(onClickLabel = "北向き・チルト0°に戻す", onClick = onClick),
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, ringColor),
        tonalElevation = 3.dp,
        shadowElevation = 6.dp,
    ) {
        Canvas(modifier = Modifier.fillMaxSize().padding(6.dp)) {
            val center = Offset(size.width / 2f, size.height / 2f)
            val radius = size.minDimension / 2f

            drawCircle(
                color = ringColor,
                radius = radius - 1.dp.toPx(),
                center = center,
                style = Stroke(width = 1.5.dp.toPx()),
            )
            listOf(0f, 90f, 180f, 270f).forEach { degrees ->
                rotate(degrees = degrees, pivot = center) {
                    drawLine(
                        color = tickColor,
                        start = Offset(center.x, center.y - radius + 2.dp.toPx()),
                        end = Offset(center.x, center.y - radius + 8.dp.toPx()),
                        strokeWidth = 2.dp.toPx(),
                    )
                }
            }

            rotate(degrees = needleRotation, pivot = center) {
                val southPath = Path().apply {
                    moveTo(center.x, center.y + radius * 0.72f)
                    lineTo(center.x + radius * 0.20f, center.y)
                    lineTo(center.x, center.y - radius * 0.06f)
                    lineTo(center.x - radius * 0.20f, center.y)
                    close()
                }
                drawPath(path = southPath, color = southColor)

                val northPath = Path().apply {
                    moveTo(center.x, center.y - radius * 0.72f)
                    lineTo(center.x + radius * 0.20f, center.y)
                    lineTo(center.x, center.y + radius * 0.06f)
                    lineTo(center.x - radius * 0.20f, center.y)
                    close()
                }
                drawPath(path = northPath, color = northColor)
            }

            drawCircle(color = centerColor, radius = 3.dp.toPx(), center = center)
        }
    }
}

private val TILT_BUTTON_PADDING = PaddingValues(horizontal = 4.dp, vertical = 6.dp)
