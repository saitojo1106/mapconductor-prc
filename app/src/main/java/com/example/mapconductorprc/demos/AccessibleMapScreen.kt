package com.example.mapconductorprc.demos

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mapconductor.compose.MapViewScope
import com.mapconductor.compose.info.InfoBubble
import com.mapconductor.compose.marker.Marker
import com.mapconductor.core.features.GeoPoint
import com.mapconductor.core.map.MapCameraPosition
import com.mapconductor.core.marker.ColorDefaultIcon
import com.mapconductor.core.marker.MarkerState
import com.mapconductor.maplibre.MapLibreDesign
import com.mapconductor.maplibre.MapLibreMapView
import com.mapconductor.maplibre.rememberMapLibreMapViewState
import com.mapconductor.openmobilemaps.OpenMobileMapsDesign
import com.mapconductor.openmobilemaps.OpenMobileMapsMapView
import com.mapconductor.openmobilemaps.rememberOpenMobileMapsMapViewState
import java.util.Locale

private val ACCESSIBLE_INITIAL_CAMERA = MapCameraPosition(
    position = GeoPoint(35.6860, 139.7500),
    zoom = 12.5,
)

private const val PANEL_HEIGHT_FRACTION = 0.42f
private val PANEL_MAX_HEIGHT = 340.dp

