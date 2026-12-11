<!--
タイトル: 【Android】MapConductor の Circle でつくる動的ジオフェンス：半径スライダーと圏内外の色分け
タグ: Android, Kotlin, JetpackCompose, MapLibre, OpenMobileMaps, MapConductor
-->

# はじめに

MapConductor 1.3.1 の `Circle` / `CircleState` を使って、東京駅を中心にしたジオフェンスのデモ画面 `CircleGeofenceScreen.kt` を作りました。円の半径をスライダーで 200m〜2,000m の間で動かし、周辺 10 スポットが圏内か圏外かをハバーサイン距離で判定して、マーカーの色と件数表示をリアルタイムに切り替えます。

この記事では、実際に 1.3.1 のソース（AAR と GitHub のタグ）で確認した次の点をまとめます。

- `CircleState` / `Circle` の署名と既定値。とくに `geodesic` と `clickable` の意味
- スライダーで半径・不透明度を動かすとき、State を作り直さず **プロパティを書き換える** だけで再描画される仕組み
- 円の内側のタップを地図クリックへ通すために `clickable = false` が必要な理由
- MapLibre と Open Mobile Maps で円がどう描かれるか、どこが同じでどこが違うか
- 圏内外の色分けを `MarkerState.icon` の差し替えで行う方法

<!-- スクリーンショット: 代表カットは screenshots/demo-circle-geofence.png（ヘッドレスエミュレータ）。Open Mobile Maps と未撮影カットは実機撮影待ち。 -->
![ジオフェンス画面全体（MapLibre、半径1,000m・エミュレータ撮影）](screenshots/demo-circle-geofence.png)

> このスクリーンショットはヘッドレスエミュレータ（MapLibre）で撮影しました。Open Mobile Maps 版と未撮影カットは OpenGL ES 3.2 対応の実機で撮影してください。

完成コード: https://github.com/saitojo1106/mapconductor-prc
画面本体: `app/src/main/java/com/example/mapconductorprc/demos/CircleGeofenceScreen.kt`
判定ロジックのテスト: `app/src/test/java/com/example/mapconductorprc/demos/CircleGeofenceTest.kt`

:::note info
このドラフトの時点で、ビルドとユニットテスト（8件）は成功していますが、実機でのスクショとタップ配送の実測は未取得です。「1.3.1 のソースで確認できたこと」と「実機で確かめること」を分けて書いています。末尾の記録表を埋めてから結論を確定してください。
:::

# 画面の構成

- 東京駅を中心に `Circle` を描画。半径は 200〜2,000m を 100m 刻みで変更
- 塗りの不透明度を 5〜80% で変更（輪郭線は固定）
- 周辺 10 スポットに `Marker` を配置。圏内は緑、圏外はグレー
- 上部オーバーレイに「圏内 n 件 / 圏外 m 件」、中心座標、プロバイダ名を表示
- 地図タップで円の中心を移動
- マーカータップで `InfoBubble` に施設名・カテゴリ・中心からの距離・圏内外を表示
- MapLibre ↔ Open Mobile Maps の切り替え（カメラ位置引き継ぎ）

東京駅からの距離が 200m 前後から 3.7km まで散らばるようにスポットを置いたので、半径を動かすと圏内外が段階的に入れ替わります。

| 半径 | 圏内 | 圏外 |
|---|---|---|
| 200m | 1件（東京駅） | 9件 |
| 1,000m | 4件（東京駅・大手町・有楽町・日本橋） | 6件 |
| 2,000m | 9件 | 1件（上野のみ） |

# 使った API（1.3.1 で確認したもの）

## `CircleState` の署名と既定値

`com.mapconductor.core.circle.CircleState` は次のコンストラクタです（`core` の `Circle.kt`）。

```kotlin
class CircleState(
    center: GeoPointInterface,
    radiusMeters: Double,
    geodesic: Boolean = true,
    clickable: Boolean = true,
    strokeColor: Color = Color.Red,
    strokeWidth: Dp = 1.dp,
    fillColor: Color = Color(red = 255, green = 255, blue = 255, alpha = 127),
    id: String? = null,
    zIndex: Int? = null,
    extra: Serializable? = null,
    onClick: OnCircleEventHandler? = null,
) : ComponentState
```

`center`、`clickable`、`radiusMeters`、`geodesic`、`strokeColor`、`strokeWidth`、`fillColor`、`extra`、`zIndex`、`onClick` はすべて `mutableStateOf` 裏付けの `var` です。`id` だけは `val` で、生成時に決まります。

