<!--
タイトル: 【Flutter】MapConductor（Android）を PlatformView + MethodChannel で Flutter から使う ― ComposeView 埋め込みと SurfaceView のハマりどころ
タグ: Flutter, Android, Kotlin, PlatformView, MethodChannel, JetpackCompose, MapConductor
-->

# はじめに

Flutter アプリから Android ネイティブの地図を使いたい場面は珍しくありません。既存の Android 画面資産（このリポジトリでは Jetpack Compose 製の MapConductor デモ群）を捨てずに、Flutter 画面の中に地図だけを差し込みたい、という要件です。

選択肢は大きく3つあります。

1. `google_maps_flutter` のような Flutter プラグインをそのまま使う（手軽だが MapLibre / Open Mobile Maps のプロバイダ切替や MapConductor の描画部品は使えない）
2. 地図 SDK を Dart から直接叩くラッパーを書く（実質プラットフォームビューと同じ作業量で、保守も重い）
3. **Android 側の既存画面を `PlatformView`（`ComposeView` ラッパー）として埋め込み、`MethodChannel` で操作する**（本記事の方式）

この記事では、3 の方式を実践可能な形にしたブリッジ設計を紹介します。核は3点です。

- **プロトコルと状態遷移は Flutter エンジンに依存しない純粋 Kotlin として切り出す**（`FlutterMapBridge.kt`）。単体テストが JVM 上で完結します
- **地図そのものは `ComposeView` の中で今までの Compose 画面のまま描く**。プロバイダ切替時のカメラ引き継ぎなどの既存パターンをそのまま流用できます
- **ハイブリッドコンポジション（Hybrid Composition）とテクスチャ方式（Texture Layer）の選択がこの方式の成否を握ります**。MapConductor の中身は `SurfaceView` / `GLSurfaceView` ベースなので、ここを読み違えると真っ黒な地図で詰みます

完成コード:

- 純粋ブリッジ（本リポジトリでビルド・テスト済み）: `app/src/main/java/com/example/mapconductorprc/bridge/FlutterMapBridge.kt`
- ユニットテスト（本リポジトリでビルド・テスト済み）: `app/src/test/java/com/example/mapconductorprc/bridge/FlutterMapBridgeTest.kt`
- Flutter アプリ側のグルーコード（Kotlin / Dart）: 本記事に全文を掲載。実 Flutter アプリの `android/` と Dart 側に貼る想定です

<!-- スクリーンショット未撮影。Flutter アプリ側のグルーコードは本リポジトリに含まれないため、実アプリでの撮影は未取得。 -->
> 📷 未撮影（実機撮影待ち）: Flutter 画面に埋め込んだ MapConductor の地図とマーカー （予定ファイル: `screenshots/issue-33-flutter-map.png`）

> 📷 未撮影（実機撮影待ち）: MapLibre から Open Mobile Maps へ切り替えた状態 （予定ファイル: `screenshots/issue-33-flutter-provider.png`）

:::note info
このドラフトの時点で、`ANDROID_HOME=... ./gradlew :app:testDebugUnitTest :app:assembleDebug` は成功しています（新規22ケースを含む全テスト通過）。このサンプルアプリ自体は純粋な Android アプリで Flutter エンジンを持たないため、記事後半の Kotlin グルーと Dart コードは**このリポジトリには含まれていません**。コンパイルとテストが済んでいるのはプロトコルと状態ブリッジ（`FlutterMapBridge.kt`）までで、グルーは実 Flutter アプリ側で動かすレファレンス実装です。スクリーンショットもプレースホルダで、実機撮影は未取得です。
:::

# 先に結論

- **ブリッジは「プロトコル＋状態」だけを純粋 Kotlin に分離する。** `io.flutter.*` への依存をグルーに閉じ込めれば、Dart と Android のメッセージ往復を JVM ユニットテストで検証できます
- **MethodChannel の引数は JSON 文字列ではなく `Map` です。** Dart の `int` は Java の `Integer` / `Long` として届くので、数値は `Number` として読むのが必須です（文字列の数字は拒否する）
- **プロバイダ切替でカメラとマーカーを保持するのはブリッジの状態、マップへの反映は Compose 側グルーの仕事**です。既存画面の「`LaunchedEffect` でカメラを引き継ぐ」パターンがそのまま効きます
- **方式は Hybrid Composition から始めるのが安全です。** Flutter 公式ドキュメントによれば Hybrid Composition は「正確なアクセシビリティと SurfaceView サポート」を提供する一方、テクスチャ方式は変換・クリッピングが効く代わりに SurfaceView の扱いが弱くなります。MapLibre（`GLSurfaceView`）と Open Mobile Maps（`SurfaceView` 系レンダリング）のどちらも Surface 系なので、 fidelity 優先で HC を選び、FPS が問題になったらテクスチャ方式や HCPP（後述）を検討する順番がおすすめです
- **HC にはスレッドマージのコストがあります。** Flutter のラスタスレッドがプラットフォームスレッド（メインスレッド）と合流するため、地図上の複雑な Flutter オーバーレイは FPS を落とします

# アーキテクチャ図

```mermaid
flowchart LR
    subgraph Dart["Dart (Flutter)"]
        W["MapConductorView<br/>AndroidView / PlatformViewLink"]
        C["MapConductorController<br/>MethodChannel ラッパー"]
    end
    subgraph Glue["Android グルー (Flutter アプリの android/)"]
        F["MapConductorPlatformViewFactory"]
        V["MapConductorPlatformView<br/>ComposeView + MethodChannel"]
        H["MapConductorFlutterHost (Composable)<br/>MapLibreMapView / OpenMobileMapsMapView"]
    end
    subgraph Bridge["純粋ブリッジ (本リポジトリ)"]
        B["FlutterMapBridge<br/>状態 + イベントキュー"]
        P["FlutterMapBridgeProtocol<br/>Map / JSON 変換 + バリデーション"]
    end
    W --> C
    C -->|"moveCamera / setMarkers / switchProvider"| V
    V -->|"handleCommand"| B
    B -->|"snapshot / pendingMove"| H
    H -->|"onMarkerClick / onCameraIdle 相当の通知"| B
    B -->|"drainEvents"| V
    V -->|"onMarkerClick / onCameraIdle"| C
    F --> V
    P -.->|"Map / JSON 往復変換"| B
```