@Composable
fun AccessibleMapScreen(modifier: Modifier = Modifier) {
    var useOpenMobileMaps by remember { mutableStateOf(false) }
    var highContrast by remember { mutableStateOf(false) }
    var announcement by remember {
        mutableStateOf(
            "アクセシブル地図を表示しています。下の代替リストからスポットを選ぶか、" +
                "右側のボタンで地図を移動できます。",
        )
    }

    val controller = remember { SpotSearchController(SPOT_SEARCH_SPOTS) }
    val palette = accessibleMapPalette(highContrast)

    val mapLibreState = rememberMapLibreMapViewState(
        cameraPosition = ACCESSIBLE_INITIAL_CAMERA,
        mapDesign = MapLibreDesign.OsmBrightJa,
    )
    val openMobileMapsState = rememberOpenMobileMapsMapViewState(
        cameraPosition = ACCESSIBLE_INITIAL_CAMERA,
        mapDesign = OpenMobileMapsDesign.OpenStreetMapJapan,
    )
    val activeState = if (useOpenMobileMaps) openMobileMapsState else mapLibreState
    val selectedSpot = controller.selectedSpot

    val markers: Map<String, MarkerState> = remember {
        SPOT_SEARCH_SPOTS.associate { spot ->
            val colors = accessibleCategoryColors(spot.category, highContrast = false)
            spot.id to MarkerState(
                position = spot.position,
                id = spot.id,
                icon = ColorDefaultIcon(
                    fillColor = Color(colors.fill),
                    strokeColor = Color(palette.markerStroke),
                    strokeWidth = palette.markerStrokeWidthDp.dp,
                    label = spot.category.shortLabel,
                    labelTextColor = Color(colors.label),
                    labelTextSize = palette.markerLabelSizeSp.sp,
                    labelStrokeColor = Color(colors.labelOutline),
                ),
                onClick = { clicked ->
                    controller.select(clicked.id)
                    val spot = SPOT_SEARCH_SPOTS.firstOrNull { it.id == clicked.id }
                    announcement = if (spot != null) {
                        "${spot.name}（${spot.category.label}）を選択しました。" +
                            "下の代替リストにも表示しています。"
                    } else {
                        "スポットを選択しました。"
                    }
                },
            )
        }
    }

    fun focusSpot(spot: Spot) {
        controller.select(spot.id)
        val next = MapCameraPosition(
            position = spot.position,
            zoom = focusZoom(activeState.cameraPosition.zoom),
        )
        activeState.moveCameraTo(next, durationMillis = 650L)
        announcement = accessibleSpotAnnouncement(spot, next)
    }

    fun applyCamera(next: MapCameraPosition, message: String) {
        activeState.moveCameraTo(next, durationMillis = 300L)
        announcement = "$message。${accessibleCameraDescription(next)}"
    }

    // プロバイダを切り替えても、いま見ているカメラ位置を引き継ぐ
    LaunchedEffect(useOpenMobileMaps) {
        if (useOpenMobileMaps) {
            openMobileMapsState.moveCameraTo(mapLibreState.cameraPosition)
        } else {
            mapLibreState.moveCameraTo(openMobileMapsState.cameraPosition)
        }
        val provider = if (useOpenMobileMaps) "Open Mobile Maps" else "MapLibre"
        announcement = "$provider に切り替えました。カメラ位置は引き継いでいます。"
    }

    // 高コントラスト切替時は、マーカーの塗り・輪郭・文字色・線幅をまとめて差し替える
    LaunchedEffect(highContrast) {
        val nextPalette = accessibleMapPalette(highContrast)
        markers.forEach { (id, marker) ->
            val spot = SPOT_SEARCH_SPOTS.firstOrNull { it.id == id } ?: return@forEach
            val colors = accessibleCategoryColors(spot.category, highContrast)
            marker.icon = ColorDefaultIcon(
                fillColor = Color(colors.fill),
                strokeColor = Color(nextPalette.markerStroke),
                strokeWidth = nextPalette.markerStrokeWidthDp.dp,
                label = spot.category.shortLabel,
                labelTextColor = Color(colors.label),
                labelTextSize = nextPalette.markerLabelSizeSp.sp,
                labelStrokeColor = Color(colors.labelOutline),
            )
        }
    }

    val mapContent: @Composable MapViewScope.() -> Unit = {
        SPOT_SEARCH_SPOTS.forEach { spot ->
            markers[spot.id]?.let { marker -> Marker(marker) }
        }

        val marker = selectedSpot?.let { spot -> markers[spot.id] }
        if (selectedSpot != null && marker != null) {
            val colors = accessibleCategoryColors(selectedSpot.category, highContrast)
            InfoBubble(
                marker = marker,
                bubbleColor = Color(palette.panelBackground),
                borderColor = Color(colors.fill),
                borderWidth = palette.markerStrokeWidthDp.dp,
                contentPadding = 12.dp,
                cornerRadius = 14.dp,
                tailSize = 10.dp,
            ) {
                Column(modifier = Modifier.width(220.dp)) {
                    Text(
                        text = selectedSpot.name,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = Color(palette.panelForeground),
                    )
                    Text(
                        text = "${selectedSpot.category.label} / " +
                            String.format(
                                Locale.US,
                                "★ %.1f",
                                selectedSpot.rating,
                            ),
                        style = MaterialTheme.typography.labelMedium,
                        color = Color(palette.panelForeground),
                    )
                    Text(
                        text = selectedSpot.description,
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(palette.panelForeground),
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
            }
        }
    }

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val panelHeight = minOf(maxHeight * PANEL_HEIGHT_FRACTION, PANEL_MAX_HEIGHT)
        val mapModifier = Modifier
            .fillMaxSize()
            .padding(bottom = panelHeight)

        Box(modifier = Modifier.fillMaxSize()) {
            if (useOpenMobileMaps) {
                OpenMobileMapsMapView(
                    modifier = mapModifier,
                    state = openMobileMapsState,
                    onMapClick = {
                        controller.clearSelection()
                        announcement = "選択を解除しました。"
                    },
                    content = mapContent,
                )
            } else {
                MapLibreMapView(
                    modifier = mapModifier,
                    state = mapLibreState,
                    onMapClick = {
                        controller.clearSelection()
                        announcement = "選択を解除しました。"
                    },
                    content = mapContent,
                )
            }

            AccessibleTopBar(
                useOpenMobileMaps = useOpenMobileMaps,
                highContrast = highContrast,
                palette = palette,
                onProviderToggle = { useOpenMobileMaps = !useOpenMobileMaps },
                onHighContrastChange = { enabled ->
                    highContrast = enabled
                    announcement = if (enabled) {
                        "高コントラスト表示をオンにしました。マーカーの輪郭を太くし、" +
                            "色覚多様性対応の配色に切り替えました。"
                    } else {
                        "高コントラスト表示をオフにしました。標準の配色に戻しました。"
                    }
                },
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .statusBarsPadding()
                    .padding(8.dp),
            )

            CameraControlPad(
                zoom = activeState.cameraPosition.zoom,
                palette = palette,
                onZoomIn = {
                    applyCamera(
                        zoomCamera(activeState.cameraPosition, ACCESSIBLE_ZOOM_STEP),
                        "ズームインしました",
                    )
                },
                onZoomOut = {
                    applyCamera(
                        zoomCamera(activeState.cameraPosition, -ACCESSIBLE_ZOOM_STEP),
                        "ズームアウトしました",
                    )
                },
                onPan = { direction ->
                    applyCamera(
                        panCamera(activeState.cameraPosition, direction),
                        direction.label + "しました",
                    )
                },
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 12.dp, bottom = panelHeight + 12.dp),
            )

            AccessibleSpotListPanel(
                controller = controller,
                palette = palette,
                announcement = announcement,
                onSpotClick = { spot -> focusSpot(spot) },
                onClearSelection = {
                    controller.clearSelection()
                    announcement = "選択を解除しました。"
                },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(panelHeight),
            )
        }
    }
}

