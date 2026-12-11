package com.example.mapconductorprc.demos

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonColors
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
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
import com.mapconductor.compose.circle.Circle
import com.mapconductor.compose.marker.Marker
import com.mapconductor.compose.marker.Markers
import com.mapconductor.compose.polygon.Polygon
import com.mapconductor.compose.polyline.Polyline
import com.mapconductor.core.circle.CircleState
import com.mapconductor.core.features.GeoPoint
import com.mapconductor.core.map.MapCameraPosition
import com.mapconductor.core.map.MapViewStateInterface
import com.mapconductor.core.marker.ColorDefaultIcon
import com.mapconductor.core.marker.MarkerState
import com.mapconductor.core.polygon.PolygonState
import com.mapconductor.core.polyline.PolylineState
import com.mapconductor.maplibre.MapLibreDesign
import com.mapconductor.maplibre.MapLibreMapView
import com.mapconductor.maplibre.rememberMapLibreMapViewState
import com.mapconductor.openmobilemaps.OpenMobileMapsDesign
import com.mapconductor.openmobilemaps.OpenMobileMapsMapView
import com.mapconductor.openmobilemaps.rememberOpenMobileMapsMapViewState
import kotlinx.coroutines.delay
import java.util.Locale
import kotlin.random.Random

private fun edgeCameraPosition(target: EdgeCameraTarget): MapCameraPosition =
    MapCameraPosition(
        position = GeoPoint(target.latitude, target.longitude),
        zoom = target.zoom,
    )

private val EDGE_START_CAMERA = edgeCameraPosition(EDGE_DEFAULT_CAMERA)

private val EDGE_CENTER = GeoPoint(EDGE_DEFAULT_CAMERA.latitude, EDGE_DEFAULT_CAMERA.longitude)

private val EDGE_MARKER_FILL = Color(0xFF1565C0)
private val EDGE_CIRCLE_COLOR = Color(0xFF2E7D32)
private val EDGE_POLYLINE_COLOR = Color(0xFFE65100)
private val EDGE_POLYGON_FILL = Color(0xFF6A1B9A).copy(alpha = 0.18f)
private val EDGE_POLYGON_STROKE = Color(0xFF6A1B9A)
private val EDGE_PROBE_COLOR = Color(0xFFD81B60)

private class EdgeMapController {
    var currentCamera: () -> MapCameraPosition = { EDGE_START_CAMERA }
    var jumpToEdge: (EdgeCoordinatePreset) -> Unit = {}
}

@Composable
private fun edgeProviderButtonColors(selected: Boolean): ButtonColors =
    if (selected) {
        ButtonDefaults.buttonColors()
    } else {
        ButtonDefaults.buttonColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }

private fun edgeMarkers(level: StressOverlayLevel): List<MarkerState> {
    val random = Random(29)
    return List(level.markerCount) { index ->
        MarkerState(
            position = GeoPoint(
                EDGE_CENTER.latitude + (random.nextDouble() * 2 - 1) * 0.055,
                EDGE_CENTER.longitude + (random.nextDouble() * 2 - 1) * 0.075,
            ),
            id = "edge-marker-$index",
            zIndex = index,
        )
    }
}

private fun edgeCircles(level: StressOverlayLevel): List<CircleState> {
    val random = Random(30)
    return List(level.circleCount) { index ->
        CircleState(
            center = GeoPoint(
                EDGE_CENTER.latitude + (random.nextDouble() * 2 - 1) * 0.05,
                EDGE_CENTER.longitude + (random.nextDouble() * 2 - 1) * 0.07,
            ),
            radiusMeters = 150.0 + (index % 6) * 45.0,
            fillColor = EDGE_CIRCLE_COLOR.copy(alpha = 0.10f),
            strokeColor = EDGE_CIRCLE_COLOR.copy(alpha = 0.55f),
            strokeWidth = 1.dp,
            id = "edge-circle-$index",
            clickable = false,
            zIndex = 1,
        )
    }
}

private fun edgePolylines(level: StressOverlayLevel): List<PolylineState> {
    val random = Random(31)
    return List(level.polylineCount) { index ->
        val startLat = EDGE_CENTER.latitude + (random.nextDouble() * 2 - 1) * 0.06
        val startLon = EDGE_CENTER.longitude + (random.nextDouble() * 2 - 1) * 0.08
        PolylineState(
            points = List(4) { step ->
                GeoPoint(
                    startLat + step * 0.004 - (index % 5) * 0.001,
                    startLon + step * 0.005 + (index % 3) * 0.001,
                )
            },
            id = "edge-polyline-$index",
            strokeColor = EDGE_POLYLINE_COLOR.copy(alpha = 0.6f),
            strokeWidth = 2.dp,
            geodesic = true,
            clickable = false,
            zIndex = 2,
        )
    }
}

