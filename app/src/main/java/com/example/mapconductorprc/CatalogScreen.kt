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
import com.example.mapconductorprc.demos.BulkMarkersScreen
import com.example.mapconductorprc.demos.CameraEventsScreen
import com.example.mapconductorprc.demos.CustomIconsScreen
import com.example.mapconductorprc.demos.GeoJsonScreen
import com.example.mapconductorprc.demos.GroundRasterScreen
import com.example.mapconductorprc.demos.HeatmapScreen
import com.example.mapconductorprc.demos.PolygonHolesScreen
import com.example.mapconductorprc.demos.PolylineAdvancedScreen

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
