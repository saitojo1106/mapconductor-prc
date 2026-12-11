package com.example.mapconductorprc.demos

import androidx.compose.foundation.isSystemInDarkTheme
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mapconductor.compose.MapViewScope
import com.mapconductor.compose.info.InfoBubble
import com.mapconductor.compose.marker.Marker
import com.mapconductor.compose.polygon.Polygon
import com.mapconductor.compose.polyline.Polyline
import com.mapconductor.core.features.GeoPoint
import com.mapconductor.core.map.AttributionRule
import com.mapconductor.core.map.MapCameraPosition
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

private val TOKYO_STATION = GeoPoint(35.6812, 139.7671)
private val KANDA_STATION = GeoPoint(35.6918, 139.7709)
private val AKIHABARA_STATION = GeoPoint(35.6984, 139.7731)

private val IMPERIAL_PALACE = listOf(
    GeoPoint(35.6895, 139.7505),
    GeoPoint(35.6890, 139.7570),
    GeoPoint(35.6838, 139.7585),
    GeoPoint(35.6790, 139.7555),
    GeoPoint(35.6795, 139.7490),
    GeoPoint(35.6850, 139.7470),
)

private val INITIAL_CAMERA = MapCameraPosition(
    position = TOKYO_STATION,
    zoom = 13.5,
)

internal enum class MapStyleThemeMode(val label: String) {
    SYSTEM("システム連動"),
    LIGHT("ライト"),
    DARK("ダーク"),
    ;

    override fun toString(): String = label
}

internal enum class MapStyleTag(val label: String) {
    LIGHT("ライト"),
    MONO("モノクロ"),
    DARK("ダーク"),
    ;

    override fun toString(): String = label
}

internal fun resolveEffectiveDark(mode: MapStyleThemeMode, systemInDarkTheme: Boolean): Boolean =
    when (mode) {
        MapStyleThemeMode.SYSTEM -> systemInDarkTheme
        MapStyleThemeMode.LIGHT -> false
        MapStyleThemeMode.DARK -> true
    }

internal data class MapLibreStyleEntry(
    val key: String,
    val label: String,
    val tag: MapStyleTag,
    val custom: Boolean,
    val design: MapLibreDesign,
    val note: String,
)

internal data class OpenMobileMapsStyleEntry(
    val key: String,
    val label: String,
    val tag: MapStyleTag,
    val custom: Boolean,
    val design: OpenMobileMapsDesign,
    val note: String,
)

// MapConductor 1.3.1 の MapLibreDesign プリセット全9件（コンパニオンのプロパティ）と、
// 公開スタイル URL を渡したカスタム1件。プリセットにはダーク系が無いため、カスタムで補う。
internal val MAPLIBRE_STYLE_ENTRIES: List<MapLibreStyleEntry> = listOf(
    MapLibreStyleEntry(
        key = "osm-bright-ja",
        label = "OsmBrightJa",
        tag = MapStyleTag.LIGHT,
        custom = false,
        design = MapLibreDesign.OsmBrightJa,
        note = "既定のライト系。タイルは tile.openstreetmap.jp の osm-bright-ja",
    ),
    MapLibreStyleEntry(
        key = "osm-bright",
        label = "OsmBright",
        tag = MapStyleTag.LIGHT,
        custom = false,
        design = MapLibreDesign.OsmBright,
        note = "osm-bright-ja の基になった標準スタイル",
    ),
    MapLibreStyleEntry(
        key = "osm-bright-en",
        label = "OsmBrightEn",
        tag = MapStyleTag.LIGHT,
        custom = false,
        design = MapLibreDesign.OsmBrightEn,
        note = "osm-bright 系の英語ラベル版",
    ),
    MapLibreStyleEntry(
        key = "maptiler-basic-ja",
        label = "MapTilerBasicJa",
        tag = MapStyleTag.LIGHT,
        custom = false,
        design = MapLibreDesign.MapTilerBasicJa,
        note = "MapTiler Basic 系の日本語版",
    ),
    MapLibreStyleEntry(
        key = "maptiler-basic-en",
        label = "MapTilerBasicEn",
        tag = MapStyleTag.LIGHT,
        custom = false,
        design = MapLibreDesign.MapTilerBasicEn,
        note = "MapTiler Basic 系の英語版",
    ),
    MapLibreStyleEntry(
        key = "maptiler-toner-ja",
        label = "MapTilerTonerJa",
        tag = MapStyleTag.MONO,
        custom = false,
        design = MapLibreDesign.MapTilerTonerJa,
        note = "モノクロ系。地名・境界のみが残り、オーバーレイが映えやすい",
    ),
    MapLibreStyleEntry(
        key = "maptiler-toner-en",
        label = "MapTilerTonerEn",
        tag = MapStyleTag.MONO,
        custom = false,
        design = MapLibreDesign.MapTilerTonerEn,
        note = "MapTiler Toner 系の英語版",
    ),
    MapLibreStyleEntry(
        key = "openmaptiles",
        label = "OpenMapTiles",
        tag = MapStyleTag.LIGHT,
        custom = false,
        design = MapLibreDesign.OpenMapTiles,
        note = "OpenMapTiles 公式スタイル（tile.openstreetmap.jp 経由）",
    ),
    MapLibreStyleEntry(
        key = "demo-tiles",
        label = "DemoTiles",
        tag = MapStyleTag.LIGHT,
        custom = false,
        design = MapLibreDesign.DemoTiles,
        note = "demotiles.maplibre.org の公式デモスタイル",
    ),
    MapLibreStyleEntry(
        key = "custom-carto-dark-matter",
        label = "カスタム: CARTO Dark Matter",
        tag = MapStyleTag.DARK,
        custom = true,
        design = MapLibreDesign(
            id = "custom-carto-dark-matter",
            styleJsonURL = "https://basemaps.cartocdn.com/gl/dark-matter-gl-style/style.json",
            attributionRules = listOf(
                AttributionRule(attribution = "© OpenStreetMap contributors © CARTO"),
            ),
        ),
        note = "公開 GL スタイル JSON を渡したカスタム。プリセットにダーク系が無いためこちらでダークを担う",
    ),
)