流れを言葉で書くと次のとおりです。

1. Dart は `MapConductorController.moveCamera()` などのメソッドを呼びます（`MethodChannel` 経由）
2. Android グルーは引数を純粋ブリッジへ渡し、状態（カメラ・マーカー・プロバイダ）を更新して結果マップを返します
3. Compose 側のホストはブリッジのスナップショットを購読し、`MapViewState.moveCameraTo()` などの実操作に翻訳します
4. マーカータップやカメラ停止は Compose 側からブリッジへ通知され、イベントとしてキューに積まれます
5. グルーはキューを排出して Dart へ `onMarkerClick` / `onCameraIdle` を送ります

:::note warn
ステップ3と4の「翻訳者」がこの設計の肝です。ブリッジは `MapViewState` を直接触らず、「いまの状態」と「起きた出来事」だけを持ちます。実物の `MapViewState` は Compose のコンポジションと `AndroidView` に密結合なので、ブリッジ（＝プロトコルのテスト対象）から切り離すことで、テストもグルーの差し替えも楽になります。これは ViewModel + UDF のデモ（Issue #27）で「`MapViewState` を ViewModel に入れない」とした判断と同型です。
:::

# プロトコル設計

MethodChannel のメソッド名と引数は次の5つだけに絞ります。コマンド3つ（Dart → Android）とイベント2つ（Android → Dart）です。

| 方向 | メソッド | 引数 | 意味 |
|---|---|---|---|
| Dart → Android | `moveCamera` | `latitude: double`, `longitude: double`, `zoom?: double`, `bearing?: double`, `tilt?: double`, `durationMillis?: int` | カメラ移動。省略した `zoom` / `bearing` / `tilt` は現在の値を保持 |
| Dart → Android | `setMarkers` | `markers: [{id, latitude, longitude, title?}]` | マーカー全置き換え（空配列で全消去） |
| Dart → Android | `switchProvider` | `provider: "maplibre" \| "openMobileMaps"` | プロバイダ切替。カメラとマーカーは保持 |
| Android → Dart | `onMarkerClick` | `markerId, latitude, longitude` | マーカータップ |
| Android → Dart | `onCameraIdle` | `latitude, longitude, zoom, bearing, tilt` | カメラ停止（`onCameraMoveEnd` 相当） |

JSON 表現にすると次の形です（MethodChannel の実体は Map ですが、同じ構造をそのまま JSON 化できるようにしてあります）。

```json
{"method":"moveCamera","args":{"latitude":35.6918,"longitude":139.7709,"zoom":15.5,"durationMillis":800}}
{"method":"setMarkers","args":{"markers":[{"id":"tokyo-station","latitude":35.6812,"longitude":139.7671,"title":"東京駅"}]}}
{"method":"switchProvider","args":{"provider":"openMobileMaps"}}
{"method":"onMarkerClick","args":{"markerId":"tokyo-station","latitude":35.6812,"longitude":139.7671}}
{"method":"onCameraIdle","args":{"latitude":35.6812,"longitude":139.7671,"zoom":13.5,"bearing":0.0,"tilt":0.0}}
```

設計上の約束事は次のとおりです。

- **数値は `Number` として読む。** Dart の `int`（例: `zoom: 14`）は `StandardMessageCodec` を経て Java の `Integer` / `Long` として届きます。一方で文字列の数字（`"35.0"`）はコーデック経由では発生しないため、受け取ったらエラーにします
- **バリデーションはブリッジ側で完結させる。** 緯度 `[-90, 90]`、経度 `[-180, 180]`、ズーム `[0, 22]`、`durationMillis >= 0`、マーカー ID の空白禁止などを満たさなければ `BridgeProtocolException` を投げ、グルーは `Result.error("BAD_ARGUMENT", ...)` に変換します
- **`setMarkers` は全置き換えです。** 追加・削除を Dart 側で差分計算させません。重複 ID が来たら最後のものを採用し、消えたマーカーが選択中だった場合は選択を解除します
- **`onCameraIdle` は「最後に確認できたカメラ」として扱う。** プロバイダによってはプログラム移動の直後に `onCameraMoveEnd` が発火したり、逆に来なかったりします（Issue #7 参照）。回数を前提にするのではなく、来た値を冪等に上書きする設計にします
- **チャンネル名はビューごとに分ける。** 同じ画面に地図を2枚置くケースに備え、チャンネル名は `map_conductor/<viewId>` とします。Dart 側の `onPlatformViewCreated` で受け取った ID をコントローラに渡す形です

コマンドへの応答は、適用後のスナップショットを Map で返します。

```kotlin
mapOf(
    "provider" to "maplibre",
    "latitude" to 35.6812,
    "longitude" to 139.7671,
    "zoom" to 13.5,
    "bearing" to 0.0,
    "tilt" to 0.0,
    "markerCount" to 2,
    "selectedMarkerId" to null,
)
```

# 純粋ブリッジの実装（本リポジトリ）

`app/src/main/java/com/example/mapconductorprc/bridge/FlutterMapBridge.kt` の要点だけ抜粋します。特徴は3つです。

