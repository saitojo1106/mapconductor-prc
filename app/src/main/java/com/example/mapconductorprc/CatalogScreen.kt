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
import com.example.mapconductorprc.demos.AccessibleMapScreen
import com.example.mapconductorprc.demos.AnimatedMarkerScreen
import com.example.mapconductorprc.demos.BulkMarkersScreen
import com.example.mapconductorprc.demos.CameraEventsScreen
import com.example.mapconductorprc.demos.CircleGeofenceScreen
import com.example.mapconductorprc.demos.CurrentLocationScreen
import com.example.mapconductorprc.demos.CustomIconsScreen
import com.example.mapconductorprc.demos.DisasterMapScreen
import com.example.mapconductorprc.demos.DragAndTrackScreen
import com.example.mapconductorprc.demos.EdgeCaseStressScreen
import com.example.mapconductorprc.demos.Esp32SensorHeatmapScreen
import com.example.mapconductorprc.demos.GeoJsonScreen
import com.example.mapconductorprc.demos.GroundRasterScreen
import com.example.mapconductorprc.demos.HeatmapScreen
import com.example.mapconductorprc.demos.InfoBubbleScreen
import com.example.mapconductorprc.demos.LoraMeshMapScreen
import com.example.mapconductorprc.demos.MapStyleDarkModeScreen
import com.example.mapconductorprc.demos.MarkerClusteringScreen
import com.example.mapconductorprc.demos.MeasureToolScreen
import com.example.mapconductorprc.demos.NmeaCycleComputerScreen
import com.example.mapconductorprc.demos.OfflineCacheScreen
import com.example.mapconductorprc.demos.OsrmRoutingScreen
import com.example.mapconductorprc.demos.PhotoMapScreen
import com.example.mapconductorprc.demos.PolygonHolesScreen
import com.example.mapconductorprc.demos.PolylineAdvancedScreen
import com.example.mapconductorprc.demos.PreviewSafeMapScreen
import com.example.mapconductorprc.demos.ProjectionOverlayScreen
import com.example.mapconductorprc.demos.ProviderComparisonScreen
import com.example.mapconductorprc.demos.RecompositionOptScreen
import com.example.mapconductorprc.demos.ResponsiveLayoutScreen
import com.example.mapconductorprc.demos.SpotSearchSheetScreen
import com.example.mapconductorprc.demos.StackChanNavScreen
import com.example.mapconductorprc.demos.StackChanWalkScreen
import com.example.mapconductorprc.demos.ThreeProvidersScreen
import com.example.mapconductorprc.demos.TiltCompassScreen
import com.example.mapconductorprc.demos.UdfArchitectureScreen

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
    DemoEntry(
        id = "offline-cache",
        title = "Offline Cache (タイルキャッシュ検証)",
        description = "接続OFFで既閲覧/未閲覧エリアの挙動を比較し、キャッシュ容量・ズーム別のヒットを確認",
        content = { OfflineCacheScreen(modifier = Modifier.fillMaxSize()) },
    ),
    DemoEntry(
        id = "tilt-compass",
        title = "Tilt & Compass (チルト・ベアリング)",
        description = "チルト0〜60°・ベアリング0〜360°の操作、連動コンパス、2D/3Dプリセット、SDK切替",
        content = { TiltCompassScreen(modifier = Modifier.fillMaxSize()) },
    ),
    DemoEntry(
        id = "measure-tool",
        title = "Measure Tool (距離・面積計測)",
        description = "タップで頂点を置いて距離・面積を計測、区間表示とUndo・クリア、SDK切替",
        content = { MeasureToolScreen(modifier = Modifier.fillMaxSize()) },
    ),
    DemoEntry(
        id = "disaster-map",
        title = "Disaster Map (防災マップ)",
        description = "避難所・AED等をカテゴリ絞り込みし、基準地点から最寄り避難先と誘導線を表示",
        content = { DisasterMapScreen(modifier = Modifier.fillMaxSize()) },
    ),
    DemoEntry(
        id = "photo-map",
        title = "Photo Map (Exifフォトマップ)",
        description = "Exif GPSを十進座標へ変換して写真を地図に配置、撮影タイムライン順に閲覧",
        content = { PhotoMapScreen(modifier = Modifier.fillMaxSize()) },
    ),
    DemoEntry(
        id = "provider-comparison",
        title = "Provider Comparison (AAR/.so実測比較)",
        description = "MapLibreとOMMのAAR・ネイティブ.soサイズ、Capability宣言、API挙動差を比較",
        content = { ProviderComparisonScreen(modifier = Modifier.fillMaxSize()) },
    ),
    DemoEntry(
        id = "recomposition-opt",
        title = "Recomposition Opt (再コンポーズ最適化)",
        description = "Bad/Goodのスコープ設計を切り替え、各スコープの再コンポーズ回数をリアルタイム表示",
        content = { RecompositionOptScreen(modifier = Modifier.fillMaxSize()) },
    ),
    DemoEntry(
        id = "udf-architecture",
        title = "UDF Architecture (ViewModel + StateFlow)",
        description = "ViewModel + StateFlow の UDF/MVI 構成でフィルタ・選択・カメラ要求を管理",
        content = { UdfArchitectureScreen(modifier = Modifier.fillMaxSize()) },
    ),
    DemoEntry(
        id = "edge-case-stress",
        title = "Edge Case Stress (エッジケース検証)",
        description = "連続SDK切替・大量オーバーレイ着脱・ヒープ表示・±180°/極付近ジャンプを一括検証",
        content = { EdgeCaseStressScreen(modifier = Modifier.fillMaxSize()) },
    ),
    DemoEntry(
        id = "three-providers",
        title = "Three Providers (3プロバイダ切替)",
        description = "MapLibre / OMM / Google Maps の切替とカメラ引き継ぎ、キー未設定時の安全フォールバック",
        content = { ThreeProvidersScreen(modifier = Modifier.fillMaxSize()) },
    ),
    DemoEntry(
        id = "responsive-layout",
        title = "Responsive Layout (600dp 2ペイン)",
        description = "画面幅600dpで1ペイン/2ペインを自動切替、大画面プレビュートグル付き",
        content = { ResponsiveLayoutScreen(modifier = Modifier.fillMaxSize()) },
    ),
    DemoEntry(
        id = "preview-safe-map",
        title = "Preview Safe Map (@Preview安全化)",
        description = "LocalInspectionMode時はネイティブMapViewを生成せずプレースホルダを表示",
        content = { PreviewSafeMapScreen(modifier = Modifier.fillMaxSize()) },
    ),
    DemoEntry(
        id = "accessible-map",
        title = "Accessible Map (アクセシビリティ)",
        description = "TalkBack向け代替リスト、高コントラスト配色、ボタンでのパン・ズーム操作、SDK切替",
        content = { AccessibleMapScreen(modifier = Modifier.fillMaxSize()) },
    ),
    DemoEntry(
        id = "stackchan-walk",
        title = "Stack-chan Walk (BLEテレメトリ歩行)",
        description = "Stack-chan から受信した歩行テレメトリを表情・姿勢・足跡として地図上に追従表示、SDK切替",
        content = { StackChanWalkScreen(modifier = Modifier.fillMaxSize()) },
    ),
    DemoEntry(
        id = "stackchan-nav",
        title = "Stack-chan Nav (誘導JSON送信)",
        description = "目的地への誘導JSONをStack-chanへ送信し、方位・距離・ACKの往復を確認、SDK切替",
        content = { StackChanNavScreen(modifier = Modifier.fillMaxSize()) },
    ),
    DemoEntry(
        id = "esp32-sensor-heatmap",
        title = "ESP32 Sensor Heatmap (BLEセンサーヒートマップ)",
        description = "ESP32のBLEセンサー値をバイナリ/JSONで受信し、温度・湿度等のリアルタイムヒートマップを表示、SDK切替",
        content = { Esp32SensorHeatmapScreen(modifier = Modifier.fillMaxSize()) },
    ),
    DemoEntry(
        id = "nmea-cycle-computer",
        title = "NMEA Cycle Computer (GNSSサイクルコンピュータ)",
        description = "NMEA(RMC/GGA)を周期受信して速度・距離・方位を算出し、走行軌跡と計器表示を更新、SDK切替",
        content = { NmeaCycleComputerScreen(modifier = Modifier.fillMaxSize()) },
    ),
    DemoEntry(
        id = "lora-mesh-map",
        title = "LoRa Mesh Map (Meshtasticメッシュ地図)",
        description = "LoRa/Meshtasticの受信パケットからノード状態とメッシュリンクを地図上に表示、SDK切替",
        content = { LoraMeshMapScreen(modifier = Modifier.fillMaxSize()) },
    ),
    // 例: DemoEntry("foo", "Foo デモ", "説明", { FooScreen() }),
)

/** 登録済みデモの ID 一覧。ディープリンク検証や自動化ツールから参照する。 */
fun demoIds(): List<String> = demos.map { it.id }

/**
 * Intent の demo extra を初期表示するデモ ID に解決する。
 * 未知の ID や未指定の場合は null（カタログ一覧を表示）。
 */
fun resolveInitialDemoId(initialDemoId: String?): String? =
    demos.firstOrNull { it.id == initialDemoId }?.id

@Composable
fun CatalogScreen(
    modifier: Modifier = Modifier,
    initialDemoId: String? = null,
) {
    var selectedId by remember(initialDemoId) { mutableStateOf(resolveInitialDemoId(initialDemoId)) }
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
