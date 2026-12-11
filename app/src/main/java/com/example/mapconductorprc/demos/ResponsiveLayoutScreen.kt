package com.example.mapconductorprc.demos

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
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
import kotlin.math.roundToInt

// Material 3 のウィンドウサイズクラスと同じ境界。600dp 以上で 2 ペインにする。
internal const val MEDIUM_BREAKPOINT_DP = 600
internal const val EXPANDED_BREAKPOINT_DP = 840

internal enum class WindowSizeClass(val label: String) {
    COMPACT("compact"),
    MEDIUM("medium"),
    EXPANDED("expanded"),
}

internal enum class ResponsiveLayoutMode(val label: String) {
    ONE_PANE("1 ペイン（縦積み）"),
    TWO_PANE("2 ペイン（左リスト＋右地図）"),
}

internal fun windowSizeClassForWidthDp(widthDp: Int): WindowSizeClass = when {
    widthDp < MEDIUM_BREAKPOINT_DP -> WindowSizeClass.COMPACT
    widthDp < EXPANDED_BREAKPOINT_DP -> WindowSizeClass.MEDIUM
    else -> WindowSizeClass.EXPANDED
}

// 大画面プレビュー中は、実際の幅より狭ければ medium 境界まで引き上げる（広ければ実際の幅のまま）。
internal fun effectiveWidthDp(actualWidthDp: Int, forceLargePreview: Boolean): Int =
    if (forceLargePreview) maxOf(actualWidthDp, MEDIUM_BREAKPOINT_DP) else actualWidthDp

internal fun responsiveWindowSizeClass(
    widthDp: Int,
    forceLargePreview: Boolean,
): WindowSizeClass =
    windowSizeClassForWidthDp(effectiveWidthDp(widthDp, forceLargePreview))

internal fun layoutModeForWidth(
    widthDp: Int,
    forceLargePreview: Boolean,
): ResponsiveLayoutMode =
    if (responsiveWindowSizeClass(widthDp, forceLargePreview) == WindowSizeClass.COMPACT) {
        ResponsiveLayoutMode.ONE_PANE
    } else {
        ResponsiveLayoutMode.TWO_PANE
    }

internal fun isTwoPaneLayout(widthDp: Int, forceLargePreview: Boolean): Boolean =
    layoutModeForWidth(widthDp, forceLargePreview) == ResponsiveLayoutMode.TWO_PANE

private val INITIAL_CAMERA = MapCameraPosition(
    position = GeoPoint(35.6860, 139.7500),
    zoom = 12.5,
)

