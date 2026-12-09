package com.example.mapconductorprc

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.mapconductorprc.demos.AnimatedMarkerScreen
import com.example.mapconductorprc.demos.BulkMarkersScreen
import com.example.mapconductorprc.demos.CameraEventsScreen
import com.example.mapconductorprc.demos.CircleGeofenceScreen
import com.example.mapconductorprc.demos.CurrentLocationScreen
import com.example.mapconductorprc.demos.CustomIconsScreen
import com.example.mapconductorprc.demos.DragAndTrackScreen
import com.example.mapconductorprc.demos.GeoJsonScreen
import com.example.mapconductorprc.demos.GroundRasterScreen
import com.example.mapconductorprc.demos.HeatmapScreen
import com.example.mapconductorprc.demos.InfoBubbleScreen
import com.example.mapconductorprc.demos.MapStyleDarkModeScreen
import com.example.mapconductorprc.demos.MarkerClusteringScreen
import com.example.mapconductorprc.demos.OsrmRoutingScreen
import com.example.mapconductorprc.demos.PolygonHolesScreen
import com.example.mapconductorprc.demos.PolylineAdvancedScreen
import com.example.mapconductorprc.demos.ProjectionOverlayScreen
import com.example.mapconductorprc.demos.SpotSearchSheetScreen

/**
 * デモ画面1件分の登録エントリ。
 *
 * 新しいデモを追加する場合は [demos] に1行足すだけ。
 * 表示先は demos 配下の画面 Composable を渡す。
 */
data class DemoEntry(
    val id: String,
    val title: String,
    val description: String,
    val content: @Composable () -> Unit,
)

