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
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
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
import kotlinx.coroutines.delay

private val UDF_INITIAL_CAMERA = MapCameraPosition(
    position = GeoPoint(35.6812, 139.7671),
    zoom = 13.0,
)

private const val UDF_MESSAGE_TIMEOUT_MS = 3_000L

// カテゴリの色と短縮ラベルは画面側の関心事。ViewModel には持ち込まない。
private fun UdfSpotCategory.markerColor(): Color = when (this) {
    UdfSpotCategory.CAFE -> Color(0xFF8D6E63)
    UdfSpotCategory.PARK -> Color(0xFF2E7D32)
    UdfSpotCategory.MUSEUM -> Color(0xFF6A1B9A)
    UdfSpotCategory.STATION -> Color(0xFF1565C0)
}

private fun UdfSpotCategory.shortLabel(): String = when (this) {
    UdfSpotCategory.CAFE -> "珈"
    UdfSpotCategory.PARK -> "公"
    UdfSpotCategory.MUSEUM -> "美"
    UdfSpotCategory.STATION -> "駅"
}

private fun UdfLatLng.toGeoPoint(): GeoPoint = GeoPoint(latitude, longitude)

private fun UdfBounds.toGeoRectBounds(): GeoRectBounds {
    val bounds = GeoRectBounds()
    bounds.extend(GeoPoint(minLatitude, minLongitude))
    bounds.extend(GeoPoint(maxLatitude, maxLongitude))
    return bounds
}

