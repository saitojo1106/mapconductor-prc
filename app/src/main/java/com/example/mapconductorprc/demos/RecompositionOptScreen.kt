package com.example.mapconductorprc.demos

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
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
import com.mapconductor.compose.info.InfoBubble
import com.mapconductor.compose.marker.Marker
import com.mapconductor.core.features.GeoPoint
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

private val INITIAL_CAMERA = MapCameraPosition(
    position = TOKYO_STATION,
    zoom = 14.0,
)

private const val CAMERA_NUDGE_LAT = 0.0015
private const val CAMERA_NUDGE_LON = 0.002

private data class RecompLandmark(
    val id: String,
    val name: String,
    val shortLabel: String,
    val position: GeoPoint,
    val color: Color,
)

private val RECOMP_LANDMARKS = listOf(
    RecompLandmark("recomp-tokyo", "東京駅", "東京", GeoPoint(35.6812, 139.7671), Color(0xFFE60012)),
    RecompLandmark("recomp-marunouchi", "丸ビル", "丸ビル", GeoPoint(35.6814, 139.7639), Color(0xFF1565C0)),
    RecompLandmark("recomp-kitte", "KITTE", "KITTE", GeoPoint(35.6797, 139.7649), Color(0xFF2E7D32)),
)

// SideEffect から素のカウンタ（RecompositionCounts）へ記録し、version だけを Compose State にする。
// 数える側のスコープは version を読まないため、記録しても自分自身は再コンポーズしない。
// version を読むのは表示パネルだけなので、無限ループにならずにリアルタイム表示できる。
private class RecompCounterState {
    val counts = RecompositionCounts()

    var version by mutableIntStateOf(0)
        private set

    fun record(scope: RecompScope) {
        counts.record(scope)
        version += 1
    }

    fun reset() {
        counts.reset()
        version += 1
    }
}

private fun recompMarkerState(
    landmark: RecompLandmark,
    onClick: (MarkerState) -> Unit,
): MarkerState = MarkerState(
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
    onClick = onClick,
)

