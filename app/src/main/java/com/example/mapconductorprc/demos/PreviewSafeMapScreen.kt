package com.example.mapconductorprc.demos

import android.content.res.Configuration
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mapconductor.compose.marker.Marker
import com.mapconductor.core.features.GeoPoint
import com.mapconductor.core.map.MapCameraPosition
import com.mapconductor.core.marker.ColorDefaultIcon
import com.mapconductor.core.marker.MarkerState
import com.mapconductor.maplibre.MapLibreDesign
import com.mapconductor.maplibre.MapLibreMapView
import com.mapconductor.maplibre.rememberMapLibreMapViewState
import java.util.Locale
import kotlin.math.min

internal const val MIN_PREVIEW_SPAN_DEGREES = 1e-6

internal val PREVIEW_LATITUDE_SPAN_DEGREES = 0.12
internal val PREVIEW_LONGITUDE_SPAN_DEGREES = 0.14

internal val PREVIEW_CAMERA = MapCameraPosition(
    position = GeoPoint(35.6900, 139.7600),
    zoom = 12.5,
)

data class PreviewMapMarker(
    val id: String,
    val label: String,
    val position: GeoPoint,
    val color: Color,
)

internal val PREVIEW_MAP_MARKERS = listOf(
    PreviewMapMarker(
        id = "tokyo-station",
        label = "東京駅",
        position = GeoPoint(35.6812, 139.7671),
        color = Color(0xFFE53935),
    ),
    PreviewMapMarker(
        id = "kanda",
        label = "神田",
        position = GeoPoint(35.6918, 139.7709),
        color = Color(0xFF1E88E5),
    ),
    PreviewMapMarker(
        id = "akihabara",
        label = "秋葉原",
        position = GeoPoint(35.6984, 139.7731),
        color = Color(0xFF43A047),
    ),
    PreviewMapMarker(
        id = "shinjuku",
        label = "新宿",
        position = GeoPoint(35.6896, 139.7006),
        color = Color(0xFF8E24AA),
    ),
)

internal data class PreviewBounds(
    val south: Double,
    val west: Double,
    val north: Double,
    val east: Double,
) {
    val latitudeSpan: Double get() = north - south
    val longitudeSpan: Double get() = east - west
}

internal data class PreviewCanvasPoint(
    val xFraction: Float,
    val yFraction: Float,
    val insideBounds: Boolean,
)

internal fun previewBoundsFor(
    center: GeoPoint,
    latitudeSpanDegrees: Double,
    longitudeSpanDegrees: Double,
): PreviewBounds {
    val latitudeSpan = latitudeSpanDegrees.coerceIn(MIN_PREVIEW_SPAN_DEGREES, 180.0)
    val longitudeSpan = longitudeSpanDegrees.coerceIn(MIN_PREVIEW_SPAN_DEGREES, 360.0)
    val halfLatitude = latitudeSpan / 2
    val halfLongitude = longitudeSpan / 2
    return PreviewBounds(
        south = (center.latitude - halfLatitude).coerceIn(-90.0, 90.0),
        west = center.longitude - halfLongitude,
        north = (center.latitude + halfLatitude).coerceIn(-90.0, 90.0),
        east = center.longitude + halfLongitude,
    )
}

internal fun normalizeToPreview(
    position: GeoPoint,
    bounds: PreviewBounds,
): PreviewCanvasPoint {
    val x = ((position.longitude - bounds.west) /
        bounds.longitudeSpan.coerceAtLeast(MIN_PREVIEW_SPAN_DEGREES)).toFloat()
    // Canvas の y は下方向に増えるため、北を上にするには north から引く。
    val y = ((bounds.north - position.latitude) /
        bounds.latitudeSpan.coerceAtLeast(MIN_PREVIEW_SPAN_DEGREES)).toFloat()
    return PreviewCanvasPoint(
        xFraction = x,
        yFraction = y,
        insideBounds = x in 0f..1f && y in 0f..1f,
    )
}

internal fun isPreviewSafeMode(inspectionMode: Boolean, forcePreview: Boolean): Boolean =
    inspectionMode || forcePreview

