package com.example.mapconductorprc.demos

import android.graphics.Color as AndroidColor
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.mapconductor.compose.MapViewScope
import com.mapconductor.core.features.GeoPoint
import com.mapconductor.core.map.MapCameraPosition
import com.mapconductor.heatmap.HeatmapGradient
import com.mapconductor.heatmap.HeatmapGradientStop
import com.mapconductor.heatmap.HeatmapOverlay
import com.mapconductor.heatmap.HeatmapOverlayState
import com.mapconductor.heatmap.HeatmapPointState
import com.mapconductor.heatmap.HeatmapPoints
import com.mapconductor.maplibre.MapLibreDesign
import com.mapconductor.maplibre.MapLibreMapView
import com.mapconductor.maplibre.rememberMapLibreMapViewState
import com.mapconductor.openmobilemaps.OpenMobileMapsDesign
import com.mapconductor.openmobilemaps.OpenMobileMapsMapView
import com.mapconductor.openmobilemaps.rememberOpenMobileMapsMapViewState
import java.util.Locale
import kotlin.random.Random

private val INITIAL_CAMERA = MapCameraPosition(
    position = GeoPoint(35.6760, 139.7340),
    zoom = 11.5,
)

private val RADIUS_OPTIONS = listOf(12, 20, 35, 50)
private val OPACITY_OPTIONS = listOf(0.4, 0.7, 1.0)

private enum class HeatmapGradientMode(
    val label: String,
    val gradient: HeatmapGradient,
) {
    Default("既定", HeatmapGradient.DEFAULT),
    Traffic(
        "青→赤",
        HeatmapGradient(
            listOf(
                HeatmapGradientStop(0.0, AndroidColor.argb(0, 0, 0, 255)),
                HeatmapGradientStop(0.25, AndroidColor.rgb(0, 0, 255)),
                HeatmapGradientStop(0.5, AndroidColor.rgb(0, 255, 255)),
                HeatmapGradientStop(0.68, AndroidColor.rgb(0, 255, 0)),
                HeatmapGradientStop(0.84, AndroidColor.rgb(255, 255, 0)),
                HeatmapGradientStop(1.0, AndroidColor.rgb(255, 0, 0)),
            ),
        ),
    ),
    Warm(
        "暖色",
        HeatmapGradient(
            listOf(
                HeatmapGradientStop(0.0, AndroidColor.argb(0, 255, 165, 0)),
                HeatmapGradientStop(0.4, AndroidColor.rgb(255, 165, 0)),
                HeatmapGradientStop(0.75, AndroidColor.rgb(255, 69, 0)),
                HeatmapGradientStop(1.0, AndroidColor.rgb(139, 0, 0)),
            ),
        ),
    ),
    ;

    override fun toString(): String = label
}

private data class HeatmapHotspot(
    val center: GeoPoint,
    val count: Int,
    val maxWeight: Double,
    val spreadLatitude: Double,
    val spreadLongitude: Double,
)

// 東京駅〜銀座〜新宿・渋谷のクラスタを想定した疑似データ。実データではなく描画確認用。
private val HOTSPOTS = listOf(
    HeatmapHotspot(GeoPoint(35.6812, 139.7671), count = 80, maxWeight = 2.5, spreadLatitude = 0.008, spreadLongitude = 0.010),
    HeatmapHotspot(GeoPoint(35.6717, 139.7649), count = 50, maxWeight = 1.8, spreadLatitude = 0.007, spreadLongitude = 0.009),
    HeatmapHotspot(GeoPoint(35.6938, 139.7035), count = 90, maxWeight = 3.0, spreadLatitude = 0.010, spreadLongitude = 0.012),
    HeatmapHotspot(GeoPoint(35.6730, 139.7070), count = 40, maxWeight = 1.5, spreadLatitude = 0.006, spreadLongitude = 0.008),
    HeatmapHotspot(GeoPoint(35.6580, 139.7016), count = 70, maxWeight = 2.8, spreadLatitude = 0.009, spreadLongitude = 0.011),
)