既定値で注意したいのは次の3つです。

- **`geodesic` の既定が `true`**。円は中心から大圏距離で等距離なリングとして描かれます
- **`fillColor` の既定が白の半透明**（alpha 127）。地図によってはかなり目立たないので、デモでは必ず指定しています
- **`strokeWidth` の既定が `1.dp`**。同じ `Circle` でもインライン版コンポーザブルは `2.dp` なので、State 版とで線の太さが変わります

本画面の円はこう組み立てています。

```kotlin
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
```

`id` を明示しているのは、生成時の値から自動採番される id に依存せず、更新・削除を安定させるためです。`copy()` は既定で元の `id` を引き継ぎます。

## `Circle` コンポーザブルは2オーバーロード

`com.mapconductor.compose.circle.CircleCompose.kt` には2つあります。

```kotlin
@Composable
fun MapViewScope.Circle(state: CircleState)

@Composable
fun MapViewScope.Circle(
    center: GeoPointInterface,
    radiusMeters: Double,
    id: String? = null,
    geodesic: Boolean = true,
    clickable: Boolean = true,
    strokeColor: Color = Color.Red,
    strokeWidth: Dp = 2.dp,
    fillColor: Color = Color.White.copy(alpha = 0.5f),
    zIndex: Int? = null,
    extra: Serializable? = null,
    onClick: OnCircleEventHandler? = null,
)
```

`Circle(state)` は `LaunchedEffect(state)` でコレクタへ登録し、`DisposableEffect(state.id)` で解除します。スライダーのたびに State を作り直すと、この登録処理も毎回走ります。今回のように連続的に値を変える用途では、**1つの State を作ってプロパティを書き換える**方が素直です（後述）。

## 円はコア共通の `circleToRing` で多角形に変換される

両プロバイダとも、円そのものを SDK のネイティブ円機能で描くのではなく、コアの `circleToRing` が生成した 128 分割のリングをポリゴンとして描きます。

```kotlin
fun circleToRing(
    center: GeoPointInterface,
    radiusMeters: Double,
    geodesic: Boolean,
    segments: Int = DEFAULT_CIRCLE_SEGMENTS, // 128
): List<GeoPointInterface>
```

- `geodesic = true`：`Spherical.computeOffset` で球面上の等距離リングを作る
- `geodesic = false`：中心緯度の局所平面（正距円筒）近似で等距離リングを作る
- 経度は中心経度まわりに連続化（unwrap）されるため、±180 を跨いでも1枚のポリゴンとして扱える

つまり **円の形はプロバイダ間で共通** です。2km 程度の半径・東京の緯度では、`geodesic` の ON/OFF による見た目の差はほとんど分かりません。差が出るのは高緯度や数百 km 規模の円です。

## タップ判定は「半径との単純比較」

`CircleManager.find(position)` は次の条件で円を探します。

```kotlin
val distance = Spherical.computeDistanceBetween(centerPos, position)
return@filter (distance <= entity.state.radiusMeters) && entity.state.clickable
```

`Spherical.computeDistanceBetween` はハバーサイン公式そのものです。候補が複数ある場合は `zIndex` が最大のものを返し、`zIndex` が `null` なら `calculateZIndex(center)` のフォールバックを使います。

ここで重要なのは、**描画の `geodesic` はタップ判定に影響しない** ことです。判定は常に大圏距離（ハバーサイン）で、`geodesic = false` のときの「見た目の円」と「タップ判定の円」が高緯度・大半径でわずかにずれ得ます。実用上は `geodesic = true` のままにしておくのが無難です。

タップが当たると `CircleEvent(state, clicked)` が `onClick` に渡ります。`clicked` は生成時に `wrap()` され、緯度経度が正規化されています。

# スライダーでリアルタイムに半径と不透明度を変える

## State を作り直さず、プロパティを書き換える

スライダーのコールバックはこう書けます。

```kotlin
Slider(
    value = radiusMeters,
    onValueChange = { value ->
        radiusMeters = value
        circleState.radiusMeters = value.toDouble()
    },
    valueRange = 200f..2000f,
    steps = 17, // 200, 300, ..., 2000 の100m刻み
)

Slider(
    value = fillOpacity,
    onValueChange = { value ->
        fillOpacity = value
        circleState.fillColor = INSIDE_COLOR.copy(alpha = value)
    },
    valueRange = 0.05f..0.80f,
)
```

