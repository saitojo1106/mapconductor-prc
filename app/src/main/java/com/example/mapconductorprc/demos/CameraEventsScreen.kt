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
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mapconductor.compose.MapViewScope
import com.mapconductor.compose.info.InfoBubble
import com.mapconductor.compose.marker.Marker
import com.mapconductor.core.features.GeoPoint
import com.mapconductor.core.features.GeoRectBounds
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

private val TOKYO_STATION = GeoPoint(35.6812, 139.7671)
private val SHIBUYA_STATION = GeoPoint(35.6580, 139.7016)
private val ASAKUSA_STATION = GeoPoint(35.7101, 139.8107)
private val SHINJUKU_STATION = GeoPoint(35.6895, 139.6917)

private val INITIAL_CAMERA = MapCameraPosition(
    position = TOKYO_STATION,
    zoom = 13.5,
)

private const val PRESET_ANIMATION_MS = 1200L
private const val ADJUST_ANIMATION_MS = 600L
private const val FIT_BOUNDS_PADDING_PX = 48

private class PresetPoint(
    val id: String,
    val name: String,
    val shortLabel: String,
    val point: GeoPoint,
    val accentColor: Color,
)

private val PRESETS = listOf(
    PresetPoint("preset-tokyo", "東京駅", "東京", TOKYO_STATION, Color(0xFFE60012)),
    PresetPoint("preset-shibuya", "渋谷駅", "渋谷", SHIBUYA_STATION, Color(0xFF1976D2)),
    PresetPoint("preset-asakusa", "浅草駅", "浅草", ASAKUSA_STATION, Color(0xFF2E7D32)),
    PresetPoint("preset-shinjuku", "新宿駅", "新宿", SHINJUKU_STATION, Color(0xFFEF6C00)),
)

private class PresetMarker(
    val preset: PresetPoint,
    val state: MarkerState,
)

private class TappedPin(
    val state: MarkerState,
    val sourceLabel: String,
)

private fun boundsOf(points: List<GeoPoint>): GeoRectBounds {
    val bounds = GeoRectBounds()
    points.forEach { bounds.extend(it) }
    return bounds
}