private fun edgePolygons(level: StressOverlayLevel): List<PolygonState> {
    val random = Random(32)
    return List(level.polygonCount) { index ->
        val centerLat = EDGE_CENTER.latitude + (random.nextDouble() * 2 - 1) * 0.06
        val centerLon = EDGE_CENTER.longitude + (random.nextDouble() * 2 - 1) * 0.08
        val size = 0.002 + (index % 4) * 0.0008
        PolygonState(
            points = listOf(
                GeoPoint(centerLat - size, centerLon - size),
                GeoPoint(centerLat - size, centerLon + size),
                GeoPoint(centerLat + size, centerLon + size),
                GeoPoint(centerLat + size, centerLon - size),
            ),
            id = "edge-polygon-$index",
            fillColor = EDGE_POLYGON_FILL,
            strokeColor = EDGE_POLYGON_STROKE.copy(alpha = 0.7f),
            strokeWidth = 1.dp,
            clickable = false,
            zIndex = 1,
        )
    }
}

@Composable
private fun EdgeStressMap(
    useOpenMobileMaps: Boolean,
    overlayEnabled: Boolean,
    loadLevel: StressOverlayLevel,
    restoredCamera: MapCameraPosition,
    controller: EdgeMapController,
    modifier: Modifier = Modifier,
) {
    val mapLibreState = rememberMapLibreMapViewState(
        cameraPosition = restoredCamera,
        mapDesign = MapLibreDesign.OsmBrightJa,
    )
    val openMobileMapsState = rememberOpenMobileMapsMapViewState(
        cameraPosition = restoredCamera,
        mapDesign = OpenMobileMapsDesign.OpenStreetMapJapan,
    )

    val markerStates = remember(loadLevel) { edgeMarkers(loadLevel) }
    val circleStates = remember(loadLevel) { edgeCircles(loadLevel) }
    val polylineStates = remember(loadLevel) { edgePolylines(loadLevel) }
    val polygonStates = remember(loadLevel) { edgePolygons(loadLevel) }

    var probeVisible by remember { mutableStateOf(false) }
    val probeMarker = remember {
        MarkerState(
            position = EDGE_CENTER,
            id = "edge-probe",
            icon = ColorDefaultIcon(
                fillColor = EDGE_PROBE_COLOR,
                strokeColor = Color.White,
                strokeWidth = 2.dp,
                label = "EDGE",
                labelTextColor = Color.White,
                labelTextSize = 10.sp,
                labelStrokeColor = Color.Black,
            ),
            clickable = false,
            zIndex = 20,
        )
    }

    val activeState: MapViewStateInterface<*> =
        if (useOpenMobileMaps) openMobileMapsState else mapLibreState

    SideEffect {
        controller.currentCamera = { activeState.cameraPosition }
        controller.jumpToEdge = { preset ->
            val target = edgeCameraTarget(preset, zoom = 3.0)
            probeMarker.position = GeoPoint(target.latitude, target.longitude)
            probeVisible = true
            activeState.moveCameraTo(edgeCameraPosition(target))
        }
    }

    LaunchedEffect(useOpenMobileMaps) {
        if (useOpenMobileMaps) {
            openMobileMapsState.moveCameraTo(mapLibreState.cameraPosition)
        } else {
            mapLibreState.moveCameraTo(openMobileMapsState.cameraPosition)
        }
    }

    val mapContent: @Composable MapViewScope.() -> Unit = {
        if (overlayEnabled) {
            Markers(states = markerStates)
            circleStates.forEach { Circle(it) }
            polylineStates.forEach { Polyline(it) }
            polygonStates.forEach { Polygon(it) }
        }
        if (probeVisible) {
            Marker(probeMarker)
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
    }
}

@Composable
private fun EdgeStatusPanel(
    useOpenMobileMaps: Boolean,
    overlayEnabled: Boolean,
    loadLevel: StressOverlayLevel,
    switchesCompleted: Int,
    totalSwitches: Int,
    rotationCount: Int,
    restoreCount: Int,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier
            .statusBarsPadding()
            .padding(8.dp),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.93f),
        tonalElevation = 2.dp,
        shadowElevation = 4.dp,
    ) {
        Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)) {
            Text(
                text = "Edge Case Stress / エッジケース検証",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = "Provider: ${if (useOpenMobileMaps) "Open Mobile Maps" else "MapLibre"} / " +
                    "Overlay: ${if (overlayEnabled) "${loadLevel.totalOverlays} 枚" else "OFF"}",
                style = MaterialTheme.typography.labelSmall,
                fontSize = 10.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = "切替 ${switchesCompleted}/${if (totalSwitches > 0) totalSwitches else 0} 回・" +
                    "累計 ${totalSwitches} 回 / 回転 ${rotationCount} 回 / 復帰 ${restoreCount} 回",
                style = MaterialTheme.typography.labelSmall,
                fontSize = 10.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun HeapMonitorCard() {
    var heap by remember { mutableStateOf(edgeHeapSnapshot(0L, 0L, 0L)) }

    LaunchedEffect(Unit) {
        val runtime = Runtime.getRuntime()
        while (true) {
            heap = edgeHeapSnapshot(
                usedBytes = runtime.totalMemory() - runtime.freeMemory(),
                totalBytes = runtime.totalMemory(),
                maxBytes = runtime.maxMemory(),
            )
            delay(1_000L)
        }
    }

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(14.dp)) {
            Text(
                text = "ヒープメモリ（1 秒ごと）",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = edgeHeapLabel(heap),
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.SemiBold,
                color = when (heap.pressure) {
                    EdgeHeapPressure.NORMAL -> MaterialTheme.colorScheme.onSurface
                    EdgeHeapPressure.WARN -> Color(0xFFEF6C00)
                    EdgeHeapPressure.CRITICAL -> Color(0xFFC62828)
                },
                modifier = Modifier.padding(top = 2.dp),
            )
            Text(
                text = "使用 ${formatComparisonBytes(heap.usedBytes)} / 確保済み " +
                    "${formatComparisonBytes(heap.totalBytes)} / 上限 ${formatComparisonBytes(heap.maxBytes)}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 2.dp),
            )
            Text(
                text = "Runtime.getRuntime() の totalMemory - freeMemory を表示。" +
                    "連続切替で単調増加が続く場合は解放漏れの疑い。",
                style = MaterialTheme.typography.labelSmall,
                fontSize = 10.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
    }
}

@Composable
private fun ProviderSwitchCard(
    useOpenMobileMaps: Boolean,
    switchRunning: Boolean,
    switchesCompleted: Int,
    runTarget: Int,
    onStart: (Int) -> Unit,
    onStop: () -> Unit,
    onManualToggle: () -> Unit,
    logLines: List<String>,
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(14.dp)) {
            Text(
                text = "プロバイダ高速連続切替",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = "300ms 間隔で自動切替。切替中はカメラ・オーバーレイ・ヒープを観察。",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp)
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                EDGE_SWITCH_BURSTS.forEach { burst ->
                    Button(
                        onClick = { onStart(burst) },
                        enabled = !switchRunning,
                        contentPadding = EDGE_BUTTON_PADDING,
                        colors = edgeProviderButtonColors(runTarget == burst && switchRunning),
                    ) {
                        Text("${burst}回", fontSize = 12.sp, maxLines = 1)
                    }
                }
                Button(
                    onClick = onStop,
                    enabled = switchRunning,
                    contentPadding = EDGE_BUTTON_PADDING,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.errorContainer,
                        contentColor = MaterialTheme.colorScheme.onErrorContainer,
                    ),
                ) {
                    Text("停止", fontSize = 12.sp, maxLines = 1)
                }
                Button(
                    onClick = onManualToggle,
                    enabled = !switchRunning,
                    contentPadding = EDGE_BUTTON_PADDING,
                    colors = edgeProviderButtonColors(false),
                ) {
                    Text("手動切替", fontSize = 12.sp, maxLines = 1)
                }
            }
            Text(
                text = if (switchRunning) {
                    "実行中 ${switchesCompleted}/${runTarget}（現在: " +
                        "${if (useOpenMobileMaps) "Open Mobile Maps" else "MapLibre"}）"
                } else {
                    "待機中（現在: ${if (useOpenMobileMaps) "Open Mobile Maps" else "MapLibre"}）"
                },
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(top = 6.dp),
            )
            if (logLines.isNotEmpty()) {
                HorizontalDivider(modifier = Modifier.padding(vertical = 6.dp))
                logLines.takeLast(3).forEach { line ->
                    Text(
                        text = line,
                        style = MaterialTheme.typography.labelSmall,
                        fontSize = 10.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun OverlayStressCard(
    overlayEnabled: Boolean,
    loadLevel: StressOverlayLevel,
    onToggle: () -> Unit,
    onSelectLevel: (StressOverlayLevel) -> Unit,
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(14.dp)) {
            Text(
                text = "オーバーレイ大量着脱",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = "Marker / Circle / Polyline / Polygon を一括で ON/OFF。登録解除の解放漏れを見る。",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp)
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                StressOverlayLevel.entries.forEach { level ->
                    FilterChip(
                        selected = level == loadLevel,
                        onClick = { onSelectLevel(level) },
                        label = {
                            Text("${level.label} ${level.totalOverlays}枚", fontSize = 11.sp)
                        },
                    )
                }
            }
            Button(
                onClick = onToggle,
                modifier = Modifier.padding(top = 6.dp),
                colors = if (overlayEnabled) {
                    ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.errorContainer,
                        contentColor = MaterialTheme.colorScheme.onErrorContainer,
                    )
                } else {
                    ButtonDefaults.buttonColors()
                },
            ) {
                Text(if (overlayEnabled) "すべて外す" else "すべて載せる")
            }
            Text(
                text = "現在: ${if (overlayEnabled) "${loadLevel.totalOverlays} 枚" else "0 枚"} / " +
                    edgeOverlayBreakdown(loadLevel),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 6.dp),
            )
        }
    }
}

