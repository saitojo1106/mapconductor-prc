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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonColors
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mapconductor.compose.MapViewScope
import com.mapconductor.compose.info.InfoBubble
import com.mapconductor.compose.marker.Marker
import com.mapconductor.compose.polyline.Polyline
import com.mapconductor.core.features.GeoPoint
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
import kotlinx.coroutines.delay

private val LORA_INITIAL_CAMERA = MapCameraPosition(
    position = GeoPoint(36.2872, 137.6410),
    zoom = 13.2,
)

private const val LORA_FIT_PADDING_PX = 120

private val LORA_SELF_COLOR = Color(0xFF263238)
private val LORA_LOST_COLOR = Color(0xFF757575)

// 信号品質の色分け。マーカー・メッシュリンク・凡例で同じ色を使う。
private fun loraSignalColor(rank: LoraSignalRank): Color = when (rank) {
    LoraSignalRank.EXCELLENT -> Color(0xFF2E7D32)
    LoraSignalRank.GOOD -> Color(0xFF7CB342)
    LoraSignalRank.FAIR -> Color(0xFFF9A825)
    LoraSignalRank.POOR -> Color(0xFFE53935)
    LoraSignalRank.UNKNOWN -> LORA_LOST_COLOR
}

private fun loraStatusColor(status: LoraNodeStatus): Color = when (status) {
    LoraNodeStatus.ONLINE -> Color(0xFF2E7D32)
    LoraNodeStatus.DELAYED -> Color(0xFFF9A825)
    LoraNodeStatus.LOST -> Color(0xFFC62828)
}

private fun loraLinkWidth(link: LoraMeshLink): Dp =
    if (link.estimated) 2.dp else 4.dp

@Composable
private fun loraToggleButtonColors(active: Boolean): ButtonColors =
    if (active) {
        ButtonDefaults.buttonColors()
    } else {
        ButtonDefaults.buttonColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }

@Composable
private fun loraSecondaryButtonColors(): ButtonColors =
    ButtonDefaults.buttonColors(
        containerColor = MaterialTheme.colorScheme.surfaceVariant,
        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
    )

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LoraMeshMapScreen(modifier: Modifier = Modifier) {
    // 受信パケットを蓄積したノード一覧。シミュレーションは「パケットが届いたノードだけ
    // lastSeen を更新する」ため、届かないノードは自然に ONLINE → DELAYED → LOST へ遷移する。
    var nodes by remember { mutableStateOf(initialLoraNodes()) }
    var simulatedNow by remember { mutableLongStateOf(LORA_SIM_START_EPOCH_SECONDS) }
    var tick by remember { mutableIntStateOf(0) }
    var simulationRunning by remember { mutableStateOf(true) }
    var showMeshLinks by remember { mutableStateOf(true) }
    var useOpenMobileMaps by remember { mutableStateOf(false) }
    var selectedNodeId by remember { mutableStateOf<String?>(null) }

    val mapLibreState = rememberMapLibreMapViewState(
        cameraPosition = LORA_INITIAL_CAMERA,
        mapDesign = MapLibreDesign.OsmBrightJa,
    )
    val openMobileMapsState = rememberOpenMobileMapsMapViewState(
        cameraPosition = LORA_INITIAL_CAMERA,
        mapDesign = OpenMobileMapsDesign.OpenStreetMapJapan,
    )
    val activeState: MapViewStateInterface<*> =
        if (useOpenMobileMaps) openMobileMapsState else mapLibreState

    LaunchedEffect(simulationRunning) {
        if (!simulationRunning) return@LaunchedEffect
        while (true) {
            delay(LORA_TICK_INTERVAL_MS)
            tick += 1
            simulatedNow += LORA_SIM_SECONDS_PER_TICK
            nodes = simulateLoraTick(
                profiles = LORA_DEMO_PROFILES,
                previousNodes = nodes,
                tick = tick,
                nowEpochSeconds = simulatedNow,
            )
        }
    }

    val visibleNodes = remember(nodes, simulatedNow) {
        sortLoraNodesForDisplay(nodes, simulatedNow)
    }
    val nodeById = remember(nodes) { nodes.associateBy { it.nodeId } }
    val links = remember(nodes, simulatedNow, showMeshLinks) {
        if (showMeshLinks) buildLoraMeshLinks(nodes, simulatedNow) else emptyList()
    }
    val counts = loraStatusCounts(nodes, simulatedNow)
    val selectedNode = selectedNodeId?.let { nodeById[it] }

    fun fitAll() {
        val bounds = loraBounds(nodes.map { it.position }) ?: return
        activeState.fitBounds(bounds, LORA_FIT_PADDING_PX)
    }

    fun resetSimulation() {
        simulatedNow = LORA_SIM_START_EPOCH_SECONDS
        tick = 0
        nodes = initialLoraNodes(LORA_SIM_START_EPOCH_SECONDS)
        selectedNodeId = null
    }

    val markerStates = remember(visibleNodes, simulatedNow, selectedNodeId) {
        visibleNodes.map { node ->
            val status = node.status(simulatedNow)
            val isSelf = node.nodeId == LORA_SELF_NODE_ID
            val fill = when {
                isSelf -> LORA_SELF_COLOR
                status == LoraNodeStatus.LOST -> LORA_LOST_COLOR
                else -> loraSignalColor(node.signalRank())
            }
            MarkerState(
                position = node.position,
                id = node.nodeId,
                icon = ColorDefaultIcon(
                    fillColor = fill,
                    strokeColor = Color.White,
                    strokeWidth = if (node.nodeId == selectedNodeId) 3.5.dp else 2.dp,
                    label = if (isSelf) "自分" else node.shortName.take(4),
                    labelTextColor = Color.White,
                    labelTextSize = if (isSelf) 10.sp else 11.sp,
                    labelStrokeColor = Color.Black,
                ),
                zIndex = when {
                    isSelf -> 6
                    node.nodeId == selectedNodeId -> 5
                    else -> if (status == LoraNodeStatus.LOST) 1 else 2
                },
                onClick = { clicked -> selectedNodeId = clicked.id },
            )
        }
    }

    val linkStates = remember(links, nodeById) {
        links.mapNotNull { link ->
            val from = nodeById[link.fromNodeId] ?: return@mapNotNull null
            val to = nodeById[link.toNodeId] ?: return@mapNotNull null
            PolylineState(
                points = listOf(from.position, to.position),
                id = link.id,
                strokeColor = loraSignalColor(link.rank).copy(
                    alpha = if (link.estimated) 0.45f else 0.8f,
                ),
                strokeWidth = loraLinkWidth(link),
                geodesic = true,
                clickable = false,
                zIndex = if (link.estimated) 2 else 3,
            )
        }
    }

    val mapContent: @Composable MapViewScope.() -> Unit = {
        linkStates.forEach { state -> Polyline(state) }
        markerStates.forEach { state -> Marker(state) }
        val node = selectedNode
        if (node != null) {
            val marker = markerStates.firstOrNull { it.id == node.nodeId }
            if (marker != null) {
                InfoBubble(marker = marker) {
                    Column {
                        Text(
                            text = "${node.shortName}（${node.nodeId}）",
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = "状態: ${node.status(simulatedNow).label} / " +
                                "最終受信 ${formatLoraElapsed(
                                    loraElapsedSeconds(simulatedNow, node.lastSeenEpochSeconds),
                                )}",
                            style = MaterialTheme.typography.bodySmall,
                            color = loraStatusColor(node.status(simulatedNow)),
                        )
                        Text(
                            text = "信号: ${node.signalRank().label} / ${formatLoraSignal(node)}",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Text(
                            text = "電池: ${formatLoraBattery(node.batteryPercent)} / " +
                                "ホップ数: ${node.hopsAway ?: "不明"}",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        val self = nodeById[LORA_SELF_NODE_ID]
                        if (self != null && node.nodeId != LORA_SELF_NODE_ID) {
                            Text(
                                text = "自分からの距離: " + String.format(
                                    java.util.Locale.US,
                                    "%.0f m",
                                    loraDistanceMeters(self.position, node.position),
                                ),
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                }
            }
        }
    }

    // プロバイダを切り替えたら、いま見ているカメラ位置を引き継ぐ。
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
                .padding(8.dp),
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
            tonalElevation = 2.dp,
            shadowElevation = 4.dp,
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = "LoRa メッシュ / 圏外グループマップ（デモ）",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = "シミュレーション時刻 ${formatLoraSimClock(simulatedNow)} JST" +
                        " / tick $tick" +
                        " / プロバイダ: " + if (useOpenMobileMaps) "Open Mobile Maps" else "MapLibre",
                    style = MaterialTheme.typography.bodySmall,
                )
                Row(
                    modifier = Modifier.padding(top = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    LoraNodeStatus.entries.forEach { status ->
                        Text(
                            text = "${status.label} ${counts[status] ?: 0}",
                            style = MaterialTheme.typography.bodySmall,
                            color = loraStatusColor(status),
                            fontWeight = FontWeight.Medium,
                        )
                    }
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
            Column(modifier = Modifier.padding(12.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Button(
                        onClick = { simulationRunning = !simulationRunning },
                        modifier = Modifier.weight(1f),
                        colors = loraToggleButtonColors(simulationRunning),
                        contentPadding = LORA_BUTTON_PADDING,
                    ) {
                        Text(
                            if (simulationRunning) "一時停止" else "再開",
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1,
                        )
                    }
                    Button(
                        onClick = { showMeshLinks = !showMeshLinks },
                        modifier = Modifier.weight(1f),
                        colors = loraToggleButtonColors(showMeshLinks),
                        contentPadding = LORA_BUTTON_PADDING,
                    ) {
                        Text(
                            if (showMeshLinks) "リンク ON" else "リンク OFF",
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
                        onClick = { resetSimulation() },
                        modifier = Modifier.weight(1f),
                        colors = loraSecondaryButtonColors(),
                        contentPadding = LORA_BUTTON_PADDING,
                    ) {
                        Text("リセット", style = MaterialTheme.typography.labelMedium, maxLines = 1)
                    }
                    Button(
                        onClick = { fitAll() },
                        modifier = Modifier.weight(1f),
                        colors = loraSecondaryButtonColors(),
                        contentPadding = LORA_BUTTON_PADDING,
                    ) {
                        Text("全体を表示", style = MaterialTheme.typography.labelMedium, maxLines = 1)
                    }
                    Button(
                        onClick = { useOpenMobileMaps = !useOpenMobileMaps },
                        modifier = Modifier.weight(1f),
                        colors = loraSecondaryButtonColors(),
                        contentPadding = LORA_BUTTON_PADDING,
                    ) {
                        Text(
                            if (useOpenMobileMaps) "MapLibre" else "Open Maps",
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1,
                        )
                    }
                }

                Text(
                    text = "ノード（タップで詳細）",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(top = 10.dp),
                )
                LazyRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(visibleNodes, key = { it.nodeId }) { node ->
                        val status = node.status(simulatedNow)
                        FilterChip(
                            selected = node.nodeId == selectedNodeId,
                            onClick = {
                                selectedNodeId =
                                    if (selectedNodeId == node.nodeId) null else node.nodeId
                            },
                            label = {
                                Text(
                                    "${node.shortName} ${status.label} " +
                                        formatLoraElapsed(
                                            loraElapsedSeconds(
                                                simulatedNow,
                                                node.lastSeenEpochSeconds,
                                            ),
                                        ),
                                )
                            },
                        )
                    }
                }

                val node = selectedNode
                if (node != null) {
                    Column(modifier = Modifier.padding(top = 8.dp)) {
                        Text(
                            text = "${node.shortName}（${node.nodeId}）",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = "${node.status(simulatedNow).label} / " +
                                "最終受信 ${formatLoraElapsed(
                                    loraElapsedSeconds(simulatedNow, node.lastSeenEpochSeconds),
                                )} / 電池 ${formatLoraBattery(node.batteryPercent)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = loraStatusColor(node.status(simulatedNow)),
                        )
                        Text(
                            text = "${node.signalRank().label} / ${formatLoraSignal(node)}" +
                                " / ホップ数 ${node.hopsAway ?: "不明"}",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }

                Text(
                    text = "信号品質: 良好 / 安定 / 弱め / 微弱。線上は実測（自分→各ノード）と" +
                        "距離推定（仲間同士・薄い線）。120秒超で遅延、600秒超でロスト扱いです。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
        }
    }
}

private val LORA_BUTTON_PADDING = PaddingValues(horizontal = 4.dp, vertical = 8.dp)