// MapConductor 1.3.1 の OpenMobileMapsDesign プリセット全3件と、カスタム1件。
// こちらもプリセットは全てライト系で、ダークはラスタータイルのカスタムで補う。
internal val OPENMOBILEMAPS_STYLE_ENTRIES: List<OpenMobileMapsStyleEntry> = listOf(
    OpenMobileMapsStyleEntry(
        key = "osm-japan",
        label = "OpenStreetMapJapan",
        tag = MapStyleTag.LIGHT,
        custom = false,
        design = OpenMobileMapsDesign.OpenStreetMapJapan,
        note = "既定のライト系。tile.openstreetmap.jp のラスタータイル",
    ),
    OpenMobileMapsStyleEntry(
        key = "osm",
        label = "OpenStreetMap",
        tag = MapStyleTag.LIGHT,
        custom = false,
        design = OpenMobileMapsDesign.OpenStreetMap,
        note = "tile.openstreetmap.org の標準ラスタータイル",
    ),
    OpenMobileMapsStyleEntry(
        key = "opentopomap",
        label = "OpenTopoMap",
        tag = MapStyleTag.LIGHT,
        custom = false,
        design = OpenMobileMapsDesign.OpenTopoMap,
        note = "等高線入りの地形図系ラスタータイル",
    ),
    OpenMobileMapsStyleEntry(
        key = "custom-carto-dark-all",
        label = "カスタム: CARTO dark_all",
        tag = MapStyleTag.DARK,
        custom = true,
        design = OpenMobileMapsDesign(
            id = "custom-carto-dark-all",
            tileUrlTemplate = "https://a.basemaps.cartocdn.com/dark_all/{z}/{x}/{y}.png",
            tileSize = 256,
            attributionRules = listOf(
                AttributionRule(attribution = "© OpenStreetMap contributors © CARTO"),
            ),
        ),
        note = "ダーク系ラスタータイルのカスタム。{s} は置換されないためサブドメインは a 固定",
    ),
)

internal fun mapLibreEntryForTheme(dark: Boolean): MapLibreStyleEntry =
    if (dark) {
        MAPLIBRE_STYLE_ENTRIES.single { it.custom && it.tag == MapStyleTag.DARK }
    } else {
        MAPLIBRE_STYLE_ENTRIES.single { it.key == "osm-bright-ja" }
    }

internal fun openMobileMapsEntryForTheme(dark: Boolean): OpenMobileMapsStyleEntry =
    if (dark) {
        OPENMOBILEMAPS_STYLE_ENTRIES.single { it.custom && it.tag == MapStyleTag.DARK }
    } else {
        OPENMOBILEMAPS_STYLE_ENTRIES.single { it.key == "osm-japan" }
    }