1. Flutter エンジンに一切依存しない（`org.json` も使わない。JVM ユニットテストでは Android のスタブが例外を投げるため、必要な範囲の JSON 読み書きを標準ライブラリだけで実装しています）
2. コーデック Map と JSON 文字列の変換を1か所に集約している（`FlutterMapBridgeProtocol`）
3. 状態（`FlutterMapBridge`）とイベントキューを分離している。イベントは `drainEvents()` で排出するまで残ります

```kotlin
internal enum class BridgeProvider(val wireName: String) {
    MAPLIBRE("maplibre"),
    OPEN_MOBILE_MAPS("openMobileMaps"),
    ;

    companion object {
        fun fromWireName(wireName: String): BridgeProvider =
            entries.firstOrNull { it.wireName == wireName }
                ?: throw BridgeProtocolException("Unknown provider: $wireName")
    }
}
```

```kotlin
// Dart の int はコーデックで Integer / Long になり、double は Double になる。
// どちらでも受けられるよう Number として読み、文字列などは拒否する。
private fun parseFiniteDouble(value: Any?, field: String): Double? {
    if (value == null) return null
    val number = value as? Number
        ?: throw BridgeProtocolException("$field must be a number")
    val double = number.toDouble()
    if (!double.isFinite()) {
        throw BridgeProtocolException("$field must be finite")
    }
    return double
}
```

```kotlin
internal class FlutterMapBridge(
    initialCamera: BridgeCameraPosition = DEFAULT_CAMERA,
    initialProvider: BridgeProvider = BridgeProvider.MAPLIBRE,
) {
    var provider: BridgeProvider = initialProvider
        private set

    var camera: BridgeCameraPosition = initialCamera.also {
        FlutterMapBridgeProtocol.requireValidCamera(it)
    }
        private set

    var markers: List<BridgeMarker> = emptyList()
        private set

    var selectedMarkerId: String? = null
        private set

    private val pendingEvents = ArrayDeque<BridgeEvent>()

    fun handleCommand(command: BridgeCommand): BridgeSnapshot {
        when (command) {
            is BridgeCommand.MoveCamera -> applyMoveCamera(command.move)
            is BridgeCommand.SetMarkers -> applySetMarkers(command.markers)
            is BridgeCommand.SwitchProvider -> applySwitchProvider(command.provider)
        }
        return snapshot()
    }

    // setMarkers は全置き換え。重複 ID は最後のものを採用し、消えた選択は解除する。
    fun applySetMarkers(newMarkers: List<BridgeMarker>) {
        newMarkers.forEach { FlutterMapBridgeProtocol.requireValidMarker(it) }
        val byId = LinkedHashMap<String, BridgeMarker>()
        newMarkers.forEach { byId[it.id] = it }
        markers = byId.values.toList()
        if (selectedMarkerId != null && markers.none { it.id == selectedMarkerId }) {
            selectedMarkerId = null
        }
    }

    fun notifyMarkerClicked(markerId: String): Boolean {
        val marker = markers.firstOrNull { it.id == markerId } ?: return false
        selectedMarkerId = marker.id
        pendingEvents.addLast(
            BridgeEvent.MarkerClick(
                markerId = marker.id,
                latitude = marker.latitude,
                longitude = marker.longitude,
            ),
        )
        return true
    }

    fun notifyCameraIdle(newCamera: BridgeCameraPosition) {
        FlutterMapBridgeProtocol.requireValidCamera(newCamera)
        camera = newCamera
        pendingEvents.addLast(BridgeEvent.CameraIdle(newCamera))
    }

    fun drainEvents(): List<BridgeEvent> {
        val drained = pendingEvents.toList()
        pendingEvents.clear()
        return drained
    }
}
```

ブリッジはプラットフォームスレッド（メインスレッド）からのみ触る前提です。MethodChannel のハンドラも Compose のコールバックもメインスレッドで発火するため、ロックは不要です。

# Android 側グルー全文（Flutter アプリの `android/`）

ここからは実 Flutter アプリに置くコードです。このサンプルリポジトリには Flutter エンジン依存が無いため、**コンパイル確認はできていません**。Flutter のバージョンによっては登録 API の名前が少し変わるので、公式ドキュメント（本記事執筆時点では Flutter 3.50 系の Platform Views ページ）と差分がないかだけ確認してください。

## MainActivity への登録

```kotlin
package com.example.fluttermapdemo

import io.flutter.embedding.android.FlutterActivity
import io.flutter.embedding.engine.FlutterEngine

class MainActivity : FlutterActivity() {
    override fun configureFlutterEngine(flutterEngine: FlutterEngine) {
        super.configureFlutterEngine(flutterEngine)
        flutterEngine.platformViewsController.registry.registerViewFactory(
            "map-conductor-view",
            MapConductorPlatformViewFactory(
                flutterEngine.dartExecutor.binaryMessenger,
            ),
        )
    }
}
```

## PlatformViewFactory と PlatformView（`ComposeView` ラッパー）

