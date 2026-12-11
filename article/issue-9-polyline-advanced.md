<!--
タイトル: 【Android】MapConductor の Polyline を深掘りする：複数ルート重ね合わせ・測地線・タップ判定
タグ: Android, Kotlin, JetpackCompose, MapLibre, OpenMobileMaps, MapConductor
-->

# はじめに

前回の記事までで、`Polyline` は「2点を結ぶ線」として使ってきました。今回はその一歩先として、MapConductor 1.3.1 の `Polyline` / `PolylineState` のプロパティ（線幅・色・測地線 `geodesic`・クリック判定 `onClick` / `clickable`・複数ルートの重ね合わせ・`zIndex`・`extra`）を深掘り検証するサンプルを作りました。

東京駅発着の複数ルートを色・太さ違いで同時描画し、

- `geodesic` の ON/OFF で線の形がどう変わるか
- ルートをタップすると何が返ってくるか（どのルートが・線上のどこがタップされたか）
- 重なったルート同士で、どちらがタップされたことになるか
- MapLibre と Open Mobile Maps で挙動がどう違うか

を確認できる画面です。

この画面は `CatalogScreen` に登録済みです（デモ ID: `polyline-advanced`）。カタログ一覧から開けます。

完成コード: https://github.com/saitojo1106/mapconductor-prc
画面本体: `app/src/main/java/com/example/mapconductorprc/demos/PolylineAdvancedScreen.kt`

:::note info
このドラフトの時点で、ビルドは確認済みです。代表スクリーンショットはヘッドレスエミュレータで撮影済みですが、実機での表示確認は未実施です。特に Open Mobile Maps 側の表示と、測地線 ON/OFF の見た目の差は、公開前に実機（OpenGL ES 3.2 対応端末）で確認してください。
:::

# 結論：使った API（MapConductor 1.3.1 で確認したこと）

依存は既存の BOM 1.3.1 のままです。新しいモジュールは追加していません（`core` と `compose`、および両プロバイダ実装がすでに含まれます）。

```toml:gradle/libs.versions.toml
mapconductorBom = "1.3.1"
```

署名と既定値は、1.3.1 の AAR（`core` / `compose` の classes.jar）を `javap` で読み、実際にコンパイルして確かめました。

## PolylineState

```kotlin
// com.mapconductor.core.polyline.PolylineState
PolylineState(
    points: List<GeoPointInterface>,
    id: String? = null,
    strokeColor: Color = Color.Black,
    strokeWidth: Dp = 1.dp,
    geodesic: Boolean = false,
    clickable: Boolean = true,
    zIndex: Int = 0,
    extra: Serializable? = null,
    onClick: ((PolylineEvent) -> Unit)? = null,  // 型エイリアス OnPolylineEventHandler
)
```

`javap` の合成コンストラクタ（既定値の埋め込みコード）で、既定値が「`id=null`、`strokeColor=Color.Black`、`strokeWidth=1.dp`、`geodesic=false`、`clickable=true`、`zIndex=0`、`extra=null`、`onClick=null`」であることを確認しています。

プロパティのうち `strokeColor`、`strokeWidth`、`geodesic`、`clickable`、`zIndex`、`points`、`extra`、`onClick` は public な setter（内部は Compose の snapshot state）を持ちます。`id` には public な setter がありません。生成後にプロパティを書き換えると、`PolylineFingerPrint`（`id`、`strokeColor`、`strokeWidth`、`geodesic`、`zIndex`、`points`、`extra` の7項目のハッシュ）と比較して変更が検知され、地図側に反映される作りです。

注意点が2つあります。

- **`clickable` と `onClick` は fingerprint に含まれません。** つまり `clickable` だけを書き換えても再描画は起きません。ただしタップ判定はタップ時に `PolylineState` を直接読むため、`clickable` の切り替え自体は効きます（後述）。このサンプルでは「タップ判定 ON/OFF」ボタンで全ルートの `clickable` を切り替えられます。
- **`extra` は fingerprint に含まれる**ので、`extra` の書き換えでも再描画が走ります。自由に載せたい Serializable データがある場合はここに入れます（このサンプルではルート名を載せています）。

## Compose 側の Polyline は3つの形がある

