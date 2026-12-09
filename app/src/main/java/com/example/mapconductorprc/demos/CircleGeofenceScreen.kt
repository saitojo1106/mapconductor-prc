package com.example.mapconductorprc.demos

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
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
import com.mapconductor.compose.info.InfoBubble
import com.mapconductor.compose.marker.Marker
import com.mapconductor.core.circle.CircleState
import com.mapconductor.core.features.GeoPoint
import com.mapconductor.core.features.GeoPointInterface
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
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

private val TOKYO_STATION = GeoPoint(35.6812, 139.7671)

private val INITIAL_CAMERA = MapCameraPosition(
    position = TOKYO_STATION,
    zoom = 13.5,
)

private const val INITIAL_RADIUS_METERS = 1000f
private const val MIN_RADIUS_METERS = 200f
private const val MAX_RADIUS_METERS = 2000f
private const val INITIAL_OPACITY = 0.30f

private val INSIDE_COLOR = Color(0xFF2E7D32)
private val OUTSIDE_COLOR = Color(0xFF9E9E9E)
private val CENTER_COLOR = Color(0xFF6A1B9A)

// WGS84 の赤道半径。コアの Earth.RADIUS_METERS と同じ値。
internal const val CIRCLE_GEOFENCE_EARTH_RADIUS_METERS = 6378137.0

/**
 * ハバーサイン公式による2点間の大圏距離（m）。
 * コアの Spherical.computeDistanceBetween と同じ式で、
 * 半径判定と表示用の距離をアプリ側で一貫させるために置いている。
 */
internal fun geofenceDistanceMeters(from: GeoPointInterface, to: GeoPointInterface): Double {
    val lat1 = Math.toRadians(from.latitude)
    val lat2 = Math.toRadians(to.latitude)
    val deltaLat = Math.toRadians(to.latitude - from.latitude)
    val deltaLng = Math.toRadians(to.longitude - from.longitude)
    val sinHalfLat = sin(deltaLat / 2)
    val sinHalfLng = sin(deltaLng / 2)
    val a = sinHalfLat * sinHalfLat + cos(lat1) * cos(lat2) * sinHalfLng * sinHalfLng
    return 2 * CIRCLE_GEOFENCE_EARTH_RADIUS_METERS * asin(min(1.0, sqrt(a)))
}

internal data class GeofenceSpot(
    val id: String,
    val name: String,
    val category: String,
    val position: GeoPoint,
)

// 東京駅を中心に 200m〜2,000m の半径で圏内外が入れ替わるよう、
// 至近の駅前から上野（約3.7km）まで距離を散らして 10 件置く。
internal val GEOFENCE_SPOTS: List<GeofenceSpot> = listOf(
    GeofenceSpot(
        id = "tokyo-station-south",
        name = "東京駅",
        category = "駅",
        position = GeoPoint(35.6803, 139.7660),
    ),
    GeofenceSpot(
        id = "otemachi",
        name = "大手町",
        category = "オフィス街",
        position = GeoPoint(35.6867, 139.7649),
    ),
    GeofenceSpot(
        id = "yurakucho",
        name = "有楽町",
        category = "駅",
        position = GeoPoint(35.6751, 139.7632),
    ),
    GeofenceSpot(
        id = "nihonbashi",
        name = "日本橋",
        category = "商業地",
        position = GeoPoint(35.6838, 139.7745),
    ),
    GeofenceSpot(
        id = "ginza",
        name = "銀座",
        category = "商業地",
        position = GeoPoint(35.6717, 139.7650),
    ),
    GeofenceSpot(
        id = "kanda",
        name = "神田",
        category = "駅",
        position = GeoPoint(35.6918, 139.7709),
    ),
    GeofenceSpot(
        id = "imperial-east-garden",
        name = "皇居東御苑",
        category = "公園",
        position = GeoPoint(35.6852, 139.7536),
    ),
    GeofenceSpot(
        id = "tsukiji",
        name = "築地",
        category = "市場跡地",
        position = GeoPoint(35.6655, 139.7707),
    ),
    GeofenceSpot(
        id = "akihabara",
        name = "秋葉原",
        category = "電気街",
        position = GeoPoint(35.6984, 139.7731),
    ),
    GeofenceSpot(
        id = "ueno",
        name = "上野",
        category = "公園・駅",
        position = GeoPoint(35.7141, 139.7741),
    ),
)

