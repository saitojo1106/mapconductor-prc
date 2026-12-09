package com.example.mapconductorprc.demos

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.example.mapconductorprc.R
import com.mapconductor.compose.MapViewScope
import com.mapconductor.compose.info.InfoBubble
import com.mapconductor.compose.marker.Marker
import com.mapconductor.core.features.GeoPoint
import com.mapconductor.core.map.MapCameraPosition
import com.mapconductor.core.marker.ColorDefaultIcon
import com.mapconductor.core.marker.ImageIcon
import com.mapconductor.core.marker.MarkerIconInterface
import com.mapconductor.core.marker.MarkerState
import com.mapconductor.icons.CircleIcon
import com.mapconductor.icons.FlagIcon
import com.mapconductor.icons.MapIconGlyph
import com.mapconductor.icons.PinGlyphIcon
import com.mapconductor.icons.RoundInfoBubbleIcon
import com.mapconductor.maplibre.MapLibreDesign
import com.mapconductor.maplibre.MapLibreMapView
import com.mapconductor.maplibre.rememberMapLibreMapViewState
import com.mapconductor.openmobilemaps.OpenMobileMapsDesign
import com.mapconductor.openmobilemaps.OpenMobileMapsMapView
import com.mapconductor.openmobilemaps.rememberOpenMobileMapsMapViewState
import java.util.Locale

private val TOKYO_STATION = GeoPoint(35.6812, 139.7671)
private val KANDA_STATION = GeoPoint(35.6918, 139.7709)
private val AKIHABARA_STATION = GeoPoint(35.6984, 139.7731)
private val OTEMACHI_STATION = GeoPoint(35.6876, 139.7657)
private val NIHONBASHI_STATION = GeoPoint(35.6834, 139.7745)
private val YURAKUCHO_STATION = GeoPoint(35.6752, 139.7633)

private val INITIAL_CAMERA = MapCameraPosition(
    position = TOKYO_STATION,
    zoom = 13.5,
)

// PinGlyphIcon に渡す自作グリフ（24x24 viewBox の単色シルエット）。
// MapIconGlyph の id は小文字英数字と . / _ のみが使える。
private val TRAIN_GLYPH = MapIconGlyph(
    id = "demo.train",
    pathData = "M6 21 L6 7 L9 3 L15 3 L18 7 L18 21 L15 21 L15 18 L9 18 L9 21 Z",
)

private data class StationInfo(
    val id: String,
    val name: String,
    val iconApi: String,
    val note: String,
    val accentColor: Color,
)

private class StationSpec(
    val info: StationInfo,
    val position: GeoPoint,
    val icon: MarkerIconInterface,
)

private class StationMarker(
    val spec: StationSpec,
    val state: MarkerState,
)