```kotlin
// 1) State を渡す版（このサンプルで使用）
Polyline(state: PolylineState)

// 2) points を直接渡す版
Polyline(
    points: List<GeoPointInterface>,
    id: String? = null,
    strokeColor: Color = Color.Black,
    strokeWidth: Dp = 1.dp,
    geodesic: Boolean = false,
    zIndex: Int = 0,
    extra: Serializable? = null,
    onClick: ((PolylineEvent) -> Unit)? = null,
)

// 3) bounds を渡す版（矩形の外周を描く）
Polyline(
    bounds: GeoRectBounds,
    id: String? = null,
    strokeColor: Color = Color.Black,
    strokeWidth: Dp = 1.dp,
    geodesic: Boolean = false,
    zIndex: Int = 0,
    extra: Serializable? = null,
    onClick: ((PolylineEvent) -> Unit)? = null,
)
```

版2と版3には **`clickable` 引数がありません**（1.3.1 の Kotlin メタデータで確認）。タップ判定を切りたい場合は版1（State 版）で `clickable` を持たせる必要があります。

版3の `bounds` 版は、内部で `GeoRectBounds` の4隅から「北東 → 北西 → 南西 → 南東 → 北東」の5点の閉じた線を作る実装でした（バイトコードで確認）。矩形の枠線を引きたいときに便利なショートカットです。

## PolylineEvent

```kotlin
// com.mapconductor.core.polyline.PolylineEvent
class PolylineEvent(
    val state: PolylineState,        // タップされた PolylineState そのもの
    val clicked: GeoPointInterface,  // 線上の最近点（タップ点そのものではない）
)
```

タップ時に返る `clicked` は「タップされた緯度経度」ではなく、**判定したセグメント上でタップ点に最も近い点**です。このサンプルではこの値をそのままマーカー位置にして、線のどこが判定されたかを可視化しています。

# サンプル：東京駅発着の3ルートを同時描画する

## ルート定義

```kotlin:demos/PolylineAdvancedScreen.kt
private data class RouteSpec(
    val id: String,
    val name: String,
    val shortLabel: String,
    val description: String,
    val points: List<GeoPoint>,
    val baseColor: Color,
    val baseWidth: Dp,
    val zIndex: Int,
)
```

用意したルートは次の3本です（距離は画面表示用の haversine 概算で、駅座標から計算した目安です）。

| ルート | 色 | 太さ | zIndex | 点数 | 距離の目安 | 狙い |
|---|---|---|---|---|---|---|
| 山手線ルート | 黄緑 `#80C241` | 5.dp | 3 | 24点 | 約32.5 km | 密な点の多い一周ルート。皇居ランと重なる東側でタップ判定の競合を確認する |
| 皇居ランルート | オレンジ `#FF6D00` | 4.dp | 2 | 11点 | 約6.1 km | 東京駅すぐ西の小さいループ。山手線の東京〜有楽町区間と近い |
| 東京湾横断ロングライン | 青 `#1565C0` | 3.dp | 1 | 9点 | 約105.3 km | 点の間隔が広い（最長区間は千葉みなと〜木更津で約27 km）。`geodesic` の差が出やすい |

一点だけ断っておくと、山手線の駅座標は全て実在の駅の概略位置で、線路の正確な軌跡ではありません。「点の数が多い線」と「点がまばらな長い区間」を比べるためのサンプル座標です。

## State を作って複数並べる

```kotlin:demos/PolylineAdvancedScreen.kt
val polylineStates = remember {
    ROUTE_SPECS.associate { spec ->
        spec.id to PolylineState(
            points = spec.points,
            id = spec.id,
            strokeColor = spec.baseColor,
            strokeWidth = spec.baseWidth,
            geodesic = false,
            clickable = true,
            zIndex = spec.zIndex,
            extra = spec.name,
            onClick = { event ->
                selectedRouteId = event.state.id ?: spec.id
                val clicked = GeoPoint(event.clicked.latitude, event.clicked.longitude)
                clickedPoint = clicked
                clickedMarkerState.position = clicked
            },
        )
    }
}
```

地図側では、`MapViewScope` の中で `Polyline(state)` を並べるだけです。プロバイダを替えても `mapContent` はそのまま使えます。

```kotlin:demos/PolylineAdvancedScreen.kt
val mapContent: @Composable MapViewScope.() -> Unit = {
    ROUTE_SPECS.forEach { spec ->
        polylineStates[spec.id]?.let { state -> Polyline(state) }
    }
    // …
}
```

## ハイライトはプロパティ書き換えで実装する

タップされたルートだけ太くして上に表示し、他は薄くします。State を作り直す必要はなく、既存の State のプロパティを書き換えるだけです（fingerprint が変化を検知します）。