```kotlin
package com.example.fluttermapdemo

import android.content.Context
import android.view.View
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import com.example.mapconductorprc.bridge.BridgeCommand
import com.example.mapconductorprc.bridge.BridgeEvent
import com.example.mapconductorprc.bridge.BridgeMoveCamera
import com.example.mapconductorprc.bridge.BridgeProtocolException
import com.example.mapconductorprc.bridge.BridgeProvider
import com.example.mapconductorprc.bridge.FlutterMapBridge
import com.example.mapconductorprc.bridge.FlutterMapBridgeProtocol
import io.flutter.plugin.common.BinaryMessenger
import io.flutter.plugin.common.MethodChannel
import io.flutter.plugin.common.StandardMessageCodec
import io.flutter.plugin.platform.PlatformView
import io.flutter.plugin.platform.PlatformViewFactory

class MapConductorPlatformViewFactory(
    private val messenger: BinaryMessenger,
) : PlatformViewFactory(StandardMessageCodec.INSTANCE) {

    override fun create(context: Context, viewId: Int, args: Any?): PlatformView {
        val params = args as? Map<*, *>
        val providerName = params?.get("provider") as? String
        val initialProvider = providerName
            ?.let { runCatching { BridgeProvider.fromWireName(it) }.getOrNull() }
            ?: BridgeProvider.MAPLIBRE
        return MapConductorPlatformView(context, viewId, messenger, initialProvider)
    }
}

class MapConductorPlatformView(
    context: Context,
    viewId: Int,
    messenger: BinaryMessenger,
    initialProvider: BridgeProvider,
) : PlatformView {

    private val bridge = FlutterMapBridge(initialProvider = initialProvider)
    private val uiState = MapConductorUiState(bridge)

    // ビューごとにチャンネルを分ける。同じ画面に地図が複数枚あっても衝突しない。
    private val channel = MethodChannel(messenger, "map_conductor/$viewId")

    private val composeView = ComposeView(context).apply {
        // プラットフォームビューは detach / reattach されうるため、
        // Activity のライフサイクルに紐づく既定戦略ではなく detach で破棄する。
        setViewCompositionStrategy(
            ViewCompositionStrategy.DisposeOnDetachedFromWindow,
        )
        setContent {
            MapConductorFlutterHost(
                bridge = bridge,
                uiState = uiState,
                emitPendingEvents = { emitPendingEvents() },
            )
        }
    }

    init {
        channel.setMethodCallHandler { call, result ->
            try {
                val arguments = call.arguments as? Map<*, *>
                val command = FlutterMapBridgeProtocol.commandFromMethodChannel(
                    call.method,
                    arguments,
                )
                val snapshot = bridge.handleCommand(command)
                uiState.snapshot = snapshot
                if (command is BridgeCommand.MoveCamera) {
                    uiState.pendingMove = command.move
                }
                result.success(
                    FlutterMapBridgeProtocol.snapshotToMethodChannelMap(snapshot),
                )
            } catch (error: BridgeProtocolException) {
                result.error("BAD_ARGUMENT", error.message, null)
            } catch (error: ClassCastException) {
                result.error("BAD_ARGUMENT", "arguments must be a map", null)
            }
        }
    }

    override fun getView(): View = composeView

    override fun dispose() {
        channel.setMethodCallHandler(null)
        composeView.disposeComposition()
    }

    private fun emitPendingEvents() {
        bridge.drainEvents().forEach { event ->
            val (method, args) = FlutterMapBridgeProtocol.eventToMethodChannel(event)
            channel.invokeMethod(method, args)
        }
    }
}
```

## Compose 側ホスト

既存デモ画面（`HelloMapScreen` / `UdfArchitectureScreen`）と同じ部品の並べ方です。ブリッジのスナップショットを購読し、実操作へ翻訳します。