`CircleState` のプロパティは Compose の snapshot state なので、書き換えると `fingerPrint()` が変わります。コレクタ側は1つの `snapshotFlow` で全 State の fingerprint を読み、差分だけを更新ハンドラへ流します。このとき **`debounce` ではなく `sample`** を使っているのがポイントで、ドラッグ中も 5ms ごとに最新値が届きます。debounce だと指を止めるまで何も届かず、スライダーが固まって見えます。

なお、`radiusMeters` を Compose の `mutableFloatStateOf` でも別に持っているのは、マーカーの圏内外判定と件数表示を UI 側で即座に再計算するためです。円の描画は `circleState` の mutation 経路、UI の派生値は通常の Compose state 経路、と役割を分けています。

## 円の内側のタップを地図クリックへ通す

`clickable` は地図上で円がタップを「消費するか」を決めます。既定は `true` です。

今回の画面は「地図のどこをタップしても中心を移動」したいので、円を `clickable = false` にしています。`true` のままだと、円の内側のタップは `CircleManager.find` に拾われて `CircleEvent` として配送され、`onMapClick` には届きません。タップ配送は「マーカー → 円 → ポリゴン → … → 地図クリック」のカスケードで、**最初に当たった1つだけ**が受け取るためです。

円のタップに独自の処理を割り当てたい場合は `clickable = true` のまま `onClick` を実装し、中心移動は円の外側だけに限定する、という設計になります。今回は「円を動かすデモ」なので透過側を選びました。

## 中心の移動は `center` とマーカーの両方を更新する

`CircleState.center` を書き換えるだけでは、中心を示す紫のマーカーは動きません。中心マーカーも `MarkerState` なので、`position` を同じタイミングで更新します。

```kotlin
fun moveCenter(point: GeoPoint) {
    center = point
    circleState.center = point
    centerMarkerState.position = point
    selectedSpotId = null
}
```

`MarkerState.position` も snapshot state で、`MarkerFingerPrint` の緯度・経度に反映されます。円とマーカーで別々の State ですが、どちらも in-place mutation なので、プロバイダ側は差分更新として扱えます。

# 圏内外の判定と色分け

## ハバーサイン距離

判定はコアと同じハバーサイン式をアプリ側にも置きました。表示用の距離と圏内外の閾値を同じ関数で揃えるためです。

```kotlin
internal const val EARTH_RADIUS_METERS = 6378137.0

internal fun geofenceDistanceMeters(
    from: GeoPointInterface,
    to: GeoPointInterface,
): Double {
    val lat1 = Math.toRadians(from.latitude)
    val lat2 = Math.toRadians(to.latitude)
    val deltaLat = Math.toRadians(to.latitude - from.latitude)
    val deltaLng = Math.toRadians(to.longitude - from.longitude)
    val sinHalfLat = sin(deltaLat / 2)
    val sinHalfLng = sin(deltaLng / 2)
    val a = sinHalfLat * sinHalfLat +
        cos(lat1) * cos(lat2) * sinHalfLng * sinHalfLng
    return 2 * EARTH_RADIUS_METERS * asin(min(1.0, sqrt(a)))
}

internal fun spotsWithinRadius(
    center: GeoPointInterface,
    radiusMeters: Double,
): List<GeofenceSpot> = GEOFENCE_SPOTS.filter { spot ->
    geofenceDistanceMeters(center, spot.position) <= radiusMeters
}
```

境界は「距離 <= 半径」で圏内扱いです。コアの `CircleManager.find` と同じ比較に揃えています。

## マーカーの色は `icon` の差し替えで変える

`MarkerState.icon` は `mutableStateOf` で、`MarkerFingerPrint` に `icon` のハッシュが含まれます。したがって、マーカーを作り直さなくてもアイコンを差し替えれば再描画されます。

```kotlin
val markerStates = remember {
    GEOFENCE_SPOTS.associate { spot ->
        spot.id to MarkerState(
            position = spot.position,
            id = "geofence-spot-${spot.id}",
            icon = /* 初期状態の色 */,
            zIndex = 2,
            onClick = { selectedSpotId = spot.id },
        )
    }
}

SideEffect {
    GEOFENCE_SPOTS.forEach { spot ->
        val inside = spotDistances.getValue(spot.id) <= radiusMeters.toDouble()
        markerStates.getValue(spot.id).icon =
            if (inside) insideIcons.getValue(spot.id) else outsideIcons.getValue(spot.id)
    }
}
```