internal fun filterMapLibreEntries(tag: MapStyleTag?): List<MapLibreStyleEntry> =
    if (tag == null) MAPLIBRE_STYLE_ENTRIES else MAPLIBRE_STYLE_ENTRIES.filter { it.tag == tag }

internal fun filterOpenMobileMapsEntries(tag: MapStyleTag?): List<OpenMobileMapsStyleEntry> =
    if (tag == null) OPENMOBILEMAPS_STYLE_ENTRIES else OPENMOBILEMAPS_STYLE_ENTRIES.filter { it.tag == tag }

internal data class OverlayPalette(
    val markerFill: Color,
    val markerStroke: Color,
    val markerLabel: Color,
    val markerLabelStroke: Color,
    val polyline: Color,
    val polygonFill: Color,
    val polygonStroke: Color,
)

// 背景スタイルの明暗に合わせてオーバーレイ色を差し替える。ライト背景では赤系、
// ダーク背景では琥珀＋水色で、どちらでもマーカー・線・面が埋もれないようにする。
internal fun overlayPalette(dark: Boolean): OverlayPalette =
    if (dark) {
        OverlayPalette(
            markerFill = Color(0xFFFFC107),
            markerStroke = Color(0xFF212121),
            markerLabel = Color(0xFF212121),
            markerLabelStroke = Color(0xFFFFC107),
            polyline = Color(0xFF00E5FF),
            polygonFill = Color(0xFF00E5FF).copy(alpha = 0.35f),
            polygonStroke = Color(0xFF00E5FF),
        )
    } else {
        OverlayPalette(
            markerFill = Color(0xFFE60012),
            markerStroke = Color.White,
            markerLabel = Color.White,
            markerLabelStroke = Color.Black,
            polyline = Color(0xFFC62828),
            polygonFill = Color.Magenta.copy(alpha = 0.35f),
            polygonStroke = Color(0xFFAD1457),
        )
    }

private data class StyleStation(
    val id: String,
    val name: String,
    val shortLabel: String,
    val position: GeoPoint,
)

private val STYLE_STATIONS = listOf(
    StyleStation("tokyo", "東京駅", "東京", TOKYO_STATION),
    StyleStation("kanda", "神田駅", "神田", KANDA_STATION),
    StyleStation("akihabara", "秋葉原駅", "秋葉原", AKIHABARA_STATION),
)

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

private fun stationIcon(palette: OverlayPalette, station: StyleStation): ColorDefaultIcon =
    ColorDefaultIcon(
        fillColor = palette.markerFill,
        strokeColor = palette.markerStroke,
        strokeWidth = 2.dp,
        label = station.shortLabel,
        labelTextColor = palette.markerLabel,
        labelTextSize = 14.sp,
        labelStrokeColor = palette.markerLabelStroke,
    )