private val demos: List<DemoEntry> = listOf(
    DemoEntry(
        id = "hello-map",
        title = "Hello Map (基本図形 & SDK切替)",
        description = "MapLibre / Open Mobile Maps 切替、基本図形、マーカー・吹き出し",
        content = { HelloMapScreen(modifier = Modifier.fillMaxSize()) },
    ),
    DemoEntry(
        id = "bulk-markers",
        title = "Bulk Markers (大量マーカー)",
        description = "100〜1,000件のマーカーを個別 Marker / バルク Markers で比較、SDK切替",
        content = { BulkMarkersScreen(modifier = Modifier.fillMaxSize()) },
    ),
    DemoEntry(
        id = "custom-icons",
        title = "Custom Icons (カスタムマーカーアイコン)",
        description = "色変更・画像・自作グリフなど MarkerIcon のカスタマイズ例、SDK切替",
        content = { CustomIconsScreen(modifier = Modifier.fillMaxSize()) },
    ),
    DemoEntry(
        id = "heatmap",
        title = "Heatmap (ヒートマップ)",
        description = "密度・重み付きポイントのヒートマップ、半径・不透明度・グラデーション切替、SDK切替",
        content = { HeatmapScreen(modifier = Modifier.fillMaxSize()) },
    ),
    DemoEntry(
        id = "geojson",
        title = "GeoJSON (GeoJSONレイヤー)",
        description = "GeoJSONの読み込み・種別別表示切替とカスタムスタイル、SDK切替",
        content = { GeoJsonScreen(modifier = Modifier.fillMaxSize()) },
    ),
    DemoEntry(
        id = "ground-raster",
        title = "Ground & Raster (GroundImage & RasterLayer)",
        description = "GroundImage貼付けとRasterLayer（地理院タイル）の重ね表示、不透明度調整、SDK切替",
        content = { GroundRasterScreen(modifier = Modifier.fillMaxSize()) },
    ),
    DemoEntry(
        id = "camera-events",
        title = "Camera Events (カメラ操作 & タップイベント)",
        description = "地図タップ・長押しでのピン追加と吹き出し、Boundsフィット・回転・チルト操作、SDK切替",
        content = { CameraEventsScreen(modifier = Modifier.fillMaxSize()) },
    ),
    DemoEntry(
        id = "polyline-advanced",
        title = "Polyline Advanced (複数ルート & 測地線)",
        description = "複数ルートの表示切替、geodesic/直線の切替、ポリラインのタップ判定、SDK切替",
        content = { PolylineAdvancedScreen(modifier = Modifier.fillMaxSize()) },
    ),
    DemoEntry(
        id = "polygon-holes",
        title = "Polygon Holes (穴あきポリゴン & 内外判定)",
        description = "穴あきポリゴンの表示切替、タップ位置の内外判定と吹き出し表示、SDK切替",
        content = { PolygonHolesScreen(modifier = Modifier.fillMaxSize()) },
    ),
    DemoEntry(
        id = "drag-and-track",
        title = "Drag & Track (マーカードラッグ & GPS軌跡)",
        description = "マーカーのドラッグ追従と擬似GPS軌跡の描画、現在地マーカーの移動、SDK切替",
        content = { DragAndTrackScreen(modifier = Modifier.fillMaxSize()) },
    ),
    DemoEntry(
        id = "circle-geofence",
        title = "Circle Geofence (円ジオフェンス & 内外判定)",
        description = "スライダーで円の半径を動的変更し、スポットの圏内外判定と件数表示、SDK切替",
        content = { CircleGeofenceScreen(modifier = Modifier.fillMaxSize()) },
    ),
    DemoEntry(
        id = "info-bubble",
        title = "Info Bubble (吹き出しの展開表示)",
        description = "マーカータップで吹き出しを開閉し、詳細パネルと移動アクションを表示",
        content = { InfoBubbleScreen(modifier = Modifier.fillMaxSize()) },
    ),
    DemoEntry(
        id = "marker-clustering",
        title = "Marker Clustering (マーカークラスタリング)",
        description = "近接マーカーのクラスタ表示切替とズーム連動、クラスタ内訳の確認",
        content = { MarkerClusteringScreen(modifier = Modifier.fillMaxSize()) },
    ),
    DemoEntry(
        id = "animated-marker",
        title = "Animated Marker (マーカーアニメーション)",
        description = "Drop / Bounce の標準アニメーションとイージング付きスムーズ移動・パルス演出、SDK切替",
        content = { AnimatedMarkerScreen(modifier = Modifier.fillMaxSize()) },
    ),
    DemoEntry(
        id = "map-style-dark-mode",
        title = "Map Style & Dark Mode (地図スタイル切替)",
        description = "OSM / MapTiler の各スタイルとダークモード切替、システム連動の配色",
        content = { MapStyleDarkModeScreen(modifier = Modifier.fillMaxSize()) },
    ),
    DemoEntry(
        id = "projection-overlay",
        title = "Projection Overlay (座標投影オーバーレイ)",
        description = "画面座標と地理座標の相互変換、追従ピンの精度とサポート状況の表示",
        content = { ProjectionOverlayScreen(modifier = Modifier.fillMaxSize()) },
    ),
    DemoEntry(
        id = "current-location",
        title = "Current Location (現在地表示)",
        description = "位置情報権限の取得と測位、現在地マーカーの追従、疑似現在地による動作確認、SDK切替",
        content = { CurrentLocationScreen(modifier = Modifier.fillMaxSize()) },
    ),
    DemoEntry(
        id = "osrm-routing",
        title = "OSRM Routing (経路検索 & ルート描画)",
        description = "OSRM API から経路を取得してポリライン描画、複数区間の切替と距離表示",
        content = { OsrmRoutingScreen(modifier = Modifier.fillMaxSize()) },
    ),
    DemoEntry(
        id = "spot-search-sheet",
        title = "Spot Search Sheet (スポット検索 BottomSheet)",
        description = "BottomSheet・カルーセル・地図マーカーを双方向に連動させたスポット検索 UI",
        content = { SpotSearchSheetScreen(modifier = Modifier.fillMaxSize()) },
    ),
    // 例: DemoEntry("foo", "Foo デモ", "説明", { FooScreen() }),
)

@Composable
fun CatalogScreen(modifier: Modifier = Modifier) {
    var selectedId by remember { mutableStateOf<String?>(null) }
    val selected = demos.firstOrNull { it.id == selectedId }

    if (selected != null) {
        BackHandler { selectedId = null }
        Column(modifier = modifier.fillMaxSize()) {
            TextButton(
                onClick = { selectedId = null },
                modifier = Modifier.statusBarsPadding(),
            ) {
                Text("← 戻る")
            }
            Text(
                text = selected.title,
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )
            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                selected.content()
            }
        }
    } else {
        Column(modifier = modifier.fillMaxSize()) {
            Text(
                text = "MapConductor デモカタログ",
                style = MaterialTheme.typography.headlineSmall,
                modifier = Modifier
                    .statusBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 16.dp),
            )
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 16.dp),
            ) {
                items(demos, key = { it.id }) { demo ->
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { selectedId = demo.id },
                    ) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Text(
                                text = demo.title,
                                style = MaterialTheme.typography.titleMedium,
                            )
                            Text(
                                text = demo.description,
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.padding(top = 4.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}