@Composable
private fun EdgeJumpCard(onJump: (EdgeCoordinatePreset) -> Unit) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(14.dp)) {
            Text(
                text = "エッジ座標ジャンプ",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = "日付変更線の ±180° と Web Mercator 限界の ±85.05° へ移動。ピンクの EDGE ピンが目印。",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp)
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                EdgeCoordinatePreset.entries.forEach { preset ->
                    Button(
                        onClick = { onJump(preset) },
                        colors = edgeProviderButtonColors(false),
                    ) {
                        Text(preset.label, fontSize = 11.sp)
                    }
                }
            }
            Text(
                text = "経度は -180..180、緯度は ±85.05112878 に正規化してから moveCameraTo する。",
                style = MaterialTheme.typography.labelSmall,
                fontSize = 10.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 6.dp),
            )
        }
    }
}

@Composable
private fun RecreateCard(
    rotationCount: Int,
    restoreCount: Int,
    onRotate: () -> Unit,
    onRestore: () -> Unit,
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(14.dp)) {
            Text(
                text = "画面回転・復帰シミュレーション",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = "回転は MapView の State を作り直してカメラと設定を復元。復帰はプロセス破棄後に既定値から再構築。",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(
                modifier = Modifier.padding(top = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Button(onClick = onRotate) {
                    Text("回転（再生成）", fontSize = 11.sp)
                }
                Button(
                    onClick = onRestore,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.errorContainer,
                        contentColor = MaterialTheme.colorScheme.onErrorContainer,
                    ),
                ) {
                    Text("プロセス復帰", fontSize = 11.sp)
                }
            }
            Text(
                text = "回転 ${rotationCount} 回 / プロセス復帰 ${restoreCount} 回。" +
                    "復帰後にヒープが初期値へ戻るか、切替回数が破綻しないかを確認。",
                style = MaterialTheme.typography.labelSmall,
                fontSize = 10.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 6.dp),
            )
        }
    }
}