`ColorDefaultIcon` は `equals` / `hashCode` を色だけでなくオブジェクト同一性で持つため、毎回 `ColorDefaultIcon(...)` を新しく作ると fingerprint が変わり続けます。色ごとのインスタンスを `remember` で使い回し、**同じインスタンスを再代入したときは state が変化しない**ようにしています。

ラベルに施設名を入れているので、`insideIcons` / `outsideIcons` はスポットごとに作っています（`ColorDefaultIcon` の `label` が異なるため）。

## 件数オーバーレイ

上部の `Surface` に、圏内・圏外の件数と凡例を出しています。

```kotlin
val insideSpots = GEOFENCE_SPOTS.filter { spot ->
    spotDistances.getValue(spot.id) <= radiusMeters.toDouble()
}
val outsideCount = GEOFENCE_SPOTS.size - insideSpots.size
```

半径スライダーを動かすと `radiusMeters` の Compose state が変わり、この導出値が再計算されます。円の描画は `CircleState` の mutation、件数は Compose の再コンポーズ、と別経路ですが、同じフレームで更新されるので見た目は同期します。

# プロバイダ間の挙動差（1.3.1 ソース確認＋実機確認待ち）

| 観点 | MapLibre | Open Mobile Maps |
|---|---|---|
| 描画プリミティブ | GeoJSON の `Polygon` を `FillLayer` ＋ `LineLayer` で描画 | `PolygonInfo` を `PolygonLayerInterface`、輪郭を `LineLayerInterface` で描画 |
| リング生成 | コアの `circleToRing`（128分割）＋ `closeRing` | 同じ `circleToRing`。塗りは `ensureCounterClockwise(ring)` で向きを正規化 |
| 輪郭線 | `LineLayer` がポリゴン境界を描く。`lineJoin` / `lineCap` は round | `LineFactory.createLine` に閉じたリングを渡す。こちらも実質的に全周 |
| `zIndex` | feature プロパティに入れ、`fillSortKey` / `lineSortKey` で並びを制御 | 円の塗りは1つの `PolygonLayer` に一括投入。**円ごとの zIndex は使われない**（リスト順） |
| 更新単位 | fingerprint 差分で該当 feature を作り直し、`onPostProcess` で GeoJSON を差し替え | 同じく差分更新だが、`onPostProcess` で全円の fills / outlines を一括 `setPolygons` / `setLines` |
| ±180 跨ぎ | unwrap 済みリングをそのまま1枚のポリゴンとして描画 | 同じリングを使う。OMM 側に子午線分割の処理は見当たらない |
| capability 宣言 | `MapCapability.Circle` の宣言は見つからない（Unknown） | `OpenMobileMapsCapabilities` にも `Circle` の宣言は無い（Unknown） |
| エミュレータ | 表示可 | OpenGL ES 3.2 必須。Mac のエミュレータでは真っ白 |

**形は共通、描画の内部と zIndex の扱いが違う**、というのが結論です。円を1つだけ描く今回のデモでは見た目の差はほぼ出ませんが、複数の円を重ねて zIndex で順序を制御したい場合は、OMM では効かない点に注意してください。

また、`MapCapability.Circle` はどちらのプロバイダも宣言していません。1.3.1 のコアは Unknown を「非対応」と断定しない方針なので、capability を見て円を無効化する分岐を書くと、動くはずの画面で円が消えます。円については **capability を見ずにそのまま渡す**のが安全です。

タップ判定はコア共通の `CircleManager.find`（ハバーサイン）なので、プロバイダによる差はありません。ただしネイティブ側のタップ透過の実装はプロバイダごとに異なり、`clickable = false` のときに地図クリックが必ず届くかは実機で確認が必要です（記録表参照）。

# ハマりどころ