@Composable
fun MapStyleDarkModeScreen(modifier: Modifier = Modifier) {
    var useOpenMobileMaps by remember { mutableStateOf(false) }
    var themeMode by remember { mutableStateOf(MapStyleThemeMode.SYSTEM) }
    var tagFilter by remember { mutableStateOf<MapStyleTag?>(null) }
    var selectedMapLibreKey by remember { mutableStateOf(mapLibreEntryForTheme(dark = false).key) }
    var selectedOpenMobileMapsKey by remember { mutableStateOf(openMobileMapsEntryForTheme(dark = false).key) }
    var selectedMarker by remember { mutableStateOf<MarkerState?>(null) }

    val systemInDarkTheme = isSystemInDarkTheme()
    val effectiveDark = resolveEffectiveDark(themeMode, systemInDarkTheme)
    val palette = overlayPalette(dark = effectiveDark)

    val mapLibreState = rememberMapLibreMapViewState(
        cameraPosition = INITIAL_CAMERA,
        mapDesign = mapLibreEntryForTheme(dark = false).design,
    )
    val openMobileMapsState = rememberOpenMobileMapsMapViewState(
        cameraPosition = INITIAL_CAMERA,
        mapDesign = openMobileMapsEntryForTheme(dark = false).design,
    )

    val markers = remember {
        STYLE_STATIONS.map { station ->
            MarkerState(
                position = station.position,
                id = station.id,
                icon = stationIcon(overlayPalette(dark = false), station),
                onClick = { selectedMarker = it },
            )
        }
    }

    val polylineState = remember {
        PolylineState(
            points = listOf(TOKYO_STATION, KANDA_STATION, AKIHABARA_STATION),
            strokeColor = overlayPalette(dark = false).polyline,
            strokeWidth = 6.dp,
        )
    }

    val polygonState = remember {
        val initial = overlayPalette(dark = false)
        PolygonState(
            points = IMPERIAL_PALACE,
            fillColor = initial.polygonFill,
            strokeColor = initial.polygonStroke,
            strokeWidth = 2.dp,
        )
    }

    // スタイルを手で選んだら、その明暗に合わせてテーマも固定する（システム連動はボタンで再開）。
    fun selectMapLibreEntry(entry: MapLibreStyleEntry) {
        selectedMapLibreKey = entry.key
        mapLibreState.mapDesignType = entry.design
        themeMode = if (entry.tag == MapStyleTag.DARK) MapStyleThemeMode.DARK else MapStyleThemeMode.LIGHT
    }

    fun selectOpenMobileMapsEntry(entry: OpenMobileMapsStyleEntry) {
        selectedOpenMobileMapsKey = entry.key
        openMobileMapsState.mapDesignType = entry.design
        themeMode = if (entry.tag == MapStyleTag.DARK) MapStyleThemeMode.DARK else MapStyleThemeMode.LIGHT
    }

    fun applyThemeMode(mode: MapStyleThemeMode) {
        themeMode = mode
        val dark = resolveEffectiveDark(mode, systemInDarkTheme)
        val mapLibreEntry = mapLibreEntryForTheme(dark = dark)
        selectedMapLibreKey = mapLibreEntry.key
        mapLibreState.mapDesignType = mapLibreEntry.design
        val openMobileMapsEntry = openMobileMapsEntryForTheme(dark = dark)
        selectedOpenMobileMapsKey = openMobileMapsEntry.key
        openMobileMapsState.mapDesignType = openMobileMapsEntry.design
    }

    // システム連動中は、OS のダーク設定が変わるたびに両プロバイダの既定スタイルを追従させる
    LaunchedEffect(themeMode, systemInDarkTheme) {
        if (themeMode == MapStyleThemeMode.SYSTEM) {
            val dark = resolveEffectiveDark(themeMode, systemInDarkTheme)
            val mapLibreEntry = mapLibreEntryForTheme(dark = dark)
            if (selectedMapLibreKey != mapLibreEntry.key) {
                selectedMapLibreKey = mapLibreEntry.key
                mapLibreState.mapDesignType = mapLibreEntry.design
            }
            val openMobileMapsEntry = openMobileMapsEntryForTheme(dark = dark)
            if (selectedOpenMobileMapsKey != openMobileMapsEntry.key) {
                selectedOpenMobileMapsKey = openMobileMapsEntry.key
                openMobileMapsState.mapDesignType = openMobileMapsEntry.design
            }
        }
    }

    // 実効テーマが変わったらオーバーレイ色だけを差し替える（State のプロパティ変更で再描画）
    LaunchedEffect(effectiveDark) {
        val next = overlayPalette(dark = effectiveDark)
        polylineState.strokeColor = next.polyline
        polylineState.strokeWidth = if (effectiveDark) 7.dp else 6.dp
        polygonState.fillColor = next.polygonFill
        polygonState.strokeColor = next.polygonStroke
        markers.forEach { marker ->
            val station = STYLE_STATIONS.single { it.id == marker.id }
            marker.icon = stationIcon(next, station)
        }
    }

    val mapContent: @Composable MapViewScope.() -> Unit = {
        Polyline(polylineState)
        Polygon(polygonState)
        markers.forEach { marker -> Marker(marker) }

        selectedMarker?.let { marker ->
            val station = STYLE_STATIONS.firstOrNull { it.id == marker.id }
            InfoBubble(
                marker = marker,
                bubbleColor = if (effectiveDark) Color(0xFF263238) else Color.White,
                borderColor = palette.markerFill,
                borderWidth = 2.dp,
                contentPadding = 12.dp,
                cornerRadius = 12.dp,
            ) {
                Column {
                    Text(
                        text = station?.name ?: "地点",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = if (effectiveDark) Color.White else Color(0xFF212121),
                    )
                    Text(
                        text = "マーカー色 / 線 / 面は${if (effectiveDark) "ダーク用" else "ライト用"}パレット",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (effectiveDark) Color(0xFFB0BEC5) else Color(0xFF424242),
                    )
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

    val currentMapLibreEntry = MAPLIBRE_STYLE_ENTRIES.single { it.key == selectedMapLibreKey }
    val currentOpenMobileMapsEntry =
        OPENMOBILEMAPS_STYLE_ENTRIES.single { it.key == selectedOpenMobileMapsKey }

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
                    (if (useOpenMobileMaps) "Open Mobile Maps / ${currentOpenMobileMapsEntry.label}"
                    else "MapLibre / ${currentMapLibreEntry.label}"),
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    "テーマ $themeMode / " +
                        if (effectiveDark) "ダーク用オーバーレイ" else "ライト用オーバーレイ",
                    style = MaterialTheme.typography.bodySmall,
                )
                Button(
                    onClick = { useOpenMobileMaps = !useOpenMobileMaps },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp),
                    contentPadding = STYLE_BUTTON_PADDING,
                ) {
                    Text(
                        if (useOpenMobileMaps) "MapLibre へ" else "OMM へ",
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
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
                Text(
                    "テーマモード（OS 設定に追従）",
                    style = MaterialTheme.typography.bodySmall,
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    MapStyleThemeMode.entries.forEach { mode ->
                        Button(
                            onClick = { applyThemeMode(mode) },
                            modifier = Modifier.weight(1f),
                            contentPadding = STYLE_BUTTON_PADDING,
                            colors = selectionButtonColors(themeMode == mode),
                        ) {
                            Text(
                                mode.label,
                                style = MaterialTheme.typography.labelMedium,
                                maxLines = 1,
                            )
                        }
                    }
                }
                Text(
                    text = "スタイル分類で絞り込み",
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(top = 6.dp),
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Button(
                        onClick = { tagFilter = null },
                        modifier = Modifier.weight(1f),
                        contentPadding = STYLE_BUTTON_PADDING,
                        colors = selectionButtonColors(tagFilter == null),
                    ) {
                        Text(
                            "すべて",
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1,
                        )
                    }
                    MapStyleTag.entries.forEach { tag ->
                        Button(
                            onClick = { tagFilter = tag },
                            modifier = Modifier.weight(1f),
                            contentPadding = STYLE_BUTTON_PADDING,
                            colors = selectionButtonColors(tagFilter == tag),
                        ) {
                            Text(
                                tag.label,
                                style = MaterialTheme.typography.labelMedium,
                                maxLines = 1,
                            )
                        }
                    }
                }
                Text(
                    text = "スタイル（${if (useOpenMobileMaps) "Open Mobile Maps" else "MapLibre"}）",
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(top = 6.dp),
                )
                LazyRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (useOpenMobileMaps) {
                        items(filterOpenMobileMapsEntries(tagFilter), key = { it.key }) { entry ->
                            Button(
                                onClick = { selectOpenMobileMapsEntry(entry) },
                                colors = selectionButtonColors(selectedOpenMobileMapsKey == entry.key),
                            ) {
                                Text(entry.label)
                            }
                        }
                    } else {
                        items(filterMapLibreEntries(tagFilter), key = { it.key }) { entry ->
                            Button(
                                onClick = { selectMapLibreEntry(entry) },
                                colors = selectionButtonColors(selectedMapLibreKey == entry.key),
                            ) {
                                Text(entry.label)
                            }
                        }
                    }
                }
                if (useOpenMobileMaps) {
                    Text(
                        text = "${currentOpenMobileMapsEntry.tag} / " +
                            "${if (currentOpenMobileMapsEntry.custom) "カスタム / " else ""}" +
                            "${currentOpenMobileMapsEntry.note}\n${currentOpenMobileMapsEntry.design.tileUrlTemplate}",
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                } else {
                    Text(
                        text = "${currentMapLibreEntry.tag} / " +
                            "${if (currentMapLibreEntry.custom) "カスタム / " else ""}" +
                            "${currentMapLibreEntry.note}\n${currentMapLibreEntry.design.styleJsonURL}",
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                }
                Text(
                    text = "マーカータップ時の吹き出し色もテーマに追従します",
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        }
    }
}

private val STYLE_BUTTON_PADDING = PaddingValues(horizontal = 4.dp, vertical = 6.dp)