```kotlin
package com.example.fluttermapdemo

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.example.mapconductorprc.bridge.BridgeCameraPosition
import com.example.mapconductorprc.bridge.BridgeMarker
import com.example.mapconductorprc.bridge.BridgeMoveCamera
import com.example.mapconductorprc.bridge.BridgeProvider
import com.example.mapconductorprc.bridge.BridgeSnapshot
import com.example.mapconductorprc.bridge.FlutterMapBridge
import com.mapconductor.compose.MapViewScope
import com.mapconductor.compose.info.InfoBubble
import com.mapconductor.compose.marker.Marker
import com.mapconductor.core.features.GeoPoint
import com.mapconductor.core.map.MapCameraPosition
import com.mapconductor.core.map.MapViewStateInterface
import com.mapconductor.core.marker.MarkerState
import com.mapconductor.maplibre.MapLibreDesign
import com.mapconductor.maplibre.MapLibreMapView
import com.mapconductor.maplibre.rememberMapLibreMapViewState
import com.mapconductor.openmobilemaps.OpenMobileMapsDesign
import com.mapconductor.openmobilemaps.OpenMobileMapsMapView
import com.mapconductor.openmobilemaps.rememberOpenMobileMapsMapViewState

private class MapConductorUiState(bridge: FlutterMapBridge) {
    var snapshot by mutableStateOf(bridge.snapshot())
    var pendingMove by mutableStateOf<BridgeMoveCamera?>(null)
}

private fun BridgeCameraPosition.toMapCameraPosition(): MapCameraPosition =
    MapCameraPosition(
        position = GeoPoint(latitude, longitude),
        zoom = zoom,
        bearing = bearing,
        tilt = tilt,
    )

private fun BridgeMarker.toGeoPoint(): GeoPoint = GeoPoint(latitude, longitude)

private fun MapViewStateInterface<*>.toBridgeCamera(): BridgeCameraPosition =
    BridgeCameraPosition(
        latitude = cameraPosition.position.latitude,
        longitude = cameraPosition.position.longitude,
        zoom = cameraPosition.zoom,
        bearing = cameraPosition.bearing,
        tilt = cameraPosition.tilt,
    )

@Composable
private fun MapConductorFlutterHost(
    bridge: FlutterMapBridge,
    uiState: MapConductorUiState,
    emitPendingEvents: () -> Unit,
) {
    val snapshot = uiState.snapshot
    val initialCamera = remember { bridge.camera.toMapCameraPosition() }

    val mapLibreState = rememberMapLibreMapViewState(
        cameraPosition = initialCamera,
        mapDesign = MapLibreDesign.OsmBrightJa,
    )
    val openMobileMapsState = rememberOpenMobileMapsMapViewState(
        cameraPosition = initialCamera,
        mapDesign = OpenMobileMapsDesign.OpenStreetMapJapan,
    )

    val activeState: MapViewStateInterface<*> =
        if (snapshot.provider == BridgeProvider.OPEN_MOBILE_MAPS) {
            openMobileMapsState
        } else {
            mapLibreState
        }
    val activeStateRef by rememberUpdatedState(activeState)

    // Dart からの moveCamera を実カメラ操作へ翻訳する。
    LaunchedEffect(uiState.pendingMove) {
        val move = uiState.pendingMove ?: return@LaunchedEffect
        val target = activeStateRef
        val current = target.cameraPosition
        target.moveCameraTo(
            MapCameraPosition(
                position = GeoPoint(move.latitude, move.longitude),
                zoom = move.zoom ?: current.zoom,
                bearing = move.bearing ?: current.bearing,
                tilt = move.tilt ?: current.tilt,
            ),
            durationMillis = move.durationMillis ?: 0L,
        )
        uiState.pendingMove = null
    }

    // プロバイダ切替時、いま見ていたカメラ位置を引き継ぐ（既存デモと同じ形）。
    LaunchedEffect(snapshot.provider) {
        if (snapshot.provider == BridgeProvider.OPEN_MOBILE_MAPS) {
            openMobileMapsState.moveCameraTo(mapLibreState.cameraPosition)
        } else {
            mapLibreState.moveCameraTo(openMobileMapsState.cameraPosition)
        }
    }

    val markerStates: Map<String, MarkerState> = remember(snapshot.markers) {
        snapshot.markers.associate { marker ->
            marker.id to MarkerState(
                position = marker.toGeoPoint(),
                id = marker.id,
                onClick = { clicked ->
                    if (bridge.notifyMarkerClicked(clicked.id)) {
                        emitPendingEvents()
                    }
                },
            )
        }
    }

    val mapContent: @Composable MapViewScope.() -> Unit = {
        snapshot.markers.forEach { marker ->
            markerStates[marker.id]?.let { Marker(it) }
        }

        val selected = snapshot.markers
            .firstOrNull { it.id == snapshot.selectedMarkerId }
        val selectedState = selected?.let { markerStates[it.id] }
        if (selected != null && selectedState != null) {
            InfoBubble(marker = selectedState) {
                Text(selected.title ?: selected.id)
            }
        }
    }

    fun onCameraIdle(state: MapViewStateInterface<*>) {
        bridge.notifyCameraIdle(state.toBridgeCamera())
        emitPendingEvents()
    }

    Box(modifier = Modifier.fillMaxSize()) {
        if (snapshot.provider == BridgeProvider.OPEN_MOBILE_MAPS) {
            OpenMobileMapsMapView(
                modifier = Modifier.fillMaxSize(),
                state = openMobileMapsState,
                onCameraMoveEnd = { onCameraIdle(openMobileMapsState) },
                content = mapContent,
            )
        } else {
            MapLibreMapView(
                modifier = Modifier.fillMaxSize(),
                state = mapLibreState,
                onCameraMoveEnd = { onCameraIdle(mapLibreState) },
                content = mapContent,
            )
        }
    }
}
```

グルーの注意点は次のとおりです。

- `ComposeView` の `context` は `FlutterActivity` の文脈で渡されます。`applicationContext` を渡すと `ComponentActivity` 前提の Compose が壊れるので、`PlatformViewFactory.create()` の引数をそのまま使ってください
- `ViewCompositionStrategy` は既定の `DisposeOnViewTreeLifecycleDestroyed` ではなく `DisposeOnDetachedFromWindow` を明示しています。プラットフォームビューはナビゲーションで detach / reattach されうるためです。`dispose()` でも `disposeComposition()` を呼び、リークを防ぎます
- `moveCamera` のアニメーションは Dart 側の `durationMillis` をそのまま `moveCameraTo` へ渡します（省略時は `0` = 即時移動）。プログラム移動でもプロバイダによっては `onCameraMoveEnd` が発火し、それが Dart への `onCameraIdle` として戻ります。これは仕様として受け入れてください

# Dart 側実装全文

`MapConductorController` が MethodChannel のラッパー、`MapConductorView` が埋め込みウィジェットです。方式（Hybrid Composition / テクスチャ方式）はコンストラクタ引数で切り替えられます（理由は次節）。