```kotlin:demos/PolylineAdvancedScreen.kt
LaunchedEffect(selectedRouteId) {
    ROUTE_SPECS.forEach { spec ->
        val state = polylineStates[spec.id] ?: return@forEach
        when {
            selectedRouteId == null -> {
                state.strokeColor = spec.baseColor
                state.strokeWidth = spec.baseWidth
                state.zIndex = spec.zIndex
            }
            selectedRouteId == spec.id -> {
                state.strokeColor = spec.baseColor
                state.strokeWidth = spec.baseWidth * 2f
                state.zIndex = spec.zIndex + 10
            }
            else -> {
                state.strokeColor = spec.baseColor.copy(alpha = 0.35f)
                state.strokeWidth = spec.baseWidth
                state.zIndex = spec.zIndex
            }
        }
    }
}
```

薄くするのに `Color.alpha` を使っていますが、`alpha` の効き方はプロバイダで確認が必要です。MapLibre 側は `toMapLibreColorString` が `Color` の R/G/B に加えて alpha を読み取って `rgba(...)` 形式の文字列を作る実装でした（バイトコードで確認）。Open Mobile Maps 側は `strokeStyle(color, widthDp)` ヘルパーに `Color` を渡す形で、alpha をどう扱うかは目視確認が要ります（TODO）。効かないプロバイダでは「太さと zIndex だけが変わる」動きになります。

なお、`zIndex` を上げても**タップ判定の優先順位は上がりません**。判定は重なり順ではなく「最も近いセグメント」で決まるためです（後述）。ハイライトで `zIndex` を上げたルートが、別のルートの下をタップしたときに選ばれる、ということはありません。

<!-- スクリーンショット: 代表カットは screenshots/demo-polyline-advanced.png（ヘッドレスエミュレータ）。Open Mobile Maps と未撮影カットは実機撮影待ち。 -->
![3ルート同時描画（MapLibre・エミュレータ撮影）](screenshots/demo-polyline-advanced.png)

> このスクリーンショットはヘッドレスエミュレータ（MapLibre）で撮影しました。Open Mobile Maps 版と未撮影カットは OpenGL ES 3.2 対応の実機で撮影してください。

> 📷 未撮影（実機撮影待ち）: ルートタップ時のハイライトと情報パネル（MapLibre） （予定ファイル: `screenshots/issue-9-selected-highlight-maplibre.png`）

> 📷 未撮影（実機撮影待ち）: 3ルート同時描画（Open Mobile Maps） （予定ファイル: `screenshots/issue-9-three-routes-openmobilemaps.png`）

## タップ情報の表示

選択中のルートについては、名前・説明・距離・点数に加えて `id` / `extra` / 現在の `zIndex` / 線幅と、タップ位置（線上の最近点）をパネルに表示しています。`extra` に載せたルート名がタップイベント経由で読み戻せることも合わせて確認できます。

```kotlin:demos/PolylineAdvancedScreen.kt
Text("選択中: ${spec.name}（${formatDistance(distance)} / ${spec.points.size}点）")
Text("id=${state.id} / extra=${state.extra} / zIndex=${state.zIndex} / 線幅=${state.strokeWidth.value}dp")
```

距離はこのサンプルの表示専用の haversine 概算です。ライブラリ側に距離計算 API を確認できなかったため（`DistanceResult` は内部のヒット判定用でした）、画面表示は自前計算にしています。

# geodesic：測地線 ON/OFF の差

## 仕組み（1.3.1 のバイトコードで確認したこと）

両プロバイダとも、描画前に core の `densifyAndNormalize(points, geodesic)` で点列を補間（densify）してから描きます。その中身は次のとおりでした。

- `geodesic = true` → `WGS84Geodesic.createInterpolatePoints`（WGS84 楕円体上の測地線で補間）
- `geodesic = false` → `Planar.createInterpolatePoints`（緯度・経度を線形補間）

補間後の点列は正規化（経度のラップ処理）され、プロバイダごとに次のように変換されます。

- MapLibre: `buildUnwrappedPolylinePath`（densify + 経度の unwrap）で **1本の GeoJSON `LineString` Feature** にする
- Open Mobile Maps: `buildPolylineSegments`（densify + 子午線での分割）で **複数の `LineInfo` に分割**する

どちらも「点が2つ未満なら空を返す」実装だったので、1点だけの Polyline は描かれません（例外にもなりません）。

## サンプルでの切り替え

```kotlin:demos/PolylineAdvancedScreen.kt
fun setGeodesicAll(value: Boolean) {
    geodesicAll = value
    polylineStates.values.forEach { it.geodesic = value }
}
```