@Composable
fun PreviewSafeMapScreen(modifier: Modifier = Modifier) {
    var forcePreview by remember { mutableStateOf(false) }
    val inspectionMode = LocalInspectionMode.current
    val previewActive = isPreviewSafeMode(inspectionMode, forcePreview)

    Column(modifier = modifier.fillMaxSize()) {
        PreviewModeControlBar(
            inspectionMode = inspectionMode,
            forcePreview = forcePreview,
            previewActive = previewActive,
            onForcePreviewChange = { forcePreview = it },
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 8.dp, vertical = 6.dp),
        )

        PreviewSafeMapContainer(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            inspectionMode = inspectionMode,
            forcePreview = forcePreview,
            markers = PREVIEW_MAP_MARKERS,
            camera = PREVIEW_CAMERA,
            nativeContent = {
                NativePreviewMap(
                    modifier = Modifier.fillMaxSize(),
                    markers = PREVIEW_MAP_MARKERS,
                    camera = PREVIEW_CAMERA,
                )
            },
        )
    }
}

/**
 * `LocalInspectionMode` が true のときは [nativeContent] を composition せず、
 * Canvas のプレースホルダだけを描画する。
 *
 * ネイティブ MapView は GL コンテキストや地図 SDK の初期化に依存するため、
 * Preview の静的解析中に composition されるだけで落ちる・真っ白になることがある。
 * 分岐をここに閉じ込めることで、画面側は Preview / 実行時で同じ呼び出しを保てる。
 */
@Composable
fun PreviewSafeMapContainer(
    modifier: Modifier = Modifier,
    inspectionMode: Boolean = LocalInspectionMode.current,
    forcePreview: Boolean = false,
    markers: List<PreviewMapMarker> = PREVIEW_MAP_MARKERS,
    camera: MapCameraPosition = PREVIEW_CAMERA,
    nativeContent: @Composable () -> Unit,
) {
    val previewActive = isPreviewSafeMode(inspectionMode, forcePreview)
    Box(modifier = modifier) {
        if (previewActive) {
            PreviewMapPlaceholder(
                modifier = Modifier.fillMaxSize(),
                markers = markers,
                camera = camera,
            )
        } else {
            nativeContent()
        }
    }
}

@Composable
private fun NativePreviewMap(
    modifier: Modifier,
    markers: List<PreviewMapMarker>,
    camera: MapCameraPosition,
) {
    val state = rememberMapLibreMapViewState(
        cameraPosition = camera,
        mapDesign = MapLibreDesign.OsmBrightJa,
    )
    val markerStates = remember(markers) {
        markers.associate { marker ->
            marker.id to MarkerState(
                position = marker.position,
                id = marker.id,
                icon = ColorDefaultIcon(
                    fillColor = marker.color,
                    strokeColor = Color.White,
                    strokeWidth = 2.dp,
                    label = marker.label.take(1),
                    labelTextColor = Color.White,
                    labelTextSize = 11.sp,
                    labelStrokeColor = Color.Black,
                ),
            )
        }
    }

    MapLibreMapView(
        modifier = modifier,
        state = state,
        content = {
            markers.forEach { marker ->
                markerStates[marker.id]?.let { markerState -> Marker(markerState) }
            }
        },
    )
}