@Composable
fun CameraEventsScreen(modifier: Modifier = Modifier) {
    var useOpenMobileMaps by remember { mutableStateOf(false) }
    var selectedMarker by remember { mutableStateOf<MarkerState?>(null) }
    val tappedPins = remember { mutableStateListOf<TappedPin>() }
    var tappedPinSeq by remember { mutableIntStateOf(0) }

    var cameraMoveStartCount by remember { mutableIntStateOf(0) }
    var cameraMoveCount by remember { mutableIntStateOf(0) }
    var cameraMoveEndCount by remember { mutableIntStateOf(0) }
    var lastCameraEvent by remember { mutableStateOf("—") }

    val mapLibreState = rememberMapLibreMapViewState(
        cameraPosition = INITIAL_CAMERA,
        mapDesign = MapLibreDesign.OsmBrightJa,
    )
    val openMobileMapsState = rememberOpenMobileMapsMapViewState(
        cameraPosition = INITIAL_CAMERA,
        mapDesign = OpenMobileMapsDesign.OpenStreetMapJapan,
    )

    // いま表示中のプロバイダの State。カメラ操作はすべてこちらへ送る。
    val activeState: MapViewStateInterface<*> =
        if (useOpenMobileMaps) openMobileMapsState else mapLibreState

    val presetMarkers = remember {
        PRESETS.map { preset ->
            PresetMarker(
                preset = preset,
                state = MarkerState(
                    position = preset.point,
                    id = preset.id,
                    icon = ColorDefaultIcon(
                        fillColor = preset.accentColor,
                        strokeColor = Color.White,
                        strokeWidth = 2.dp,
                        label = preset.shortLabel,
                        labelTextColor = Color.White,
                        labelTextSize = 15.sp,
                        labelStrokeColor = Color.Black,
                    ),
                    onClick = { clicked -> selectedMarker = clicked },
                ),
            )
        }
    }

    fun addTappedPin(point: GeoPoint, isLongClick: Boolean) {
        tappedPinSeq += 1
        val seq = tappedPinSeq
        val sourceLabel = if (isLongClick) "長押し" else "タップ"
        tappedPins += TappedPin(
            sourceLabel = sourceLabel,
            state = MarkerState(
                position = point,
                id = "user-pin-$seq",
                extra = seq,
                icon = ColorDefaultIcon(
                    fillColor = if (isLongClick) Color(0xFFC2185B) else Color(0xFF1976D2),
                    strokeColor = Color.White,
                    strokeWidth = 2.dp,
                ),
                onClick = { clicked -> selectedMarker = clicked },
            ),
        )
    }

    // 地図に載せるものはプロバイダに関係なく一度だけ書き、どちらの MapView にも渡す
    val mapContent: @Composable MapViewScope.() -> Unit = {
        presetMarkers.forEach { presetMarker -> Marker(presetMarker.state) }
        tappedPins.forEach { pin -> Marker(pin.state) }

        selectedMarker?.let { marker ->
            val preset = presetMarkers.firstOrNull { it.state.id == marker.id }?.preset
            val tappedPin = tappedPins.firstOrNull { it.state.id == marker.id }
            val title = preset?.name ?: tappedPin?.let { "${it.sourceLabel}で追加 #${(marker.extra as? Int) ?: "?"}" } ?: "マーカー"
            InfoBubble(marker = marker) {
                Column {
                    Text(title)
                    Text(
                        String.format(
                            Locale.US,
                            "%.4f, %.4f",
                            marker.position.latitude,
                            marker.position.longitude,
                        ),
                    )
                }
            }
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

    Box(modifier = modifier) {
        if (useOpenMobileMaps) {
            OpenMobileMapsMapView(
                modifier = Modifier.fillMaxSize(),
                state = openMobileMapsState,
                onMapClick = { point -> addTappedPin(point, isLongClick = false) },
                onMapLongClick = { point -> addTappedPin(point, isLongClick = true) },
                onCameraMoveStart = {
                    cameraMoveStartCount += 1
                    lastCameraEvent = "開始"
                },
                onCameraMove = {
                    cameraMoveCount += 1
                    lastCameraEvent = "移動中"
                },
                onCameraMoveEnd = {
                    cameraMoveEndCount += 1
                    lastCameraEvent = "終了"
                },
                content = mapContent,
            )
        } else {
            MapLibreMapView(
                modifier = Modifier.fillMaxSize(),
                state = mapLibreState,
                onMapClick = { point -> addTappedPin(point, isLongClick = false) },
                onMapLongClick = { point -> addTappedPin(point, isLongClick = true) },
                onCameraMoveStart = {
                    cameraMoveStartCount += 1
                    lastCameraEvent = "開始"
                },
                onCameraMove = {
                    cameraMoveCount += 1
                    lastCameraEvent = "移動中"
                },
                onCameraMoveEnd = {
                    cameraMoveEndCount += 1
                    lastCameraEvent = "終了"
                },
                content = mapContent,
            )
        }

        Surface(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(8.dp),
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
            tonalElevation = 2.dp,
            shadowElevation = 4.dp,
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                // cameraPosition は Compose の MutableState 裏付けなので、読むだけで再コンポーズされる
                val camera = activeState.cameraPosition
                Text(
                    String.format(
                        Locale.US,
                        "緯度 %.4f / 経度 %.4f",
                        camera.position.latitude,
                        camera.position.longitude,
                    ),
                    style = MaterialTheme.typography.labelSmall,
                )
                Text(
                    String.format(
                        Locale.US,
                        "ズーム %.2f / チルト %.1f° / 方位 %.1f°",
                        camera.zoom,
                        camera.tilt,
                        camera.bearing,
                    ),
                    style = MaterialTheme.typography.labelSmall,
                )
                Text(
                    "${if (useOpenMobileMaps) "Open Mobile Maps" else "MapLibre"} / " +
                        "追加ピン ${tappedPins.size}件",
                    style = MaterialTheme.typography.labelSmall,
                )
                Text(
                    "イベント 開始${cameraMoveStartCount} / 移動${cameraMoveCount} / " +
                        "終了${cameraMoveEndCount}（最終 $lastCameraEvent）",
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 2,
                )
                Button(
                    onClick = { useOpenMobileMaps = !useOpenMobileMaps },
                    modifier = Modifier.padding(top = 8.dp),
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
            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
            tonalElevation = 2.dp,
            shadowElevation = 4.dp,
        ) {
            Column(modifier = Modifier.padding(10.dp)) {
                Text(
                    "地図タップで青ピン、長押しで赤ピン追加。ピンをタップすると吹き出し表示",
                    style = MaterialTheme.typography.bodySmall,
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    PRESETS.forEach { preset ->
                        Button(
                            onClick = {
                                activeState.moveCameraTo(
                                    MapCameraPosition(position = preset.point, zoom = 15.0),
                                    durationMillis = PRESET_ANIMATION_MS,
                                )
                            },
                            modifier = Modifier.weight(1f),
                            contentPadding = CAMERA_BUTTON_PADDING,
                        ) {
                            Text(
                                preset.shortLabel,
                                style = MaterialTheme.typography.labelMedium,
                                maxLines = 1,
                            )
                        }
                    }
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Button(
                        onClick = {
                            activeState.fitBounds(
                                boundsOf(PRESETS.map { it.point }),
                                padding = FIT_BOUNDS_PADDING_PX,
                            )
                        },
                        modifier = Modifier.weight(1f),
                        contentPadding = CAMERA_BUTTON_PADDING,
                    ) {
                        Text("Bounds フィット", maxLines = 1)
                    }
                    Button(
                        onClick = {
                            val current = activeState.cameraPosition
                            activeState.moveCameraTo(
                                current.copy(bearing = 0.0, tilt = 0.0),
                                durationMillis = 800L,
                            )
                        },
                        modifier = Modifier.weight(1f),
                        contentPadding = CAMERA_BUTTON_PADDING,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.surfaceVariant,
                            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        ),
                    ) {
                        Text(
                            "回転・傾きリセット",
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1,
                        )
                    }
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    CameraAdjustButton(
                        label = "チルト -10°",
                        modifier = Modifier.weight(1f),
                        onClick = {
                            val current = activeState.cameraPosition
                            activeState.moveCameraTo(
                                current.copy(tilt = (current.tilt - 10.0).coerceIn(0.0, 60.0)),
                                durationMillis = ADJUST_ANIMATION_MS,
                            )
                        },
                    )
                    CameraAdjustButton(
                        label = "チルト +10°",
                        modifier = Modifier.weight(1f),
                        onClick = {
                            val current = activeState.cameraPosition
                            activeState.moveCameraTo(
                                current.copy(tilt = (current.tilt + 10.0).coerceIn(0.0, 60.0)),
                                durationMillis = ADJUST_ANIMATION_MS,
                            )
                        },
                    )
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    CameraAdjustButton(
                        label = "回転 -45°",
                        modifier = Modifier.weight(1f),
                        onClick = {
                            val current = activeState.cameraPosition
                            activeState.moveCameraTo(
                                current.copy(bearing = (current.bearing - 45.0).mod(360.0)),
                                durationMillis = ADJUST_ANIMATION_MS,
                            )
                        },
                    )
                    CameraAdjustButton(
                        label = "回転 +45°",
                        modifier = Modifier.weight(1f),
                        onClick = {
                            val current = activeState.cameraPosition
                            activeState.moveCameraTo(
                                current.copy(bearing = (current.bearing + 45.0).mod(360.0)),
                                durationMillis = ADJUST_ANIMATION_MS,
                            )
                        },
                    )
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Button(
                        onClick = {
                            tappedPins.clear()
                            if (selectedMarker?.id?.startsWith("user-pin-") == true) {
                                selectedMarker = null
                            }
                        },
                        enabled = tappedPins.isNotEmpty(),
                        modifier = Modifier.weight(1f),
                        contentPadding = CAMERA_BUTTON_PADDING,
                    ) {
                        Text(
                            "追加ピンをクリア (${tappedPins.size}件)",
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

private val CAMERA_BUTTON_PADDING = PaddingValues(horizontal = 8.dp, vertical = 8.dp)

@Composable
private fun CameraAdjustButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Button(
        onClick = onClick,
        modifier = modifier,
        contentPadding = CAMERA_BUTTON_PADDING,
    ) {
        Text(label, maxLines = 1)
    }
}