このサンプルでは全ルート共通の切り替えにしています。駅間隔の短い山手線や皇居ランでは補間方法の差はほぼ見えませんが、千葉みなと〜木更津（約27 km）のような長い区間では、測地線の方がわずかに北へ膨らんで描かれます。東京湾横断ラインをズームアウトして ON/OFF を切り替えると、その差を確認できます。

タップ判定も `geodesic` の設定に合わせて行われます。ヒット判定側も同じく、区間ごとに `WGS84Geodesic.pointOnLineOrNull` と `Planar.pointOnLineOrNull` を切り替えてセグメントとの距離を見る実装でした。つまり「見えている線」と「判定している線」の形が食い違うことはありません。

<!-- TODO: geodesic ON/OFF の比較スクショ（東京湾横断区間を拡大） -->
> 📷 未撮影（実機撮影待ち）: 測地線 OFF（直線補間）（MapLibre） （予定ファイル: `screenshots/issue-9-geodesic-off-maplibre.png`）

> 📷 未撮影（実機撮影待ち）: 測地線 ON（MapLibre） （予定ファイル: `screenshots/issue-9-geodesic-on-maplibre.png`）

> 📷 未撮影（実機撮影待ち）: 測地線 OFF（Open Mobile Maps） （予定ファイル: `screenshots/issue-9-geodesic-off-openmobilemaps.png`）

> 📷 未撮影（実機撮影待ち）: 測地線 ON（Open Mobile Maps） （予定ファイル: `screenshots/issue-9-geodesic-on-openmobilemaps.png`）

# タップ判定の仕様（バイトコードで確認したこと）

ここは実際にコードを書く前に知っておくと助かる挙動が多かったので、1.3.1 の実装で確認した範囲をまとめます。

## 判定の流れ

1. タップは「マーカー → オーバーレイ → 地図クリック」の順で処理される（`BaseMapViewController.dispatchTap`）。
2. オーバーレイ同士の優先順位は `OverlayHitResolver.CANONICAL_ORDER` の **Circle → GroundImage → Polyline → Polygon** の順で、最初にヒットした種類で止まる。
3. Polyline にヒットした場合は `onMapClick` は**呼ばれません**。逆に言えば、`onMapClick` が呼ばれたのは「マーカーにもどのオーバーレイにもヒットしなかった」タップだけです。このサンプルで「地図をタップしたら選択解除」を `onMapClick` に置いているのはそのためで、ルートのタップを取り消してしまうことはありません。
4. Polyline の中での勝者は、**全ルートの全セグメントの中でタップ点に最も近いもの**です（`PolylineManager.find` が全候補を集めて最小距離を選ぶ）。`zIndex` は判定には使われません。

## 許容距離（タップされたかどうか）

判定の許容距離は、設定値 `Settings.Default.tapTolerance`（dp）を px 化し、現在のズームの `metersPerPixel` と掛けた値です。ズームが小さいほど許容距離（メートル換算）は広くなります。開始する前にカメラの `visibleRegion` とセグメントの矩形が重なっているかのチェックもあるため、画面外の線が判定対象になることはありません。

## clickable と onClick の関係

- `clickable = false` の Polyline は `PolylineManager.find` の対象外になります。タップされても `onClick` は呼ばれず、判定も吸収しません（次の候補や地図クリックに進みます）。
- 一方で、`clickable = true` でも `onClick = null` の Polyline は**タップを吸収します**。`resolveTap` は「ヒットしたか」だけで `OverlayHit` を作り、`onMapClick` の発火を止めるためです。コールバック側の `dispatchClick` は `state.onClick` とコントローラ側リスナーの両方を null 安全に呼ぶので、未設定の `onClick` で落ちることはありませんが、「何も起きないのに地図クリックも来ない」状態になります。

つまり「タップを反応させたい線だけ `clickable = true`＋`onClick` 設定」「装飾だけの線は `clickable = false`」という使い分けが安全です。このサンプルでは全ルート共通の「タップ判定 ON/OFF」でこの差を確認できます。

<!-- TODO: clickable OFF でルートをタップしても反応しないことのスクショ -->
> 📷 未撮影（実機撮影待ち）: タップ判定 OFF（MapLibre） （予定ファイル: `screenshots/issue-9-clickable-off-maplibre.png`）

> 📷 未撮影（実機撮影待ち）: タップ判定 ON で最近点にマーカー表示（MapLibre） （予定ファイル: `screenshots/issue-9-clicked-closest-point-maplibre.png`）