@Composable
fun RecompositionOptScreen(modifier: Modifier = Modifier) {
    var useOpenMobileMaps by remember { mutableStateOf(false) }
    var mode by remember { mutableStateOf(RecompOptMode.BAD) }
    val selectedState = remember { mutableStateOf<MarkerState?>(null) }
    val counterState = remember { RecompCounterState() }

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
    val providerLabel = if (useOpenMobileMaps) "Open Mobile Maps" else "MapLibre"
    val providerToggleLabel = if (useOpenMobileMaps) "MapLibre に" else "Open Mobile Maps に"

    // 親スコープの計測。ルート自体は version を読まない。
    SideEffect { counterState.record(RecompScope.PARENT) }

    // 切り替え先に、いま見ていたカメラ位置を引き継ぐ（コンポジション外で読むので親は購読しない）
    LaunchedEffect(useOpenMobileMaps) {
        if (useOpenMobileMaps) {
            openMobileMapsState.moveCameraTo(mapLibreState.cameraPosition)
        } else {
            mapLibreState.moveCameraTo(openMobileMapsState.cameraPosition)
        }
    }

    val selectBad: () -> Unit = { mode = RecompOptMode.BAD }
    val selectGood: () -> Unit = { mode = RecompOptMode.GOOD }

    // ---- Good 用に一度だけ作る安定した部品 ----
    val goodMarkers = remember {
        RECOMP_LANDMARKS.map { landmark ->
            recompMarkerState(landmark) { clicked -> selectedState.value = clicked }
        }
    }
    val clearSelection: (GeoPoint) -> Unit = remember {
        { _ -> selectedState.value = null }
    }
    val toggleProvider: () -> Unit = remember {
        { useOpenMobileMaps = !useOpenMobileMaps }
    }
    val nudgeCamera: () -> Unit = remember(activeState) {
        {
            activeState.moveCameraTo(
                nudgedCamera(
                    activeState.cameraPosition,
                    deltaLatitude = CAMERA_NUDGE_LAT,
                    deltaLongitude = CAMERA_NUDGE_LON,
                ),
            )
        }
    }
    val zoomIn: () -> Unit = remember(activeState) {
        {
            val current = activeState.cameraPosition
            activeState.moveCameraTo(current.copy(zoom = current.zoom + 0.5))
        }
    }
    // コンテンツラムダも remember で固定し、選択状態は State オブジェクト経由でリーフが読む。
    val goodMapContent: @Composable MapViewScope.() -> Unit = remember(goodMarkers) {
        {
            SideEffect { counterState.record(RecompScope.MAP_VIEW) }
            goodMarkers.forEach { marker -> Marker(marker) }
            selectedState.value?.let { marker ->
                val landmark = RECOMP_LANDMARKS.firstOrNull { it.id == marker.id }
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
    }

    if (mode == RecompOptMode.BAD) {
        // ---- Bad: 親（ルート）がカメラ位置と選択マーカーを読む ----
        val badCamera = activeState.cameraPosition
        val badSelected = selectedState.value
        // remember なし: 再コンポーズのたびに新しい MarkerState とアイコンが生まれる
        val badMarkers = RECOMP_LANDMARKS.map { landmark ->
            recompMarkerState(landmark) { clicked -> selectedState.value = clicked }
        }
        val badMapContent: @Composable MapViewScope.() -> Unit = {
            SideEffect { counterState.record(RecompScope.MAP_VIEW) }
            badMarkers.forEach { marker -> Marker(marker) }
            badSelected?.let { marker ->
                val landmark = RECOMP_LANDMARKS.firstOrNull { it.id == marker.id }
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
        val badCameraLabel = formatRecompCameraLabel(
            badCamera.position.latitude,
            badCamera.position.longitude,
            badCamera.zoom,
        )

        Box(modifier = modifier) {
            if (useOpenMobileMaps) {
                OpenMobileMapsMapView(
                    modifier = Modifier.fillMaxSize(),
                    state = openMobileMapsState,
                    onMapClick = { _ -> selectedState.value = null },
                    content = badMapContent,
                )
            } else {
                MapLibreMapView(
                    modifier = Modifier.fillMaxSize(),
                    state = mapLibreState,
                    onMapClick = { _ -> selectedState.value = null },
                    content = badMapContent,
                )
            }

            RecompTopArea(
                mode = mode,
                providerLabel = providerLabel,
                cameraLabel = badCameraLabel,
                cameraState = null,
                counterState = counterState,
                onSelectBad = selectBad,
                onSelectGood = selectGood,
                hint = "Bad: 親が cameraPosition を読むため、カメラが動くたびに全体が再コンポーズします。",
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .statusBarsPadding()
                    .padding(8.dp),
            )

            CountedHudPanel(
                cameraLabel = badCameraLabel,
                cameraState = null,
                onNudgeCamera = {
                    activeState.moveCameraTo(
                        nudgedCamera(
                            activeState.cameraPosition,
                            deltaLatitude = CAMERA_NUDGE_LAT,
                            deltaLongitude = CAMERA_NUDGE_LON,
                        ),
                    )
                },
                onZoomIn = {
                    val current = activeState.cameraPosition
                    activeState.moveCameraTo(current.copy(zoom = current.zoom + 0.5))
                },
                onToggleProvider = { useOpenMobileMaps = !useOpenMobileMaps },
                providerToggleLabel = providerToggleLabel,
                hint = "Bad: HUD へ渡す文字列とラムダが毎回新しいため、HUD も毎回再コンポーズします。",
                counterState = counterState,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(12.dp),
            )
        }
    } else {
        // ---- Good: ルートはカメラを読まない。読むのは下位のリーフだけ ----
        Box(modifier = modifier) {
            if (useOpenMobileMaps) {
                OpenMobileMapsMapView(
                    modifier = Modifier.fillMaxSize(),
                    state = openMobileMapsState,
                    onMapClick = clearSelection,
                    content = goodMapContent,
                )
            } else {
                MapLibreMapView(
                    modifier = Modifier.fillMaxSize(),
                    state = mapLibreState,
                    onMapClick = clearSelection,
                    content = goodMapContent,
                )
            }

            RecompTopArea(
                mode = mode,
                providerLabel = providerLabel,
                cameraLabel = null,
                cameraState = activeState,
                counterState = counterState,
                onSelectBad = selectBad,
                onSelectGood = selectGood,
                hint = "Good: 座標リーフだけが更新され、オーバーレイのパネル自体は再コンポーズしません。",
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .statusBarsPadding()
                    .padding(8.dp),
            )

            CountedHudPanel(
                cameraLabel = null,
                cameraState = activeState,
                onNudgeCamera = nudgeCamera,
                onZoomIn = zoomIn,
                onToggleProvider = toggleProvider,
                providerToggleLabel = providerToggleLabel,
                hint = "地図をドラッグ / ピンチしてください。ズーム帯が変わるときだけリーフが更新されます。",
                counterState = counterState,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(12.dp),
            )
        }
    }
}

// カウンタ表示パネルとオーバーレイを縦に並べる器。自身は数えない（SideEffect なし）。
@Composable
private fun RecompTopArea(
    mode: RecompOptMode,
    providerLabel: String,
    cameraLabel: String?,
    cameraState: MapViewStateInterface<*>?,
    counterState: RecompCounterState,
    onSelectBad: () -> Unit,
    onSelectGood: () -> Unit,
    hint: String,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        RecompCounterPanel(
            mode = mode,
            counterState = counterState,
            onSelectBad = onSelectBad,
            onSelectGood = onSelectGood,
        )
        Spacer(modifier = Modifier.height(8.dp))
        CountedOverlayPanel(
            providerLabel = providerLabel,
            mode = mode,
            cameraLabel = cameraLabel,
            cameraState = cameraState,
            hint = hint,
            counterState = counterState,
        )
    }
}

// version を読む唯一の場所。数える側のスコープではないため、表示のための再コンポーズは
// カウンタを増やさず、ループにもならない。
@Composable
private fun RecompCounterPanel(
    mode: RecompOptMode,
    counterState: RecompCounterState,
    onSelectBad: () -> Unit,
    onSelectGood: () -> Unit,
) {
    val version = counterState.version
    val counts = counterState.counts.snapshot()

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
        tonalElevation = 2.dp,
        shadowElevation = 4.dp,
    ) {
        Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
            Text(
                text = "Recomposition カウンタ（更新イベント: $version）",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = "親: ${counts[RecompScope.PARENT]} / MapView: ${counts[RecompScope.MAP_VIEW]} / " +
                    "オーバーレイ: ${counts[RecompScope.OVERLAY]} / HUD: ${counts[RecompScope.HUD]}",
                style = MaterialTheme.typography.bodyMedium,
            )
            Text(
                text = "いまのモード: ${mode.label}（${mode.summary}）",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(
                modifier = Modifier.padding(top = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(
                    onClick = onSelectBad,
                    enabled = mode != RecompOptMode.BAD,
                ) {
                    Text("Bad で見る")
                }
                Button(
                    onClick = onSelectGood,
                    enabled = mode != RecompOptMode.GOOD,
                ) {
                    Text("Good で見る")
                }
                Button(
                    onClick = { counterState.reset() },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant,
                        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    ),
                ) {
                    Text("カウンタをリセット")
                }
            }
            Text(
                text = "地図をドラッグ / ピンチするか「カメラをずらす」を押して、増え方を比べます。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 6.dp),
            )
        }
    }
}

// オーバーレイ表示スコープ。Bad では親から受け取る文字列が毎回変わるため再コンポーズし、
// Good ではパラメータが安定し、カメラを読むのは内側のリーフだけになる。
@Composable
private fun CountedOverlayPanel(
    providerLabel: String,
    mode: RecompOptMode,
    cameraLabel: String?,
    cameraState: MapViewStateInterface<*>?,
    hint: String,
    counterState: RecompCounterState,
) {
    SideEffect { counterState.record(RecompScope.OVERLAY) }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
        tonalElevation = 2.dp,
        shadowElevation = 4.dp,
    ) {
        Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
            Text(
                text = "$providerLabel / ${mode.label} モード",
                style = MaterialTheme.typography.titleSmall,
            )
            if (cameraLabel != null) {
                Text(cameraLabel, style = MaterialTheme.typography.bodyMedium)
            } else if (cameraState != null) {
                CameraCoordinateLeaf(state = cameraState)
            }
            Text(
                text = hint,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
    }
}

// 座標表示のリーフ。Good モードではこの小さなスコープだけがカメラ移動で更新される。
@Composable
private fun CameraCoordinateLeaf(state: MapViewStateInterface<*>) {
    val camera = state.cameraPosition
    Text(
        text = formatRecompCameraLabel(
            camera.position.latitude,
            camera.position.longitude,
            camera.zoom,
        ),
        style = MaterialTheme.typography.bodyMedium,
    )
}

// HUD スコープ。Bad では新しいラムダと文字列パラメータで毎回再コンポーズし、
// Good では安定したラムダを受け取り、カメラ依存の表示は内側のリーフに寄せる。
@Composable
private fun CountedHudPanel(
    cameraLabel: String?,
    cameraState: MapViewStateInterface<*>?,
    onNudgeCamera: () -> Unit,
    onZoomIn: () -> Unit,
    onToggleProvider: () -> Unit,
    providerToggleLabel: String,
    hint: String,
    counterState: RecompCounterState,
    modifier: Modifier = Modifier,
) {
    SideEffect { counterState.record(RecompScope.HUD) }

    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
        tonalElevation = 2.dp,
        shadowElevation = 4.dp,
    ) {
        Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
            if (cameraLabel != null) {
                Text(
                    text = cameraLabel,
                    style = MaterialTheme.typography.bodyMedium,
                )
            } else if (cameraState != null) {
                ZoomBucketLeaf(state = cameraState)
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(
                    onClick = onNudgeCamera,
                    modifier = Modifier.weight(1f),
                ) {
                    Text("カメラをずらす")
                }
                Button(
                    onClick = onZoomIn,
                    modifier = Modifier.weight(1f),
                ) {
                    Text("ズーム +0.5")
                }
                Button(
                    onClick = onToggleProvider,
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant,
                        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    ),
                ) {
                    Text(providerToggleLabel, style = MaterialTheme.typography.labelMedium)
                }
            }
            Text(
                text = hint,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 6.dp),
            )
        }
    }
}

// ズーム帯のリーフ。derivedStateOf により、帯が変わらないカメラ移動では再コンポーズしない。
@Composable
private fun ZoomBucketLeaf(state: MapViewStateInterface<*>) {
    val bucket by remember(state) {
        derivedStateOf { recompZoomBucket(state.cameraPosition.zoom) }
    }
    Text(
        text = "ズーム帯（derivedStateOf）: $bucket",
        style = MaterialTheme.typography.bodyMedium,
    )
}