```dart
import 'package:flutter/foundation.dart';
import 'package:flutter/gestures.dart';
import 'package:flutter/material.dart';
import 'package:flutter/rendering.dart';
import 'package:flutter/services.dart';

enum MapConductorProvider {
  maplibre('maplibre'),
  openMobileMaps('openMobileMaps');

  const MapConductorProvider(this.wireName);

  final String wireName;
}

class BridgeMarker {
  const BridgeMarker({
    required this.id,
    required this.latitude,
    required this.longitude,
    this.title,
  });

  final String id;
  final double latitude;
  final double longitude;
  final String? title;

  Map<String, Object?> toJson() => <String, Object?>{
        'id': id,
        'latitude': latitude,
        'longitude': longitude,
        if (title != null) 'title': title,
      };

  @override
  bool operator ==(Object other) =>
      other is BridgeMarker &&
      other.id == id &&
      other.latitude == latitude &&
      other.longitude == longitude &&
      other.title == title;

  @override
  int get hashCode => Object.hash(id, latitude, longitude, title);

  @override
  String toString() => 'BridgeMarker($id, $latitude, $longitude, $title)';
}

class MarkerClickEvent {
  const MarkerClickEvent({
    required this.markerId,
    required this.latitude,
    required this.longitude,
  });

  factory MarkerClickEvent.fromMap(Map<dynamic, dynamic> map) {
    return MarkerClickEvent(
      markerId: map['markerId'] as String,
      latitude: (map['latitude'] as num).toDouble(),
      longitude: (map['longitude'] as num).toDouble(),
    );
  }

  final String markerId;
  final double latitude;
  final double longitude;
}

class CameraIdleEvent {
  const CameraIdleEvent({
    required this.latitude,
    required this.longitude,
    required this.zoom,
    required this.bearing,
    required this.tilt,
  });

  factory CameraIdleEvent.fromMap(Map<dynamic, dynamic> map) {
    return CameraIdleEvent(
      latitude: (map['latitude'] as num).toDouble(),
      longitude: (map['longitude'] as num).toDouble(),
      zoom: (map['zoom'] as num).toDouble(),
      bearing: (map['bearing'] as num).toDouble(),
      tilt: (map['tilt'] as num).toDouble(),
    );
  }

  final double latitude;
  final double longitude;
  final double zoom;
  final double bearing;
  final double tilt;
}

typedef MarkerClickCallback = void Function(MarkerClickEvent event);
typedef CameraIdleCallback = void Function(CameraIdleEvent event);

class MapConductorController {
  MapConductorController({
    this.onMarkerClick,
    this.onCameraIdle,
  });

  final MarkerClickCallback? onMarkerClick;
  final CameraIdleCallback? onCameraIdle;

  MethodChannel? _channel;

  bool get isAttached => _channel != null;

  void attach(int viewId) {
    _channel?.setMethodCallHandler(null);
    _channel = MethodChannel('map_conductor/$viewId')
      ..setMethodCallHandler(_handleNativeCall);
  }

  Future<void> detach() async {
    await _channel?.setMethodCallHandler(null);
    _channel = null;
  }

  MethodChannel get _requireChannel {
    final channel = _channel;
    if (channel == null) {
      throw StateError('MapConductorController is not attached to a view');
    }
    return channel;
  }

  Future<Map<String, dynamic>?> moveCamera({
    required double latitude,
    required double longitude,
    double? zoom,
    double? bearing,
    double? tilt,
    int? durationMillis,
  }) {
    return _requireChannel.invokeMapMethod<String, dynamic>(
      'moveCamera',
      <String, Object?>{
        'latitude': latitude,
        'longitude': longitude,
        if (zoom != null) 'zoom': zoom,
        if (bearing != null) 'bearing': bearing,
        if (tilt != null) 'tilt': tilt,
        if (durationMillis != null) 'durationMillis': durationMillis,
      },
    );
  }

  Future<Map<String, dynamic>?> setMarkers(List<BridgeMarker> markers) {
    return _requireChannel.invokeMapMethod<String, dynamic>(
      'setMarkers',
      <String, Object?>{
        'markers': markers.map((marker) => marker.toJson()).toList(),
      },
    );
  }

  Future<Map<String, dynamic>?> switchProvider(
    MapConductorProvider provider,
  ) {
    return _requireChannel.invokeMapMethod<String, dynamic>(
      'switchProvider',
      <String, Object?>{'provider': provider.wireName},
    );
  }

  Future<dynamic> _handleNativeCall(MethodCall call) async {
    final arguments = call.arguments as Map<dynamic, dynamic>;
    switch (call.method) {
      case 'onMarkerClick':
        onMarkerClick?.call(MarkerClickEvent.fromMap(arguments));
        return null;
      case 'onCameraIdle':
        onCameraIdle?.call(CameraIdleEvent.fromMap(arguments));
        return null;
      default:
        throw PlatformException(
          code: 'UNKNOWN_METHOD',
          message: 'Unknown native method: ${call.method}',
        );
    }
  }
}

class MapConductorView extends StatelessWidget {
  const MapConductorView({
    super.key,
    required this.controller,
    this.initialProvider = MapConductorProvider.maplibre,
    this.hybridComposition = true,
    this.onViewCreated,
  });

  final MapConductorController controller;
  final MapConductorProvider initialProvider;

  /// true: Hybrid Composition / false: テクスチャ方式 (AndroidView)
  final bool hybridComposition;
  final void Function(MapConductorController controller)? onViewCreated;

  static const String viewType = 'map-conductor-view';

  static const Set<Factory<OneSequenceGestureRecognizer>> _gestureRecognizers =
      <Factory<OneSequenceGestureRecognizer>>{
    Factory<OneSequenceGestureRecognizer>(PanGestureRecognizer.new),
    Factory<OneSequenceGestureRecognizer>(ScaleGestureRecognizer.new),
    Factory<OneSequenceGestureRecognizer>(TapGestureRecognizer.new),
  };

  void _attach(int viewId) {
    controller.attach(viewId);
    onViewCreated?.call(controller);
  }

  @override
  Widget build(BuildContext context) {
    final creationParams = <String, dynamic>{
      'provider': initialProvider.wireName,
    };

    if (hybridComposition) {
      return PlatformViewLink(
        viewType: viewType,
        surfaceFactory: (context, controller) {
          return AndroidViewSurface(
            controller: controller as AndroidViewController,
            gestureRecognizers: _gestureRecognizers,
            hitTestBehavior: PlatformViewHitTestBehavior.opaque,
          );
        },
        onCreatePlatformView: (params) {
          return PlatformViewsService.initSurfaceAndroidView(
            id: params.id,
            viewType: viewType,
            layoutDirection: TextDirection.ltr,
            creationParams: creationParams,
            creationParamsCodec: const StandardMessageCodec(),
            onFocus: () {
              params.onFocusChanged(true);
            },
          )
            ..addOnPlatformViewCreatedListener(_attach)
            ..create();
        },
      );
    }

    return AndroidView(
      viewType: viewType,
      layoutDirection: TextDirection.ltr,
      creationParams: creationParams,
      creationParamsCodec: const StandardMessageCodec(),
      onPlatformViewCreated: _attach,
      gestureRecognizers: _gestureRecognizers,
    );
  }
}
```

使い方の例です。