// MapViewState のライフサイクルは画面（Composable）が持つ。ViewModel は回転を生き延びるが、
// MapViewState は remember ベースなので回転で作り直される。だから VM に入れない。
// VM の UiState は回転後も残り、作り直された MapViewState へは Effect として再橋渡しする。
@Composable
fun UdfArchitectureScreen(modifier: Modifier = Modifier) {
    val udfViewModel: UdfMapViewModel = viewModel()
    val uiState by udfViewModel.uiState.collectAsStateWithLifecycle()

    val mapLibreState = rememberMapLibreMapViewState(
        cameraPosition = UDF_INITIAL_CAMERA,
        mapDesign = MapLibreDesign.OsmBrightJa,
    )
    val openMobileMapsState = rememberOpenMobileMapsMapViewState(
        cameraPosition = UDF_INITIAL_CAMERA,
        mapDesign = OpenMobileMapsDesign.OpenStreetMapJapan,
    )

    val activeState: MapViewStateInterface<*> =
        if (uiState.provider == MapProvider.OPEN_MOBILE_MAPS) openMobileMapsState else mapLibreState

    // Effect 収集は一度だけ張り、最新の activeState を参照し続ける。
    // provider ごとに LaunchedEffect を張り直すと、張り直しの隙間に発火した移動を取りこぼす。
    val activeStateRef by rememberUpdatedState(activeState)
    var message by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(udfViewModel) {
        udfViewModel.effects.collect { effect ->
            val target = activeStateRef
            when (effect) {
                is UdfUiEffect.MoveCamera -> {
                    // VM は現在ズームを知らない。寄り過ぎている場合はユーザーのズームを尊重する。
                    val zoom = maxOf(effect.zoom, target.cameraPosition.zoom)
                    target.moveCameraTo(
                        MapCameraPosition(
                            position = effect.position.toGeoPoint(),
                            zoom = zoom,
                        ),
                        durationMillis = effect.durationMillis,
                    )
                }
                is UdfUiEffect.FitBounds -> {
                    target.fitBounds(
                        effect.bounds.toGeoRectBounds(),
                        padding = effect.paddingPx,
                    )
                }
                is UdfUiEffect.ShowMessage -> {
                    message = effect.text
                }
            }
        }
    }

    LaunchedEffect(message) {
        if (message != null) {
            delay(UDF_MESSAGE_TIMEOUT_MS)
            message = null
        }
    }

    // プロバイダ切替時、いま見ていたカメラ位置を引き継ぐ（画面側の責務。VM は種別だけ持つ）。
    LaunchedEffect(uiState.provider) {
        if (uiState.provider == MapProvider.OPEN_MOBILE_MAPS) {
            openMobileMapsState.moveCameraTo(mapLibreState.cameraPosition)
        } else {
            mapLibreState.moveCameraTo(openMobileMapsState.cameraPosition)
        }
    }

    val markers: Map<String, MarkerState> = remember(uiState.visibleSpots) {
        uiState.visibleSpots.associate { spot ->
            spot.id to MarkerState(
                position = spot.position.toGeoPoint(),
                id = spot.id,
                icon = ColorDefaultIcon(
                    fillColor = spot.category.markerColor(),
                    strokeColor = Color.White,
                    strokeWidth = 2.dp,
                    label = spot.category.shortLabel(),
                    labelTextColor = Color.White,
                    labelTextSize = 12.sp,
                    labelStrokeColor = Color.Black,
                ),
                onClick = { clicked -> udfViewModel.onMarkerClicked(clicked.id) },
            )
        }
    }

    val mapContent: @Composable MapViewScope.() -> Unit = {
        uiState.visibleSpots.forEach { spot ->
            markers[spot.id]?.let { marker -> Marker(marker) }
        }

        val marker = uiState.selectedSpot
            ?.takeIf { spot -> uiState.visibleSpots.any { it.id == spot.id } }
            ?.let { spot -> markers[spot.id] }
        val selected = uiState.selectedSpot
        if (selected != null && marker != null) {
            InfoBubble(marker = marker) {
                Column {
                    Text(selected.name, fontWeight = FontWeight.Bold)
                    Text(selected.description, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }

    Box(modifier = modifier) {
        if (uiState.provider == MapProvider.OPEN_MOBILE_MAPS) {
            OpenMobileMapsMapView(
                modifier = Modifier.fillMaxSize(),
                state = openMobileMapsState,
                onMapClick = { udfViewModel.onMapClicked() },
                onCameraMoveEnd = {
                    val camera = openMobileMapsState.cameraPosition
                    udfViewModel.onCameraIdle(
                        latitude = camera.position.latitude,
                        longitude = camera.position.longitude,
                        zoom = camera.zoom,
                    )
                },
                content = mapContent,
            )
        } else {
            MapLibreMapView(
                modifier = Modifier.fillMaxSize(),
                state = mapLibreState,
                onMapClick = { udfViewModel.onMapClicked() },
                onCameraMoveEnd = {
                    val camera = mapLibreState.cameraPosition
                    udfViewModel.onCameraIdle(
                        latitude = camera.position.latitude,
                        longitude = camera.position.longitude,
                        zoom = camera.zoom,
                    )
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
            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
            tonalElevation = 2.dp,
            shadowElevation = 4.dp,
        ) {
            Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                Text(
                    text = "UDF / ViewModel + StateFlow",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = "表示中 ${uiState.visibleSpots.size} / ${uiState.spots.size} 件" +
                        (uiState.selectedSpot?.let { " / 選択中: ${it.name}" } ?: ""),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(
                    modifier = Modifier.padding(top = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    MapProvider.entries.forEach { provider ->
                        Button(
                            onClick = { udfViewModel.onProviderSelected(provider) },
                            colors = if (provider == uiState.provider) {
                                ButtonDefaults.buttonColors()
                            } else {
                                ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.surfaceVariant,
                                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            },
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        ) {
                            Text(provider.shortLabel, style = MaterialTheme.typography.labelMedium)
                        }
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
            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
            tonalElevation = 2.dp,
            shadowElevation = 4.dp,
        ) {
            Column(modifier = Modifier.padding(12.dp)) {
                if (message != null) {
                    Text(
                        text = message.orEmpty(),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(bottom = 6.dp),
                    )
                }

                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    item {
                        FilterChip(
                            selected = uiState.category == null,
                            onClick = { udfViewModel.onCategorySelected(null) },
                            label = { Text("すべて ${uiState.spots.size}") },
                        )
                    }
                    items(UdfSpotCategory.entries, key = { it.name }) { category ->
                        val count = uiState.spots.count { it.category == category }
                        FilterChip(
                            selected = uiState.category == category,
                            onClick = {
                                udfViewModel.onCategorySelected(
                                    if (uiState.category == category) null else category,
                                )
                            },
                            label = { Text("${category.label} $count") },
                        )
                    }
                }

                OutlinedTextField(
                    value = uiState.query,
                    onValueChange = udfViewModel::onQueryChanged,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp),
                    placeholder = { Text("スポット名・説明で検索") },
                    singleLine = true,
                )

                if (uiState.visibleSpots.isEmpty()) {
                    Text(
                        text = "条件に合うスポットがありません。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 10.dp),
                    )
                } else {
                    LazyRow(
                        modifier = Modifier.padding(top = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(uiState.visibleSpots, key = { it.id }) { spot ->
                            val selected = spot.id == uiState.selectedSpotId
                            Button(
                                onClick = { udfViewModel.onSpotSelected(spot.id) },
                                colors = if (selected) {
                                    ButtonDefaults.buttonColors()
                                } else {
                                    ButtonDefaults.buttonColors(
                                        containerColor = MaterialTheme.colorScheme.surfaceVariant,
                                        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                },
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            ) {
                                Text(spot.name, style = MaterialTheme.typography.labelMedium)
                            }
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
                        onClick = { udfViewModel.onFitBoundsClicked() },
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("すべて表示")
                    }
                    Button(
                        onClick = { udfViewModel.onClearSelection() },
                        enabled = uiState.selectedSpotId != null,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.surfaceVariant,
                            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        ),
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("選択解除")
                    }
                }

                uiState.cameraLog.takeLast(3).forEach { entry ->
                    Text(
                        text = entry,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
            }
        }
    }
}