# プロバイダ間の描画の違い

同じ `PolylineState` を渡しても、内部の変換はプロバイダごとに違います（1.3.1 のバイトコードで確認した範囲）。

| 項目 | MapLibre（`for-maplibre`） | Open Mobile Maps（`for-openmobilemaps`） |
|---|---|---|
| 描画形式 | GeoJSON の `LineString` Feature（1 Polyline = 1 Feature） | `LineInfo` のリスト。子午線で分割されたセグメントごとに生成される |
| 経度ラップ（±180°）の扱い | `buildUnwrappedPolylinePath` で経度を unwrap して1本に繋ぐ | `buildPolylineSegments` で子午線を境に分割する |
| 色の変換 | `toMapLibreColorString` が R/G/B と alpha から `rgba(...)` 文字列を作る | `strokeStyle(color, widthDp)` ヘルパーに `Color` と `Dp` をそのまま渡す |
| 更新方法 | `strokeColor` / `strokeWidth` / `zIndex` / `id` を Feature のプロパティとして持たせ、スタイル側で読む | `updatePolylineProperties` で `LineInfo` を再生成する |

日付線をまたぐような長い線では、MapLibre は「unwrap して1本」、Open Mobile Maps は「分割して複数本」という違いになります。見た目が同じかどうかは実機スクショで確認する項目として残しています（TODO）。

`strokeWidth` はどちらのプロバイダでも `Dp` のまま渡されます。密度の違う端末で見た目の太さがどう揃うかも `Dp` なので一貫するはずですが、実機での確認は TODO です。

# プロバイダ切り替えとカメラ引き継ぎ

地図の出し方とプロバイダ切り替えは前回までの画面と同じ形です。`mapContent` を一度だけ書き、`MapLibreMapView` / `OpenMobileMapsMapView` に渡すだけです。切り替え時は `LaunchedEffect` で `moveCameraTo()` を呼び、直前のカメラ位置を引き継ぎます。

```kotlin:demos/PolylineAdvancedScreen.kt
LaunchedEffect(useOpenMobileMaps) {
    if (useOpenMobileMaps) {
        openMobileMapsState.moveCameraTo(mapLibreState.cameraPosition)
    } else {
        mapLibreState.moveCameraTo(openMobileMapsState.cameraPosition)
    }
}
```

Polyline の State はプロバイダ非依存（core 側）なので、切り替え時に作り直す必要はありません。選択中のハイライトや `geodesic` / `clickable` の設定もそのまま引き継がれます。

<!-- TODO: 同一カメラ位置で両プロバイダ並べたスクショ -->
> 📷 未撮影（実機撮影待ち）: 同一カメラ位置（MapLibre） （予定ファイル: `screenshots/issue-9-same-camera-maplibre.png`）

> 📷 未撮影（実機撮影待ち）: 同一カメラ位置（Open Mobile Maps） （予定ファイル: `screenshots/issue-9-same-camera-openmobilemaps.png`）

:::note warn
Open Mobile Maps は OpenGL ES 3.2 対応端末（実機）で撮る必要があります。Mac のエミュレータでは地図が真っ白になるため、この画面のスクショも実機で撮る前提です。
:::

# スクショ差し込みリスト


- [x] `screenshots/demo-polyline-advanced.png` — 3ルート同時描画（MapLibre）（エミュレータ撮影済み）
- [ ] `screenshots/issue-9-selected-highlight-maplibre.png` — ルートタップ時のハイライトと情報パネル（MapLibre）
- [ ] `screenshots/issue-9-three-routes-openmobilemaps.png` — 3ルート同時描画（Open Mobile Maps）
- [ ] `screenshots/issue-9-geodesic-off-maplibre.png` / `screenshots/issue-9-geodesic-on-maplibre.png` — 測地線 OFF/ON の比較（MapLibre、東京湾横断区間の拡大）
- [ ] `screenshots/issue-9-geodesic-off-openmobilemaps.png` / `screenshots/issue-9-geodesic-on-openmobilemaps.png` — 測地線 OFF/ON の比較（Open Mobile Maps）
- [ ] `screenshots/issue-9-clickable-off-maplibre.png` — タップ判定 OFF
- [ ] `screenshots/issue-9-clicked-closest-point-maplibre.png` — タップ位置（線上の最近点）のマーカー表示
- [ ] `screenshots/issue-9-same-camera-maplibre.png` / `screenshots/issue-9-same-camera-openmobilemaps.png` — 同一カメラ位置の比較
- [ ] 非選択ルートの alpha（0.35）が両プロバイダで効いているかの確認スクショ