@Composable
private fun PreviewMapPlaceholder(
    modifier: Modifier,
    markers: List<PreviewMapMarker>,
    camera: MapCameraPosition,
) {
    val bounds = remember(camera) {
        previewBoundsFor(
            center = camera.position,
            latitudeSpanDegrees = PREVIEW_LATITUDE_SPAN_DEGREES,
            longitudeSpanDegrees = PREVIEW_LONGITUDE_SPAN_DEGREES,
        )
    }
    val background = MaterialTheme.colorScheme.surfaceVariant
    val grid = MaterialTheme.colorScheme.outlineVariant
    val axis = MaterialTheme.colorScheme.outline
    val centerColor = MaterialTheme.colorScheme.primary

    Box(modifier = modifier) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            drawRect(color = background)

            val columns = 8
            val rows = 6
            val gridStroke = 1.dp.toPx()
            for (column in 1 until columns) {
                val x = size.width * column / columns
                drawLine(
                    color = grid,
                    start = Offset(x, 0f),
                    end = Offset(x, size.height),
                    strokeWidth = gridStroke,
                )
            }
            for (row in 1 until rows) {
                val y = size.height * row / rows
                drawLine(
                    color = grid,
                    start = Offset(0f, y),
                    end = Offset(size.width, y),
                    strokeWidth = gridStroke,
                )
            }

            drawLine(
                color = axis,
                start = Offset(size.width / 2, 0f),
                end = Offset(size.width / 2, size.height),
                strokeWidth = 1.5.dp.toPx(),
            )
            drawLine(
                color = axis,
                start = Offset(0f, size.height / 2),
                end = Offset(size.width, size.height / 2),
                strokeWidth = 1.5.dp.toPx(),
            )
            drawCircle(
                color = centerColor.copy(alpha = 0.35f),
                radius = 5.dp.toPx(),
                center = center,
            )

            markers.forEach { marker ->
                val point = normalizeToPreview(marker.position, bounds)
                if (!point.insideBounds) return@forEach
                val markerCenter = Offset(
                    x = point.xFraction * size.width,
                    y = point.yFraction * size.height,
                )
                val radius = min(size.width, size.height) * 0.028f
                drawCircle(
                    color = marker.color.copy(alpha = 0.18f),
                    radius = radius * 2.2f,
                    center = markerCenter,
                )
                drawCircle(color = marker.color, radius = radius, center = markerCenter)
                drawCircle(
                    color = Color.White,
                    radius = radius,
                    center = markerCenter,
                    style = Stroke(width = 2.dp.toPx()),
                )
            }
        }

        Surface(
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(12.dp),
            shape = RoundedCornerShape(10.dp),
            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
            tonalElevation = 2.dp,
        ) {
            Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
                Text(
                    text = "PREVIEW PLACEHOLDER",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
                Text(
                    text = "ネイティブ MapView は生成していません",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        Surface(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(12.dp),
            shape = RoundedCornerShape(10.dp),
            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
            tonalElevation = 2.dp,
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                markers.forEach { marker ->
                    val point = normalizeToPreview(marker.position, bounds)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .background(marker.color, CircleShape),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = marker.label,
                            style = MaterialTheme.typography.labelSmall,
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = String.format(
                                Locale.US,
                                "%.0f%%, %.0f%%%s",
                                point.xFraction * 100f,
                                point.yFraction * 100f,
                                if (point.insideBounds) "" else " (範囲外)",
                            ),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PreviewModeControlBar(
    inspectionMode: Boolean,
    forcePreview: Boolean,
    previewActive: Boolean,
    onForcePreviewChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
        tonalElevation = 2.dp,
        shadowElevation = 4.dp,
    ) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
            Text(
                text = if (previewActive) "プレースホルダ表示" else "ネイティブ MapView 表示",
                style = MaterialTheme.typography.titleSmall,
            )
            Text(
                text = "LocalInspectionMode = $inspectionMode",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(
                modifier = Modifier.padding(top = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Switch(
                    checked = forcePreview,
                    onCheckedChange = onForcePreviewChange,
                )
                Text(
                    text = "InspectionMode 擬似プレビュー表示",
                    style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier.padding(start = 8.dp),
                )
            }
        }
    }
}

@Preview(name = "Light", showBackground = true, locale = "ja")
@Composable
private fun PreviewSafeMapLightPreview() {
    MaterialTheme {
        Surface(modifier = Modifier.fillMaxSize()) {
            PreviewSafeMapScreen(modifier = Modifier.fillMaxSize())
        }
    }
}

@Preview(
    name = "Dark",
    showBackground = true,
    locale = "ja",
    uiMode = Configuration.UI_MODE_NIGHT_YES,
)
@Composable
private fun PreviewSafeMapDarkPreview() {
    MaterialTheme(colorScheme = darkColorScheme()) {
        Surface(modifier = Modifier.fillMaxSize()) {
            PreviewSafeMapScreen(modifier = Modifier.fillMaxSize())
        }
    }
}

@Preview(
    name = "Tablet",
    showBackground = true,
    locale = "ja",
    widthDp = 1280,
    heightDp = 800,
)
@Composable
private fun PreviewSafeMapTabletPreview() {
    MaterialTheme {
        Surface(modifier = Modifier.fillMaxSize()) {
            PreviewSafeMapScreen(modifier = Modifier.fillMaxSize())
        }
    }
}