private val LIST_PANE_WIDTH = 360.dp
private val LIST_PANE_HEIGHT = 280.dp
private const val TWO_PANE_LIST_FRACTION = 0.45f
private const val STACKED_LIST_FRACTION = 0.45f

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ResponsiveLayoutScreen(modifier: Modifier = Modifier) {
    var useOpenMobileMaps by remember { mutableStateOf(false) }
    var forceLargePreview by remember { mutableStateOf(false) }
    var pendingScrollId by remember { mutableStateOf<String?>(null) }
    val controller = remember { SpotSearchController(SPOT_SEARCH_SPOTS) }
    val listState = rememberLazyListState()

    // プロバイダ状態とマーカーは BoxWithConstraints の外で 1 回だけ作る。
    // レイアウトが 1 ペインと 2 ペインを切り替えても、ここで保持した状態は作り直されない。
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

    val visibleSpots = controller.visibleSpots
    val selectedSpot = controller.selectedSpot

    fun onMarkerTap(spotId: String) {
        controller.selectFromMap(spotId)
        pendingScrollId = spotId
    }

    fun focusSpot(spot: Spot) {
        controller.select(spot.id)
        activeState.moveCameraTo(
            MapCameraPosition(
                position = spot.position,
                zoom = focusZoom(activeState.cameraPosition.zoom),
            ),
            durationMillis = 650L,
        )
    }

    val markers: Map<String, MarkerState> = remember {
        SPOT_SEARCH_SPOTS.associate { spot ->
            spot.id to MarkerState(
                position = spot.position,
                id = spot.id,
                icon = ColorDefaultIcon(
                    fillColor = spot.category.color,
                    strokeColor = Color.White,
                    strokeWidth = 2.dp,
                    label = spot.category.shortLabel,
                    labelTextColor = Color.White,
                    labelTextSize = 12.sp,
                    labelStrokeColor = Color.Black,
                ),
                onClick = { clicked -> onMarkerTap(clicked.id) },
            )
        }
    }

    // マーカータップ後は新しい一覧の位置へスクロールする。予約は一覧が更新された後に解決する。
    LaunchedEffect(controller.category, controller.query, pendingScrollId) {
        val id = pendingScrollId ?: return@LaunchedEffect
        val index = indexOfSpot(controller.visibleSpots, id)
        if (index >= 0) {
            listState.animateScrollToItem(index)
            pendingScrollId = null
        }
    }

    // フィルタで選択中スポットが外れたら、吹き出しも閉じる
    LaunchedEffect(controller.category, controller.query) {
        controller.clearSelectionIfHidden()
    }

    // プロバイダを切り替えたら、いま見ているカメラ位置を引き継ぐ
    LaunchedEffect(useOpenMobileMaps) {
        if (useOpenMobileMaps) {
            openMobileMapsState.moveCameraTo(mapLibreState.cameraPosition)
        } else {
            mapLibreState.moveCameraTo(openMobileMapsState.cameraPosition)
        }
    }

    val mapContent: @Composable MapViewScope.() -> Unit = {
        visibleSpots.forEach { spot ->
            markers[spot.id]?.let { marker -> Marker(marker) }
        }

        val marker = selectedSpot
            ?.takeIf { spot -> visibleSpots.any { it.id == spot.id } }
            ?.let { spot -> markers[spot.id] }
        if (selectedSpot != null && marker != null) {
            InfoBubble(
                marker = marker,
                bubbleColor = MaterialTheme.colorScheme.surface,
                borderColor = selectedSpot.category.color,
                borderWidth = 2.dp,
                contentPadding = 12.dp,
                cornerRadius = 14.dp,
                tailSize = 10.dp,
            ) {
                Column(modifier = Modifier.width(210.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = selectedSpot.category.label,
                            style = MaterialTheme.typography.labelSmall,
                            color = selectedSpot.category.color,
                            fontWeight = FontWeight.Bold,
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = String.format(Locale.US, "★ %.1f", selectedSpot.rating),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Text(
                        text = selectedSpot.name,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = selectedSpot.description,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
            }
        }
    }

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val actualWidthDp = maxWidth.value.roundToInt()
        val sizeClass = responsiveWindowSizeClass(actualWidthDp, forceLargePreview)
        val mode = layoutModeForWidth(actualWidthDp, forceLargePreview)
        val twoPane = mode == ResponsiveLayoutMode.TWO_PANE
        // 強制プレビューでスマホでも 2 ペインを確認できるよう、リスト幅は画面幅の 45% で頭打ちにする。
        val listPaneWidth = minOf(LIST_PANE_WIDTH, maxWidth * TWO_PANE_LIST_FRACTION)
        val listPaneHeight = minOf(LIST_PANE_HEIGHT, maxHeight * STACKED_LIST_FRACTION)
        val mapModifier = Modifier
            .fillMaxSize()
            .then(
                if (twoPane) {
                    Modifier.padding(start = listPaneWidth)
                } else {
                    Modifier.padding(bottom = listPaneHeight)
                },
            )

        Box(modifier = Modifier.fillMaxSize()) {
            // MapView は常に同じ場所（この Box の 1 番目の子）で組み立てる。
            // 切り替わるのは Modifier の padding だけなので、向きやサイズが変わっても
            // MapView 自体は再生成されず、AndroidView のリサイズとして扱われる。
            if (useOpenMobileMaps) {
                OpenMobileMapsMapView(
                    modifier = mapModifier,
                    state = openMobileMapsState,
                    onMapClick = { controller.clearSelection() },
                    content = mapContent,
                )
            } else {
                MapLibreMapView(
                    modifier = mapModifier,
                    state = mapLibreState,
                    onMapClick = { controller.clearSelection() },
                    content = mapContent,
                )
            }

            ResponsiveSpotListPane(
                controller = controller,
                listState = listState,
                onSpotClick = { focusSpot(it) },
                onClose = { controller.clearSelection() },
                modifier = if (twoPane) {
                    Modifier
                        .align(Alignment.CenterStart)
                        .width(listPaneWidth)
                        .fillMaxHeight()
                } else {
                    Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .height(listPaneHeight)
                },
            )

            ResponsiveControlBar(
                useOpenMobileMaps = useOpenMobileMaps,
                forceLargePreview = forceLargePreview,
                actualWidthDp = actualWidthDp,
                sizeClass = sizeClass,
                mode = mode,
                onProviderToggle = { useOpenMobileMaps = !useOpenMobileMaps },
                onForceLargePreviewChange = { forceLargePreview = it },
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .statusBarsPadding()
                    .padding(8.dp),
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ResponsiveControlBar(
    useOpenMobileMaps: Boolean,
    forceLargePreview: Boolean,
    actualWidthDp: Int,
    sizeClass: WindowSizeClass,
    mode: ResponsiveLayoutMode,
    onProviderToggle: () -> Unit,
    onForceLargePreviewChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
        tonalElevation = 2.dp,
        shadowElevation = 4.dp,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (useOpenMobileMaps) "Open Mobile Maps" else "MapLibre",
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "実幅 ${actualWidthDp}dp / ${sizeClass.label} / ${mode.label}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Button(
                    onClick = onProviderToggle,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    ),
                ) {
                    Text(
                        text = if (useOpenMobileMaps) "MapLibre へ" else "OMM へ",
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                    )
                }
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Switch(
                    checked = forceLargePreview,
                    onCheckedChange = onForceLargePreviewChange,
                )
                Text(
                    text = "大画面プレビュー（スマホでも 2 ペイン確認）",
                    style = MaterialTheme.typography.labelMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f)
                        .padding(start = 8.dp),
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ResponsiveSpotListPane(
    controller: SpotSearchController,
    listState: LazyListState,
    onSpotClick: (Spot) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val visibleSpots = controller.visibleSpots
    val selectedSpot = controller.selectedSpot

    Surface(
        modifier = modifier,
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 2.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 12.dp, vertical = 10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "スポット一覧",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
                Spacer(modifier = Modifier.weight(1f))
                Text(
                    text = if (selectedSpot != null) "選択中: ${selectedSpot.name}"
                    else "${visibleSpots.size} / ${SPOT_SEARCH_SPOTS.size} 件",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            OutlinedTextField(
                value = controller.query,
                onValueChange = controller::updateQuery,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp),
                placeholder = { Text("店名・タグ・説明で検索") },
                singleLine = true,
                trailingIcon = {
                    if (controller.query.isNotEmpty()) {
                        TextButton(onClick = { controller.updateQuery("") }) {
                            Text("クリア")
                        }
                    }
                },
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(top = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilterChip(
                    selected = controller.category == null,
                    onClick = { controller.selectCategory(null) },
                    label = { Text("すべて ${SPOT_SEARCH_SPOTS.size}") },
                )
                SpotCategory.entries.forEach { category ->
                    FilterChip(
                        selected = controller.category == category,
                        onClick = {
                            controller.selectCategory(
                                if (controller.category == category) null else category,
                            )
                        },
                        label = {
                            Text("${category.label} ${categoryCounts(SPOT_SEARCH_SPOTS)[category] ?: 0}")
                        },
                    )
                }
            }

            if (visibleSpots.isEmpty()) {
                Text(
                    text = "条件に合うスポットがありません。キーワードかカテゴリを変えてください。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 16.dp),
                )
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentPadding = PaddingValues(vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    items(visibleSpots, key = { it.id }) { spot ->
                        ResponsiveSpotRow(
                            spot = spot,
                            selected = controller.selectedId == spot.id,
                            onClick = { onSpotClick(spot) },
                        )
                    }
                }
            }

            val selected = selectedSpot
            if (selected != null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = selected.name,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = String.format(
                                Locale.US,
                                "%.4f, %.4f",
                                selected.position.latitude,
                                selected.position.longitude,
                            ),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    TextButton(onClick = { onSpotClick(selected) }) {
                        Text("地図で見る", style = MaterialTheme.typography.labelMedium)
                    }
                    TextButton(onClick = onClose) {
                        Text("閉じる", style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }
    }
}

@Composable
private fun ResponsiveSpotRow(
    spot: Spot,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                color = if (selected) {
                    MaterialTheme.colorScheme.secondaryContainer
                } else {
                    Color.Transparent
                },
                shape = RoundedCornerShape(10.dp),
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Surface(
            shape = RoundedCornerShape(6.dp),
            color = spot.category.color,
        ) {
            Text(
                text = spot.category.shortLabel,
                color = Color.White,
                style = MaterialTheme.typography.labelMedium,
                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
            )
        }
        Spacer(modifier = Modifier.width(8.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = spot.name,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = spot.description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = String.format(Locale.US, "★ %.1f", spot.rating),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