- **`CircleState` の `geodesic` は既定 `true`。** 「平面の円」を期待して `false` を渡すと、高緯度・大半径で見た目が変わり、タップ判定（常に大圏距離）とずれます。東京の 2km 円なら実害はほぼありません。
- **`fillColor` の既定は白の半透明。** 地図背景が明るいとほぼ見えません。デモでは必ず色と alpha を指定しています。
- **`strokeWidth` の既定が State 版とインライン版で違う。** State 版は `1.dp`、インライン版は `2.dp`。同じ見た目にしたければ明示してください。
- **円の内側のタップは `clickable` 次第で消費される。** 中心移動を地図タップで行うなら `clickable = false`。円自体にタップ処理を付けたいなら `true` にして `onClick` を実装し、中心移動は円外に限定する、と切り分けます。
- **`id` は生成時に決まる。** `id` を省略すると初期の中心・半径などからハッシュで自動採番されます。後から半径を変えても id は変わりませんが、別インスタンスを作ると別 id になり得ます。更新を安定させるなら明示指定がおすすめです。
- **`MarkerState.icon` は毎回新しいインスタンスを作らない。** `ColorDefaultIcon` は同一性でハッシュが変わるため、`remember` したインスタンスを使い回さないと、再コンポーズのたびに再描画が走ります。
- **Open Mobile Maps のスクショは実機が必要。** OpenGL ES 3.2 の要件で、エミュレータでは地図が描画されません。
- **この画面は `CatalogScreen` に登録済みです**（デモ ID: `circle-geofence`）。カタログ一覧から開けます。

# ユニットテスト

距離計算と圏内判定は、Compose に依存しない純粋関数として切り出してテストしています。

```bash
ANDROID_HOME=/Users/saitoujou/Library/Android/sdk ./gradlew :app:testDebugUnitTest
# CircleGeofenceTest 8 tests, 0 failures
```

テスト内容は次の8件です。

- 同一地点の距離が 0
- 東京駅→日本橋が 700〜900m の範囲
- 距離が対称（A→B と B→A が一致）
- 上野が 2km 圏外
- 半径 200m で圏内は東京駅のみ
- 半径 1,000m で圏内は4件（東京駅・大手町・有楽町・日本橋）
- 半径 2,000m で圏内9件、上野のみ圏外
- スポットがちょうど半径上にあるとき圏内扱い

# 動作確認

```bash
ANDROID_HOME=/Users/saitoujou/Library/Android/sdk ./gradlew :app:testDebugUnitTest
# CircleGeofenceTest 8 tests, PolygonHolesClassifyTest 8 tests, BUILD SUCCESSFUL

ANDROID_HOME=/Users/saitoujou/Library/Android/sdk ./gradlew :app:assembleDebug
# BUILD SUCCESSFUL
```

- 追加したファイル：`app/src/main/java/com/example/mapconductorprc/demos/CircleGeofenceScreen.kt`、`app/src/test/java/com/example/mapconductorprc/demos/CircleGeofenceTest.kt`、本記事ドラフト
- 編集していないファイル：`CatalogScreen.kt`、`MainActivity.kt`、`HelloMapScreen.kt`
- 追加した依存：なし（既存の `core` / `compose` / `for-maplibre` / `for-openmobilemaps` と junit のみ）

# スクショ差し込みリスト

- [x] `screenshots/demo-circle-geofence.png` — 画面全体（MapLibre、半径1,000m、圏内4件）（エミュレータ撮影済み）
- [ ] `screenshots/issue-11-circle-geofence-openmobilemaps.png` — 同一カメラ位置（Open Mobile Maps）
- [ ] `screenshots/issue-11-circle-radius-500.png` — 半径500m。圏内が絞られ、マーカーがグレーに変わること
- [ ] `screenshots/issue-11-circle-radius-2000.png` — 半径2,000m。上野だけが圏外に残ること
- [ ] `screenshots/issue-11-circle-center-moved.png` — 地図タップで中心を移動した状態（円と中心マーカーが追従）
- [ ] `screenshots/issue-11-circle-spot-bubble.png` — マーカータップ時の吹き出し（距離と圏内外）
- [ ] `screenshots/issue-11-circle-opacity-low.png` — 不透明度5%と80%の比較
- [ ] `screenshots/issue-11-circle-provider-switch.png` — プロバイダ切替直後（カメラ位置が維持されていること）

# 実機での記録表（未計測）

条件：実機（Open Mobile Maps は OpenGL ES 3.2 対応端末）。各行を両プロバイダで実施し、結果を転記する。