@Composable
fun CustomIconsScreen(modifier: Modifier = Modifier) {
    var useOpenMobileMaps by remember { mutableStateOf(false) }
    var selectedMarker by remember { mutableStateOf<MarkerState?>(null) }

    val mapLibreState = rememberMapLibreMapViewState(
        cameraPosition = INITIAL_CAMERA,
        mapDesign = MapLibreDesign.OsmBrightJa,
    )
    val openMobileMapsState = rememberOpenMobileMapsMapViewState(
        cameraPosition = INITIAL_CAMERA,
        mapDesign = OpenMobileMapsDesign.OpenStreetMapJapan,
    )

    val context = LocalContext.current
    val defaultMarkerDrawable = remember(context) {
        ContextCompat.getDrawable(context, com.mapconductor.core.R.drawable.default_marker)
    }
    val stationPinDrawable = remember(context) {
        ContextCompat.getDrawable(context, R.drawable.ic_demo_station_pin)
    }

    // 駅ごとに使うアイコン API を替える。アイコンは Bitmap 化してキャッシュされるため、
    // 再コンポジションで作り直さないよう remember で一度だけ作る。
    val markers = remember(defaultMarkerDrawable, stationPinDrawable) {
        val specs = listOf(
            StationSpec(
                info = StationInfo(
                    id = "tokyo",
                    name = "東京駅",
                    iconApi = "core: ColorDefaultIcon",
                    note = "標準ピンの色・縁・ラベルだけを差し替えたもの",
                    accentColor = Color(0xFFE60012),
                ),
                position = TOKYO_STATION,
                icon = ColorDefaultIcon(
                    fillColor = Color(0xFFE60012),
                    strokeColor = Color.White,
                    strokeWidth = 2.dp,
                    scale = 1.15f,
                    label = "東京",
                    labelTextColor = Color.White,
                    labelTextSize = 15.sp,
                    labelStrokeColor = Color.Black,
                ),
            ),
            StationSpec(
                info = StationInfo(
                    id = "kanda",
                    name = "神田駅",
                    iconApi = "icons: CircleIcon",
                    note = "Canvas で描く円。anchor が左中央 (0, 0.5) のため座標の右に寄る",
                    accentColor = Color(0xFF1976D2),
                ),
                position = KANDA_STATION,
                icon = CircleIcon(
                    fillColor = Color(0xFF1976D2),
                    strokeColor = Color.White,
                    strokeWidth = 2.dp,
                    iconSize = 36.dp,
                ),
            ),
            StationSpec(
                info = StationInfo(
                    id = "akihabara",
                    name = "秋葉原駅",
                    iconApi = "icons: FlagIcon",
                    note = "旗と旗竿を描くアイコン。anchor は旗竿の付け根 (0.176, 0.91)",
                    accentColor = Color(0xFFEF6C00),
                ),
                position = AKIHABARA_STATION,
                icon = FlagIcon(
                    fillColor = Color(0xFFFF8C00),
                    strokeColor = Color.White,
                    strokeWidth = 1.5.dp,
                    iconSize = 40.dp,
                ),
            ),
            StationSpec(
                info = StationInfo(
                    id = "otemachi",
                    name = "大手町駅",
                    iconApi = "icons: PinGlyphIcon",
                    note = "標準ピンの中に自作の電車グリフ（SVG path）を入れたもの",
                    accentColor = Color(0xFF2E7D32),
                ),
                position = OTEMACHI_STATION,
                icon = PinGlyphIcon(
                    glyph = TRAIN_GLYPH,
                    fillColor = Color(0xFF2E7D32),
                    glyphColor = Color.White,
                    strokeColor = Color.White,
                    strokeWidth = 2.dp,
                    scale = 1.1f,
                ),
            ),
            StationSpec(
                info = StationInfo(
                    id = "nihonbashi",
                    name = "日本橋駅",
                    iconApi = "icons: RoundInfoBubbleIcon",
                    note = "吹き出し型アイコン自体に、小さなアイコンとラベルを同梱したもの",
                    accentColor = Color(0xFF37474F),
                ),
                position = NIHONBASHI_STATION,
                icon = if (defaultMarkerDrawable != null) {
                    RoundInfoBubbleIcon(
                        iconDrawable = defaultMarkerDrawable,
                        label = "日本橋",
                        fillColor = Color.White,
                        iconSize = 32.dp,
                    )
                } else {
                    ColorDefaultIcon(fillColor = Color(0xFF37474F), label = "日本橋")
                },
            ),
            StationSpec(
                info = StationInfo(
                    id = "yurakucho",
                    name = "有楽町駅",
                    iconApi = "core: ImageIcon",
                    note = "自作ベクタ drawable を渡し、下端中央 (0.5, 1.0) をアンカーにしたもの",
                    accentColor = Color(0xFFE65100),
                ),
                position = YURAKUCHO_STATION,
                icon = if (stationPinDrawable != null) {
                    ImageIcon(
                        stationPinDrawable,
                        iconSize = 40.dp,
                        anchor = Offset(0.5f, 1.0f),
                        infoAnchor = Offset(0.5f, 0f),
                    )
                } else {
                    ColorDefaultIcon(fillColor = Color(0xFFFFC107), label = "有楽町")
                },
            ),
        )
        specs.map { spec ->
            StationMarker(
                spec = spec,
                state = MarkerState(
                    position = spec.position,
                    id = spec.info.id,
                    icon = spec.icon,
                    onClick = { selectedMarker = it },
                ),
            )
        }
    }

    // 地図に載せるものはプロバイダに関係なく一度だけ書き、どちらの MapView にも渡す
    val mapContent: @Composable MapViewScope.() -> Unit = {
        markers.forEach { station -> Marker(station.state) }

        selectedMarker?.let { marker ->
            val info = markers.firstOrNull { it.state.id == marker.id }?.spec?.info
            InfoBubble(
                marker = marker,
                bubbleColor = Color.White,
                borderColor = info?.accentColor ?: Color.Black,
                borderWidth = 2.dp,
                contentPadding = 14.dp,
                cornerRadius = 12.dp,
                tailSize = 10.dp,
            ) {
                Column(modifier = Modifier.width(220.dp)) {
                    if (info != null) {
                        Text(
                            text = info.name,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = Color(0xFF212121),
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = info.iconApi,
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Bold,
                            color = info.accentColor,
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = info.note,
                            style = MaterialTheme.typography.bodySmall,
                            color = Color(0xFF424242),
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = String.format(
                                Locale.US,
                                "%.4f, %.4f",
                                marker.position.latitude,
                                marker.position.longitude,
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = Color.Gray,
                        )
                    } else {
                        Text("駅情報が見つかりません")
                    }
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
                onMapClick = { selectedMarker = null },
                content = mapContent,
            )
        } else {
            MapLibreMapView(
                modifier = Modifier.fillMaxSize(),
                state = mapLibreState,
                onMapClick = { selectedMarker = null },
                content = mapContent,
            )
        }

        Button(
            onClick = { useOpenMobileMaps = !useOpenMobileMaps },
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(top = 8.dp),
        ) {
            Text(if (useOpenMobileMaps) "MapLibre に切り替え" else "Open Mobile Maps に切り替え")
        }
    }
}