```dart
class MapSamplePage extends StatefulWidget {
  const MapSamplePage({super.key});

  @override
  State<MapSamplePage> createState() => _MapSamplePageState();
}

class _MapSamplePageState extends State<MapSamplePage> {
  final MapConductorController _controller = MapConductorController(
    onMarkerClick: (event) {
      // ネイティブ側のブリッジが選択状態も保持している。
    },
    onCameraIdle: (event) {
      // 表示中の中心座標を記録するなど。値は冪等に上書きしてよい。
    },
  );

  @override
  void dispose() {
    _controller.detach();
    super.dispose();
  }

  Future<void> _jumpToTokyoStation() async {
    await _controller.moveCamera(
      latitude: 35.6812,
      longitude: 139.7671,
      zoom: 15.5,
      durationMillis: 800,
    );
    await _controller.setMarkers(const <BridgeMarker>[
      BridgeMarker(
        id: 'tokyo-station',
        latitude: 35.6812,
        longitude: 139.7671,
        title: '東京駅',
      ),
    ]);
  }

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      body: Stack(
        children: <Widget>[
          MapConductorView(
            controller: _controller,
            onViewCreated: (_) => _jumpToTokyoStation(),
          ),
          // Flutter 側のカードなどのオーバーレイは上に重ねられる。
        ],
      ),
    );
  }
}
```

Dart 側の注意点です。

- コントローラは `onPlatformViewCreated` より前に使えません。初期化コマンドは `onViewCreated` コールバックの中で送ってください（未アタッチで呼ぶと `StateError` になります）
- `gestureRecognizers` を渡さないと、親のスクロール領域にタッチを奪われることがあります。ここではパン・スケール・タップを地図へ回しています。地図上で毎回ジェスチャを奪いたい場合は `EagerGestureRecognizer` も選択肢ですが、周囲の Flutter スクロールが効かなくなります
- 画面を離れるときは `controller.detach()` でハンドラを外してください。二重に `attach` されても古いチャンネルのハンドラは解除されるようになっています

# Hybrid Composition とテクスチャ方式のハマりどころ

Flutter のプラットフォームビューには複数の実装があり、公式ドキュメントが比較表を出しています。要点だけ拾います。

| 方式 | 強み | 弱み | 備考 |
|---|---|---|---|
| テクスチャ方式（Texture Layer、標準 `AndroidView`） | Flutter 性能が良い。変換・クリップ・不透明度などのウィジェット操作が効く | 高速スクロール時にジャンクが出やすい。`SurfaceView` のアクセシビリティが失われる | 既定の方式 |
| Hybrid Composition（`PlatformViewLink` + `AndroidViewSurface`） | ネイティブ再現度が高い。正確なアクセシビリティと `SurfaceView` サポート | ラスタスレッドとプラットフォームスレッドがマージされ、Flutter の FPS が落ちやすい | `SurfaceView` 系の地図ではこちらから始める |
| HCPP（実験的、Flutter 3.44〜） | 再現度と性能の両立を目指す | Android API 34+ と Vulkan + Impeller が必要。オプトイン設定が必要 | `AndroidManifest.xml` のメタデータで有効化。使えない端末では自動フォールバック |

MapConductor に当てはめると、次の順序で悩むことになります。

## 1. `SurfaceView` / `GLSurfaceView` との相性

MapLibre の `MapView` は内部に `GLSurfaceView`（`SurfaceView` 系）を持ち、Open Mobile Maps のレンダリングも `SurfaceView` 系です。公式ドキュメントによれば、Hybrid Composition は「correct accessibility and SurfaceView support」を提供します。逆にテクスチャ方式では `SurfaceView` のアクセシビリティが失われると明記されています。

実務上の症状としては「地図が真っ黒」「Flutter のカードが地図の上に重ねられない / 逆に地図がカードを覆う」「親を回転させると地図だけ追従しない」などが出ます。**最初に Hybrid Composition で動く状態を作り、変換・アニメーションが要る場所だけテクスチャ方式を試す**のが安全です。

## 2. 手動インベリデーション

公式ドキュメントには「`SurfaceView` や `SurfaceTexture` を含むプラットフォームビューは、描画後に自ら invalidate しないため、手動で `invalidate()` を呼ぶ必要がある場合がある」とあります。MapLibre / OMM は通常の Activity 階層では自律的に再描画しますが、プラットフォームビューのコンテナ越しに「カメラは動くのにタイルが止まる」「プロバイダ切替後に真っ白」といった症状が出たら、描画スレッドのライフサイクル（`onPause` / `onResume` の転送）と合わせて最初に疑ってください。

## 3. スレッドマージと FPS

Hybrid Composition では Flutter のラスタスレッドがプラットフォームスレッドに合流します。つまり地図の描画・ジェスチャ処理と、地図上の Flutter ウィジェットのラスタライズが同じスレッドで競合します。対処は次のとおりです（公式ドキュメントの Performance 節の助言を含む）。

- 地図上の Flutter オーバーレイは軽く保つ（巨大な `BackdropFilter` や毎フレーム再構築されるツリーは避ける）
- 地図自体を Dart 側で回転・拡大アニメーションさせたい場合は、スクリーンショットをテクスチャとして表示する「プレースホルダ方式」を検討する
- 対応端末が揃うなら HCPP の有効化を検討する（実験的機能なので、本番投入前に端末ごとに検証すること）

## 4. `ComposeView` 固有の注意

- **`dispose()` を必ず通す。** `disposeComposition()` を呼ばないとコンポジションが残り続け、地図のネイティブリソースが解放されません
- **戦略は `DisposeOnDetachedFromWindow`。** プラットフォームビューは親の再構成で detach / reattach されえます。既定戦略（`DisposeOnViewTreeLifecycleDestroyed`）は Activity のライフサイクルに紐づくため、Detach のたびにリーク／例外の原因になります
- **コンテキストは Activity のものを使う。** `applicationContext` で `ComposeView` を作ると `ComponentActivity` 前提が壊れます