<!-- TODO: 実機で撮影し、screenshots/ へ置いてから URL を raw.githubusercontent.com 形式に差し替える -->

# ハマりどころ

- **Compose の便利版 `Polyline(points, ...)` / `Polyline(bounds, ...)` には `clickable` 引数がありません。** タップ判定を切りたい場合は State 版で `PolylineState` を作る必要があります。
- **`id` に public な setter はありません。** 生成時に渡す値として扱ってください。後から差し替えたい場合は State を作り直す形になります。
- **`clickable` と `onClick` は fingerprint の対象外です。** `clickable` の書き換えで再描画は起きませんが、タップ判定はタップ時に State を読むため効きます。逆に「書き換えたのに画面が変わらない」のは正常な挙動です。
- **`onClick` 未設定でもタップは吸収されます。** `clickable = true` の線は、`onClick` がなくても `onMapClick` を止めます。装飾だけの線は `clickable = false` にしましょう（このサンプルの「タップ判定 OFF」で確認できます）。
- **タップ位置（`event.clicked`）は線上の最近点です。** 「タップされた正確な緯度経度」が欲しい場合は、`MapView` の `onMapClick` で受け取れる位置情報と組み合わせる必要があります。ただし `onMapClick` はオーバーレイにヒットしなかったときしか来ない点に注意してください。
- **判定の優先順位は「最寄りセグメント」で決まり、`zIndex` は効きません。** ハイライトで上に見せても、タップ判定では下の線が近い方が選ばれます。重ね合わせた線同士で確実に上を選びたい場合は、タップ側で `clickable` を切り替えるような工夫が要ります。
- **オーバーレイ種別間の優先順位は Circle → GroundImage → Polyline → Polygon です。** Polyline の上に Circle が重なっている場所では、Polyline の `onClick` は呼ばれません。
- **点が2つ未満の Polyline は描かれません。** 1点だけ渡しても例外にはならず、空の描画になります。
- **この画面は `CatalogScreen` に登録済みです**（デモ ID: `polyline-advanced`）。カタログ一覧から開けます。

# 動作確認

```bash
ANDROID_HOME=/Users/saitoujou/Library/Android/sdk ./gradlew :app:assembleDebug
# BUILD SUCCESSFUL
```

- 追加したファイル：`PolylineAdvancedScreen.kt`、本記事ドラフト
- 追加した依存：なし（既存の MapConductor BOM 1.3.1 の `core` / `compose` / 両プロバイダ実装のみ）
- 編集していないファイル：`MainActivity.kt`、`CatalogScreen.kt`、`HelloMapScreen.kt`
- 未確認（TODO）：実機での表示（両プロバイダ）、`geodesic` ON/OFF の見た目の差、非選択ルートの alpha の効き具合、タップ判定の許容距離の体感、スクショ撮影

# まとめ

- `PolylineState` の既定値は `strokeColor=Color.Black`、`strokeWidth=1.dp`、`geodesic=false`、`clickable=true`、`zIndex=0`、`extra=null`、`onClick=null` です。色・太さ・`geodesic`・`zIndex` は fingerprint 経由で画面から書き換えが効きますが、`clickable` と `onClick` は描画対象外で、判定時に直接読まれます。
- Compose の便利版（points 版・bounds 版）には `clickable` が無いので、タップ判定を扱うなら State 版が基本になります。bounds 版は矩形の枠線用のショートカットでした。
- `geodesic=true` では WGS84 測地線で、`false` では緯度・経度の線形補間で点列が densify され、描画とタップ判定の両方で同じ補間が使われます。差が見えるのは点の間隔が広い区間です。
- タップはマーカー → Circle → GroundImage → Polyline → Polygon の順で処理され、Polyline の中では最寄りセグメントが勝ちます。`zIndex` は描画順にしか効きません。
- MapLibre は GeoJSON の `LineString`（経度 unwrap）、Open Mobile Maps は `LineInfo`（子午線分割）と内部変換が違いますが、同じ `PolylineState` と `mapContent` のままプロバイダを切り替えてカメラを引き継げます。

# 参考リンク

- [MapConductor（GitHub）](https://github.com/MapConductor)
- [MapConductor 日本語ドキュメント](https://mapconductor.com/ja/get-started/)
- [MapLibre Native](https://github.com/maplibre/maplibre-native)
- [Open Mobile Maps](https://github.com/openmobilemaps/maps-core)