| 操作 | プロバイダ | 期待される結果 | 実測 | 備考 |
|---|---|---|---|---|
| 半径スライダーを 200m → 2,000m へドラッグ | MapLibre | 円が滑らかに拡大し、件数が 1→9 に変わる | TODO | 5ms サンプリングで追従するか |
| 半径スライダーをドラッグ | Open Mobile Maps | 同様に追従する | TODO | OMM の一括再描画のコスト |
| 不透明度スライダーを動かす | 両方 | 塗りだけが薄くなる（輪郭線は不変） | TODO | |
| 円の内側をタップ | 両方 | 中心が移動する（`clickable=false` が効く） | TODO | MapLibre で円レイヤがタップを奪わないか |
| 円の外側をタップ | 両方 | 中心が移動する | TODO | |
| マーカーをタップ | 両方 | 吹き出しに距離と圏内外が出る | TODO | マーカーがタップを消費し、中心は動かないこと |
| 半径を 2,000m にする | 両方 | 上野のみ圏外 | TODO | 秋葉原（約1,990m）が圏内に残るか |
| プロバイダ切替 | 両方 | カメラ位置・円・中心・マーカー色を維持 | TODO | |
| 中心移動後にプロバイダ切替 | 両方 | 移動後の中心が維持される | TODO | CircleState の id が同じなら更新扱い |

# まとめ

- `CircleState` は `radiusMeters` や `fillColor` が snapshot state なので、State を作り直さなくてもプロパティの書き換えだけでリアルタイムに再描画できます。スライダーとの相性がよく、コレクタ側もドラッグ向けに `sample` で更新を届けます。
- 円は両プロバイダともコアの `circleToRing`（128分割）をポリゴンとして描くため、形は共通です。違いは描画プリミティブ、zIndex の扱い、一括再描画の単位に出ます。OMM は円ごとの zIndex を使わない点に注意してください。
- タップ判定はコアの `CircleManager.find` がハバーサイン距離で行い、`geodesic` の描画設定には依存しません。円の内側のタップを地図クリックへ通したいときは `clickable = false` が必須です。
- 圏内外の色分けは `MarkerState.icon` の差し替えで実現できます。`icon` は fingerprint に含まれるため、マーカーを作り直さずに色だけ更新できます。色ごとのアイコンインスタンスを使い回すのがコツです。

# 参考リンク

- [MapConductor: android-sdk-core（Circle.kt, tag 1.3.1）](https://github.com/MapConductor/android-sdk-core/blob/1.3.1/src/main/java/com/mapconductor/core/circle/Circle.kt)
- [MapConductor: android-sdk-core（CircleManager.kt, tag 1.3.1）](https://github.com/MapConductor/android-sdk-core/blob/1.3.1/src/main/java/com/mapconductor/core/circle/CircleManager.kt)
- [MapConductor: android-sdk-core（CircleGeometry.kt, tag 1.3.1）](https://github.com/MapConductor/android-sdk-core/blob/1.3.1/src/main/java/com/mapconductor/core/geometry/CircleGeometry.kt)
- [MapConductor: android-sdk-core（Spherical.kt, tag 1.3.1）](https://github.com/MapConductor/android-sdk-core/blob/1.3.1/src/main/java/com/mapconductor/core/spherical/Spherical.kt)
- [MapConductor: android-sdk-core（OverlayCollector.kt, tag 1.3.1）](https://github.com/MapConductor/android-sdk-core/blob/1.3.1/src/main/java/com/mapconductor/core/OverlayCollector.kt)
- [MapConductor: android-sdk-compose（CircleCompose.kt, tag 1.3.1）](https://github.com/MapConductor/android-sdk-compose/blob/1.3.1/src/main/java/com/mapconductor/compose/circle/CircleCompose.kt)
- [MapConductor: android-for-maplibre（MapLibreCircleOverlayRenderer.kt, tag 1.3.1）](https://github.com/MapConductor/android-for-maplibre/blob/1.3.1/src/main/java/com/mapconductor/maplibre/circle/MapLibreCircleOverlayRenderer.kt)
- [MapConductor: android-for-maplibre（MapLibreCircleLayer.kt, tag 1.3.1）](https://github.com/MapConductor/android-for-maplibre/blob/1.3.1/src/main/java/com/mapconductor/maplibre/circle/MapLibreCircleLayer.kt)
- [MapConductor: android-for-openmobilemaps（OpenMobileMapsOverlays.kt, tag 1.3.1）](https://github.com/MapConductor/android-for-openmobilemaps/blob/1.3.1/src/main/java/com/mapconductor/openmobilemaps/OpenMobileMapsOverlays.kt)