internal fun spotsWithinRadius(
    center: GeoPointInterface,
    radiusMeters: Double,
): List<GeofenceSpot> = GEOFENCE_SPOTS.filter { spot ->
    geofenceDistanceMeters(center, spot.position) <= radiusMeters
}

private fun formatDistance(meters: Double): String =
    if (meters >= 1000.0) {
        String.format(Locale.US, "%.2f km", meters / 1000.0)
    } else {
        String.format(Locale.US, "%.0f m", meters)
    }

private fun formatRadius(meters: Float): String =
    String.format(Locale.US, "%,.0f m", meters)

@Composable
fun CircleGeofenceScreen(modifier: Modifier = Modifier) {
    var useOpenMobileMaps by remember { mutableStateOf(false) }
    var center by remember { mutableStateOf<GeoPoint>(TOKYO_STATION) }
    var radiusMeters by remember { mutableFloatStateOf(INITIAL_RADIUS_METERS) }
    var fillOpacity by remember { mutableFloatStateOf(INITIAL_OPACITY) }
    var selectedSpotId by remember { mutableStateOf<String?>(null) }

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

    // clickable = false が重要。true のままだと円の内側のタップが
    // CircleManager.find に拾われて CircleEvent になり、地図クリックへ
    // 届かないため「タップで中心を移動」が円内だけ効かなくなる。
    val circleState = remember {
        CircleState(
            center = TOKYO_STATION,
            radiusMeters = INITIAL_RADIUS_METERS.toDouble(),
            id = "geofence-circle",
            clickable = false,
            geodesic = true,
            strokeColor = INSIDE_COLOR,
            strokeWidth = 3.dp,
            fillColor = INSIDE_COLOR.copy(alpha = INITIAL_OPACITY),
            zIndex = 1,
        )
    }

    val insideIcons = remember {
        GEOFENCE_SPOTS.associate { spot ->
            spot.id to ColorDefaultIcon(
                fillColor = INSIDE_COLOR,
                strokeColor = Color.White,
                strokeWidth = 2.dp,
                label = spot.name,
                labelTextColor = Color.White,
                labelTextSize = 11.sp,
            )
        }
    }
    val outsideIcons = remember {
        GEOFENCE_SPOTS.associate { spot ->
            spot.id to ColorDefaultIcon(
                fillColor = OUTSIDE_COLOR,
                strokeColor = Color.White,
                strokeWidth = 2.dp,
                label = spot.name,
                labelTextColor = Color.White,
                labelTextSize = 11.sp,
            )
        }
    }

    // MarkerState は一度だけ作り、半径変更時は icon を差し替える。
    // icon は MarkerFingerPrint に含まれるので、in-place 変更が 5ms サンプリングで
    // プロバイダへ届く（OverlayCollector の更新経路）。
    val markerStates = remember {
        GEOFENCE_SPOTS.associate { spot ->
            spot.id to MarkerState(
                position = spot.position,
                id = "geofence-spot-${spot.id}",
                icon = if (geofenceDistanceMeters(TOKYO_STATION, spot.position) <= INITIAL_RADIUS_METERS.toDouble()) {
                    insideIcons.getValue(spot.id)
                } else {
                    outsideIcons.getValue(spot.id)
                },
                zIndex = 2,
                onClick = { selectedSpotId = spot.id },
            )
        }
    }

    val centerMarkerState = remember {
        MarkerState(
            position = TOKYO_STATION,
            id = "geofence-center",
            icon = ColorDefaultIcon(
                fillColor = CENTER_COLOR,
                strokeColor = Color.White,
                strokeWidth = 2.dp,
                label = "中心",
                labelTextColor = Color.White,
                labelTextSize = 11.sp,
            ),
            zIndex = 3,
            clickable = false,
        )
    }

    val spotDistances = GEOFENCE_SPOTS.associate { spot ->
        spot.id to geofenceDistanceMeters(center, spot.position)
    }
    val insideSpots = GEOFENCE_SPOTS.filter { spot ->
        spotDistances.getValue(spot.id) <= radiusMeters.toDouble()
    }
    val outsideCount = GEOFENCE_SPOTS.size - insideSpots.size

    SideEffect {
        GEOFENCE_SPOTS.forEach { spot ->
            val inside = spotDistances.getValue(spot.id) <= radiusMeters.toDouble()
            markerStates.getValue(spot.id).icon =
                if (inside) insideIcons.getValue(spot.id) else outsideIcons.getValue(spot.id)
        }
    }

    fun moveCenter(point: GeoPoint) {
        center = point
        circleState.center = point
        centerMarkerState.position = point
        selectedSpotId = null
    }

    // 切り替え先に、いま見ていたカメラ位置を引き継ぐ
    LaunchedEffect(useOpenMobileMaps) {
        if (useOpenMobileMaps) {
            openMobileMapsState.moveCameraTo(mapLibreState.cameraPosition)
        } else {
            mapLibreState.moveCameraTo(openMobileMapsState.cameraPosition)
        }
    }

    val selectedSpot = GEOFENCE_SPOTS.firstOrNull { it.id == selectedSpotId }
    val mapContent: @Composable MapViewScope.() -> Unit = {
        Circle(circleState)
        GEOFENCE_SPOTS.forEach { spot -> Marker(markerStates.getValue(spot.id)) }
        Marker(centerMarkerState)
        selectedSpot?.let { spot ->
            val distance = spotDistances.getValue(spot.id)
            InfoBubble(marker = markerStates.getValue(spot.id)) {
                Column {
                    Text(spot.name, fontWeight = FontWeight.Bold)
                    Text("${spot.category} / 中心から ${formatDistance(distance)}")
                    Text(
                        if (distance <= radiusMeters.toDouble()) "圏内" else "圏外",
                        color = if (distance <= radiusMeters.toDouble()) INSIDE_COLOR else OUTSIDE_COLOR,
                        fontWeight = FontWeight.Bold,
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
                onMapClick = { point -> moveCenter(point) },
                content = mapContent,
            )
        } else {
            MapLibreMapView(
                modifier = Modifier.fillMaxSize(),
                state = mapLibreState,
                onMapClick = { point -> moveCenter(point) },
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
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = "Circle ジオフェンス / 半径 ${formatRadius(radiusMeters)}",
                    style = MaterialTheme.typography.titleSmall,
                )
                Row(
                    modifier = Modifier.padding(top = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    LegendDot(color = INSIDE_COLOR, label = "圏内 ${insideSpots.size}件")
                    LegendDot(color = OUTSIDE_COLOR, label = "圏外 ${outsideCount}件")
                }
                Text(
                    text = "中心: ${String.format(Locale.US, "%.5f, %.5f", center.latitude, center.longitude)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 2.dp),
                )
                Text(
                    text = "プロバイダ: ${if (useOpenMobileMaps) "Open Mobile Maps" else "MapLibre"}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Button(
                    onClick = { useOpenMobileMaps = !useOpenMobileMaps },
                    modifier = Modifier.padding(top = 6.dp),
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
            Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                Text(
                    text = "半径: ${formatRadius(radiusMeters)}（${MIN_RADIUS_METERS.toInt()}〜${MAX_RADIUS_METERS.toInt()} m）",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Slider(
                    value = radiusMeters,
                    onValueChange = { value ->
                        radiusMeters = value
                        circleState.radiusMeters = value.toDouble()
                    },
                    valueRange = MIN_RADIUS_METERS..MAX_RADIUS_METERS,
                    steps = 17,
                )
                Text(
                    text = "塗りの不透明度: ${(fillOpacity * 100).roundToInt()}%",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Slider(
                    value = fillOpacity,
                    onValueChange = { value ->
                        fillOpacity = value
                        circleState.fillColor = INSIDE_COLOR.copy(alpha = value)
                    },
                    valueRange = 0.05f..0.80f,
                )
                Text(
                    text = "地図をタップするとジオフェンスの中心が移動します。" +
                        "マーカーをタップすると距離と圏内外を表示します。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp),
                )
                Button(
                    onClick = {
                        moveCenter(TOKYO_STATION)
                        activeState.moveCameraTo(INITIAL_CAMERA, durationMillis = 600L)
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant,
                        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    ),
                ) {
                    Text("中心を東京駅に戻す")
                }
            }
        }
    }
}

@Composable
private fun LegendDot(color: Color, label: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box(
            modifier = Modifier
                .size(10.dp)
                .background(color = color, shape = CircleShape),
        )
        Text(text = label, style = MaterialTheme.typography.bodySmall)
    }
}