## 5. カメライベントの回数はプロバイダ依存

Issue #7 で確認したとおり、`onCameraMoveEnd` の発火仕様はプロバイダで違います。プログラム移動で即発火する経路もあれば、ジェスチャ完了時にしか来ない経路もあります。Dart 側は `onCameraIdle` を「最後に確認できたカメラ位置」として冪等に保存し、発火回数に依存したロジック（「3回止まったら保存」など）を書かないでください。

# テスト

`FlutterMapBridgeTest` に22ケースを追加しました。グルー（Flutter エンジン依存部分）はテスト対象外で、プロトコルと状態遷移だけを JVM 上で検証します。

- MethodChannel Map 経由の往復: `moveCamera`（全フィールド）、`setMarkers`、プロバイダ2値、`onMarkerClick` / `onCameraIdle` イベント
- Dart の `int` が `Integer` / `Long` として届くケース（`zoom: 14`、`durationMillis: 800`）
- JSON エンベロープ経由の往復: コマンド3種、イベント、引用符・改行・日本語タイトルのエスケープ
- 拒否ケース: 不正な JSON、未知のメソッド／プロバイダ、必須フィールド欠落、範囲外の緯度・経度・ズーム、負の `durationMillis`、空白マーカー ID、文字列の数字
- 状態遷移: 初期スナップショット、ズーム省略時の保持、選択中マーカー消去時の解除、重複 ID の最後勝ち、プロバイダ切替時のカメラ・マーカー保持、未知マーカーのクリック無視、イベントキューが一度だけ排出されること
- 通しシナリオ: `setMarkers` → `moveCamera` → マーカークリック → カメラ停止 → プロバイダ切替 の順序と最終状態

```kotlin
@Test
fun moveCameraAcceptsDartIntValuesFromStandardMessageCodec() {
    // Dart の int はコーデックで Integer / Long になるため Number として読む。
    val parsed = FlutterMapBridgeProtocol.commandFromMethodChannel(
        "moveCamera",
        mapOf(
            "latitude" to 35.6918,
            "longitude" to 139,
            "zoom" to 14,
            "durationMillis" to 800,
        ),
    )

    assertEquals(
        BridgeCommand.MoveCamera(
            BridgeMoveCamera(
                latitude = 35.6918,
                longitude = 139.0,
                zoom = 14.0,
                durationMillis = 800L,
            ),
        ),
        parsed,
    )
}
```

```bash
ANDROID_HOME=/Users/saitoujou/Library/Android/sdk ./gradlew :app:testDebugUnitTest :app:assembleDebug
```

結果は `BUILD SUCCESSFUL`。新規22ケースを含む全テストが通過し、debug APK も生成できました。

# 既知の制限と次の一歩

- **グルーコードは未検証です。** 本リポジトリのサンプルアプリには Flutter エンジン依存が無いため、Kotlin グルーと Dart コードはコンパイル確認できていません。実 Flutter アプリへ移植する際は、登録 API（`platformViewsController.registry` など）の名前を手元の Flutter バージョンで確認してください
- **初期カメラ・マーカーを `creationParams` から渡すプロトコルはまだありません。** 現在のグルーは `provider` だけを受け取り、カメラはブリッジの既定値（東京駅）から始まります。初期表示をパラメータ化したい場合は、`creationParams` に `latitude` / `longitude` / `zoom` / `markers` を足し、ファクトリでブリッジ初期状態へ反映するのが自然です
- **カメラ移動中の連続通知はありません。** イベントは停止時のみ（`onCameraIdle`）に絞っています。ドラッグ中の座標追従が必要なら `EventChannel` でのストリーム化が次の手ですが、その場合は通知頻度とスレッドマージのコストを実機で測ってください
- **iOS 版は対象外です。** 本記事の地図画面は Android 固有（Compose + SurfaceView）です。iOS で同じ体験が要る場合は、別途 `UiKitView` 版の設計が必要になります

# まとめ

- **プロトコルと状態は純粋 Kotlin に分離し、Flutter 依存はグルーに閉じ込める。** これで Dart ↔ Android の往復を JVM テストで守れます
- **数値は `Number` で読み、範囲検証はブリッジ側で完結させる。** Dart の `int` / `double` の揺れと不正値を、境界で一度だけ受け止めます
- **地図は `ComposeView` の中で既存の Compose 画面のまま描く。** プロバイダ切替時のカメラ引き継ぎなどの既存パターンがそのまま再利用できます
- **方式は Hybrid Composition から。** `SurfaceView` / `GLSurfaceView` ベースの地図では再現度とサポートが優先です。スレッドマージのコストは、オーバーレイを軽く保つことと HCPP の検討で対処します

Flutter からネイティブ地図を呼ぶ作業は、「黄昏時の接続コード」ではなく「境界の設計」です。プロトコルを小さく固定し、状態の所有者を明確にすれば、Dart 側も Android 側も安心して差し替えられます。

# 参考

- リポジトリ: https://github.com/saitojo1106/mapconductor-prc
- 純粋ブリッジ: `app/src/main/java/com/example/mapconductorprc/bridge/FlutterMapBridge.kt`
- テスト: `app/src/test/java/com/example/mapconductorprc/bridge/FlutterMapBridgeTest.kt`
- Flutter 公式ドキュメント: Hosting native Android views in your Flutter app with Platform Views https://docs.flutter.dev/platform-integration/platform-views
- カメライベントのプロバイダ差異（Issue #7）: `article/issue-7-camera-events.md`
- ViewModel + UDF の境界設計（Issue #27）: `article/issue-27-viewmodel-udf.md`