@Composable
fun EdgeCaseStressScreen(modifier: Modifier = Modifier) {
    var useOpenMobileMaps by remember { mutableStateOf(false) }
    var overlayEnabled by remember { mutableStateOf(true) }
    var loadLevel by remember { mutableStateOf(StressOverlayLevel.MEDIUM) }
    var restoredCamera by remember { mutableStateOf(EDGE_START_CAMERA) }
    var rotationGeneration by remember { mutableIntStateOf(0) }
    var rotationCount by remember { mutableIntStateOf(0) }
    var restoreCount by remember { mutableIntStateOf(0) }

    var switchRunning by remember { mutableStateOf(false) }
    var runId by remember { mutableIntStateOf(0) }
    var runTarget by remember { mutableIntStateOf(0) }
    var switchesCompleted by remember { mutableIntStateOf(0) }
    var totalSwitches by remember { mutableIntStateOf(0) }
    var logLines by remember { mutableStateOf<List<String>>(emptyList()) }

    val controller = remember { EdgeMapController() }

    fun appendLog(line: String) {
        logLines = (logLines + line).takeLast(8)
    }

    fun startBurst(burst: Int) {
        runTarget = burst
        switchesCompleted = 0
        switchRunning = true
        runId += 1
        appendLog("開始: ${burst}回連続切替")
    }

    fun stopBurst() {
        if (!switchRunning) return
        switchRunning = false
        runId += 1
        appendLog("停止: ${switchesCompleted}/${runTarget} で中断")
    }

    LaunchedEffect(runId) {
        if (!switchRunning) return@LaunchedEffect
        val target = runTarget
        for (index in 1..target) {
            delay(EDGE_SWITCH_INTERVAL_MS)
            useOpenMobileMaps = !useOpenMobileMaps
            switchesCompleted = index
            totalSwitches += 1
            appendLog(
                String.format(
                    Locale.US,
                    "#%d → %s",
                    index,
                    if (useOpenMobileMaps) "Open Mobile Maps" else "MapLibre",
                ),
            )
        }
        switchRunning = false
        appendLog("完了: ${target}回（累計 ${totalSwitches}回）")
    }

    Column(modifier = modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(300.dp),
        ) {
            key(rotationGeneration) {
                EdgeStressMap(
                    useOpenMobileMaps = useOpenMobileMaps,
                    overlayEnabled = overlayEnabled,
                    loadLevel = loadLevel,
                    restoredCamera = restoredCamera,
                    controller = controller,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            EdgeStatusPanel(
                useOpenMobileMaps = useOpenMobileMaps,
                overlayEnabled = overlayEnabled,
                loadLevel = loadLevel,
                switchesCompleted = switchesCompleted,
                totalSwitches = totalSwitches,
                rotationCount = rotationCount,
                restoreCount = restoreCount,
                modifier = Modifier.align(Alignment.TopStart),
            )
        }

        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .navigationBarsPadding(),
            contentPadding = PaddingValues(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item {
                ProviderSwitchCard(
                    useOpenMobileMaps = useOpenMobileMaps,
                    switchRunning = switchRunning,
                    switchesCompleted = switchesCompleted,
                    runTarget = runTarget,
                    onStart = { startBurst(it) },
                    onStop = { stopBurst() },
                    onManualToggle = { useOpenMobileMaps = !useOpenMobileMaps },
                    logLines = logLines,
                )
            }
            item {
                OverlayStressCard(
                    overlayEnabled = overlayEnabled,
                    loadLevel = loadLevel,
                    onToggle = { overlayEnabled = !overlayEnabled },
                    onSelectLevel = { loadLevel = it },
                )
            }
            item { EdgeJumpCard(onJump = { controller.jumpToEdge(it) }) }
            item {
                RecreateCard(
                    rotationCount = rotationCount,
                    restoreCount = restoreCount,
                    onRotate = {
                        restoredCamera = controller.currentCamera()
                        rotationGeneration += 1
                        rotationCount += 1
                        appendLog("回転: MapView State を再生成（カメラ復元）")
                    },
                    onRestore = {
                        if (switchRunning) {
                            switchRunning = false
                            runId += 1
                        }
                        val restored = edgeSnapshotAfterProcessDeath()
                        useOpenMobileMaps = restored.provider == StressProvider.OPEN_MOBILE_MAPS
                        overlayEnabled = restored.overlayEnabled
                        loadLevel = restored.loadLevel
                        restoredCamera = edgeCameraPosition(restored.camera)
                        rotationGeneration += 1
                        restoreCount += 1
                        appendLog("プロセス復帰: 既定値から再構築")
                    },
                )
            }
            item { HeapMonitorCard() }
            item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Text(
                            text = "観察ポイント",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = "・連続切替後にカメラが飛ばないか（引き継ぎ漏れ）\n" +
                                "・ON/OFF を繰り返してもヒープが単調増加しないか\n" +
                                "・±180° で線・面が折り返さないか\n" +
                                "・極付近でタイルが真っ白にならないか\n" +
                                "・回転後にオーバーレイの ID 重複や二重登録が出ないか",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                    }
                }
            }
        }
    }
}

private val EDGE_BUTTON_PADDING = PaddingValues(horizontal = 8.dp, vertical = 6.dp)