@Composable
private fun AccessibleTopBar(
    useOpenMobileMaps: Boolean,
    highContrast: Boolean,
    palette: AccessibleMapPalette,
    onProviderToggle: () -> Unit,
    onHighContrastChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.widthIn(max = 380.dp),
        shape = RoundedCornerShape(12.dp),
        color = Color(palette.panelBackground),
        tonalElevation = 2.dp,
        shadowElevation = 4.dp,
    ) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "アクセシブル地図",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = Color(palette.panelForeground),
                )
                Spacer(modifier = Modifier.weight(1f))
                OutlinedButton(
                    onClick = onProviderToggle,
                    border = BorderStroke(2.dp, Color(palette.panelForeground)),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = Color(palette.panelBackground),
                        contentColor = Color(palette.panelForeground),
                    ),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                ) {
                    Text(
                        text = if (useOpenMobileMaps) "MapLibre へ" else "OMM へ",
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                    )
                }
            }
            Row(
                modifier = Modifier.padding(top = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Switch(
                    checked = highContrast,
                    onCheckedChange = onHighContrastChange,
                    modifier = Modifier.semantics {
                        contentDescription = "高コントラスト表示"
                        stateDescription = if (highContrast) "オン" else "オフ"
                    },
                )
                Text(
                    text = "高コントラスト（太線・色覚多様性対応）",
                    style = MaterialTheme.typography.labelMedium,
                    color = Color(palette.panelForeground),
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

@Composable
private fun CameraControlPad(
    zoom: Double,
    palette: AccessibleMapPalette,
    onZoomIn: () -> Unit,
    onZoomOut: () -> Unit,
    onPan: (AccessiblePanDirection) -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        color = Color(palette.panelBackground),
        tonalElevation = 2.dp,
        shadowElevation = 4.dp,
    ) {
        Column(
            modifier = Modifier.padding(6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                MapActionButton(
                    label = "＋",
                    accessibilityLabel = "地図を拡大",
                    stateText = "現在のズーム ${formatAccessibleZoom(zoom)}",
                    palette = palette,
                    onClick = onZoomIn,
                )
                MapActionButton(
                    label = "−",
                    accessibilityLabel = "地図を縮小",
                    stateText = "現在のズーム ${formatAccessibleZoom(zoom)}",
                    palette = palette,
                    onClick = onZoomOut,
                )
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Spacer(modifier = Modifier.size(44.dp))
                MapActionButton(
                    label = "↑",
                    accessibilityLabel = "地図を上へ移動",
                    palette = palette,
                    onClick = { onPan(AccessiblePanDirection.UP) },
                )
                Spacer(modifier = Modifier.size(44.dp))
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                MapActionButton(
                    label = "←",
                    accessibilityLabel = "地図を左へ移動",
                    palette = palette,
                    onClick = { onPan(AccessiblePanDirection.LEFT) },
                )
                MapActionButton(
                    label = "↓",
                    accessibilityLabel = "地図を下へ移動",
                    palette = palette,
                    onClick = { onPan(AccessiblePanDirection.DOWN) },
                )
                MapActionButton(
                    label = "→",
                    accessibilityLabel = "地図を右へ移動",
                    palette = palette,
                    onClick = { onPan(AccessiblePanDirection.RIGHT) },
                )
            }
        }
    }
}

@Composable
private fun MapActionButton(
    label: String,
    accessibilityLabel: String,
    palette: AccessibleMapPalette,
    onClick: () -> Unit,
    stateText: String? = null,
) {
    OutlinedButton(
        onClick = onClick,
        modifier = Modifier
            .size(44.dp)
            .semantics {
                contentDescription = accessibilityLabel
                if (stateText != null) {
                    stateDescription = stateText
                }
            },
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(2.dp, Color(palette.panelForeground)),
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = Color(palette.panelBackground),
            contentColor = Color(palette.panelForeground),
        ),
        contentPadding = PaddingValues(0.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
        )
    }
}

@Composable
private fun AccessibleSpotListPanel(
    controller: SpotSearchController,
    palette: AccessibleMapPalette,
    announcement: String,
    onSpotClick: (Spot) -> Unit,
    onClearSelection: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val selectedSpot = controller.selectedSpot

    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp),
        color = Color(palette.panelBackground),
        tonalElevation = 3.dp,
        shadowElevation = 8.dp,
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
                    text = "スポット代替リスト",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = Color(palette.panelForeground),
                )
                Spacer(modifier = Modifier.weight(1f))
                Text(
                    text = "${SPOT_SEARCH_SPOTS.size} 件 / 読み上げ対応",
                    style = MaterialTheme.typography.labelMedium,
                    color = Color(palette.mutedForeground),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                text = announcement,
                style = MaterialTheme.typography.bodySmall,
                color = Color(palette.mutedForeground),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 2.dp),
            )

            val selected = selectedSpot
            if (selected != null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "選択中: ${selected.name}",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = Color(palette.panelForeground),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(
                        onClick = onClearSelection,
                        modifier = Modifier.semantics {
                            contentDescription = "スポットの選択を解除"
                        },
                    ) {
                        Text("解除", color = Color(palette.panelForeground))
                    }
                }
            }

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(top = 4.dp),
                contentPadding = PaddingValues(bottom = 4.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                itemsIndexed(
                    items = SPOT_SEARCH_SPOTS,
                    key = { _, spot -> spot.id },
                ) { index, spot ->
                    AccessibleSpotRow(
                        spot = spot,
                        index = index,
                        total = SPOT_SEARCH_SPOTS.size,
                        selected = controller.selectedId == spot.id,
                        palette = palette,
                        onClick = { onSpotClick(spot) },
                    )
                }
            }
        }
    }
}