private fun generateHeatmapPointStates(): List<HeatmapPointState> {
    val random = Random(42)
    var index = 0
    return HOTSPOTS.flatMap { hotspot ->
        List(hotspot.count) {
            // 3つの一様乱数の平均で三角分布にし、クラスタ中心ほど密度が高くなるようにする
            fun triangular(): Double = (random.nextDouble() + random.nextDouble() + random.nextDouble()) / 3.0 * 2.0 - 1.0
            val pointIndex = index++
            HeatmapPointState(
                position = GeoPoint(
                    hotspot.center.latitude + triangular() * hotspot.spreadLatitude,
                    hotspot.center.longitude + triangular() * hotspot.spreadLongitude,
                ),
                weight = hotspot.maxWeight * (0.4 + 0.6 * random.nextDouble()),
                id = "heat-$pointIndex",
                extra = pointIndex,
            )
        }
    }
}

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
fun HeatmapScreen(modifier: Modifier = Modifier) {
    var useOpenMobileMaps by remember { mutableStateOf(false) }
    var gradientMode by remember { mutableStateOf(HeatmapGradientMode.Default) }

    val mapLibreState = rememberMapLibreMapViewState(
        cameraPosition = INITIAL_CAMERA,
        mapDesign = MapLibreDesign.OsmBrightJa,
    )
    val openMobileMapsState = rememberOpenMobileMapsMapViewState(
        cameraPosition = INITIAL_CAMERA,
        mapDesign = OpenMobileMapsDesign.OpenStreetMapJapan,
    )

    // 半径・不透明度・グラデーションは State のプロパティ変更だけで再描画される
    val heatmapState = remember {
        HeatmapOverlayState(
            radiusPx = 20,
            opacity = 0.7,
            gradient = HeatmapGradientMode.Default.gradient,
        )
    }
    val pointStates = remember { generateHeatmapPointStates() }

    val mapContent: @Composable MapViewScope.() -> Unit = {
        HeatmapOverlay(state = heatmapState) {
            HeatmapPoints(pointStates)
        }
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
            Column(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    "ヒートマップ ${pointStates.size}点 / 半径 ${heatmapState.radiusPx}px / " +
                        "不透明度 ${String.format(Locale.US, "%.1f", heatmapState.opacity)} / " +
                        "グラデーション $gradientMode",
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 2,
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Button(
                        onClick = { useOpenMobileMaps = !useOpenMobileMaps },
                        modifier = Modifier.weight(1f),
                        contentPadding = HEATMAP_BUTTON_PADDING,
                    ) {
                        Text(
                            if (useOpenMobileMaps) "MapLibre へ" else "OMM へ",
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1,
                        )
                    }
                    Text(
                        "プロバイダ: ${if (useOpenMobileMaps) "Open Mobile Maps" else "MapLibre"}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        modifier = Modifier
                            .weight(1.4f)
                            .align(Alignment.CenterVertically),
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
                HeatmapOptionRow(label = "半径") {
                    RADIUS_OPTIONS.forEach { radius ->
                        HeatmapOptionButton(
                            label = "${radius}px",
                            selected = heatmapState.radiusPx == radius,
                            onClick = { heatmapState.radiusPx = radius },
                        )
                    }
                }
                HeatmapOptionRow(label = "不透明度") {
                    OPACITY_OPTIONS.forEach { opacity ->
                        HeatmapOptionButton(
                            label = String.format(Locale.US, "%.1f", opacity),
                            selected = heatmapState.opacity == opacity,
                            onClick = { heatmapState.opacity = opacity },
                        )
                    }
                }
                HeatmapOptionRow(label = "配色") {
                    HeatmapGradientMode.entries.forEach { mode ->
                        HeatmapOptionButton(
                            label = mode.label,
                            selected = gradientMode == mode,
                            onClick = {
                                gradientMode = mode
                                heatmapState.gradient = mode.gradient
                            },
                        )
                    }
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text("弱", style = MaterialTheme.typography.labelMedium)
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(8.dp)
                            .background(
                                brush = Brush.horizontalGradient(
                                    colors = gradientMode.gradient.stops.map { Color(it.color) },
                                ),
                                shape = RoundedCornerShape(4.dp),
                            ),
                    )
                    Text("強", style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}

private val HEATMAP_BUTTON_PADDING = PaddingValues(horizontal = 8.dp, vertical = 8.dp)

@Composable
private fun HeatmapOptionRow(
    label: String,
    content: @Composable RowScope.() -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.width(56.dp),
        )
        content()
    }
}

@Composable
private fun RowScope.HeatmapOptionButton(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Button(
        onClick = onClick,
        modifier = Modifier.weight(1f),
        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 6.dp),
        colors = selectionButtonColors(selected),
    ) {
        Text(label, style = MaterialTheme.typography.labelMedium, maxLines = 1)
    }
}