@Composable
private fun AccessibleSpotRow(
    spot: Spot,
    index: Int,
    total: Int,
    selected: Boolean,
    palette: AccessibleMapPalette,
    onClick: () -> Unit,
) {
    val colors = accessibleCategoryColors(spot.category, palette.highContrast)
    val label = accessibleSpotLabel(spot, index, total, selected)
    val rowBackground = if (selected) {
        Color(palette.selectedRowBackground)
    } else {
        Color(palette.panelBackground)
    }
    val rowForeground = if (selected) {
        Color(palette.selectedRowForeground)
    } else {
        Color(palette.panelForeground)
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(color = rowBackground, shape = RoundedCornerShape(10.dp))
            .clickable(
                onClickLabel = "地図の中心に表示",
                onClick = onClick,
            )
            .semantics {
                contentDescription = label
                stateDescription = if (selected) "選択中" else "未選択"
            }
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Surface(
            shape = RoundedCornerShape(6.dp),
            color = Color(colors.fill),
            border = BorderStroke(2.dp, Color(colors.labelOutline)),
        ) {
            Text(
                text = spot.category.shortLabel,
                color = Color(colors.label),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
            )
        }
        Spacer(modifier = Modifier.width(8.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "${index + 1}. ${spot.name}",
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Bold,
                color = rowForeground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = "${spot.category.label} / " +
                    String.format(
                        Locale.US,
                        "★ %.1f / %.4f, %.4f",
                        spot.rating,
                        spot.position.latitude,
                        spot.position.longitude,
                    ),
                style = MaterialTheme.typography.labelSmall,
                color = if (selected) Color(palette.selectedRowForeground)
                else Color(palette.mutedForeground),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            text = if (selected) "選択中" else "地図へ",
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold,
            color = rowForeground,
        )
    }
}
