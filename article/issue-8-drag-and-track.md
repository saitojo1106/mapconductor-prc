<!--
タイトル: 【Android】MapConductor でマーカーをドラッグする & 擬似 GPS の移動軌跡を Polyline でリアルタイム描画する
タグ: Android, Kotlin, JetpackCompose, MapLibre, MapConductor, Polyline
-->

# はじめに

前の記事では、MapConductor の `RasterLayer` と `GroundImage` で地図の上に画像を重ねました。今回は「動かす」回です。

- `MarkerState` のドラッグ（`draggable` / `onDragStart` / `onDrag` / `onDragEnd`）
- 擬似 GPS でマーカーを周回ルートに沿って滑らかに動かす
- 移動の軌跡を `Polyline` としてリアルタイムに伸ばす・消す

この3つを1画面にまとめ、MapLibre と Open Mobile Maps を実行時に切り替えられるようにしました。

完成コード: https://github.com/saitojo1106/mapconductor-prc
画面本体: `app/src/main/java/com/example/mapconductorprc/demos/DragAndTrackScreen.kt`

この画面は `CatalogScreen` に登録済みです（デモ ID: `drag-and-track`）。カタログ一覧から開けます。

:::note info
このドラフトの時点で、`:app:assembleDebug` のビルド成功までは確認済みです。代表スクリーンショットと画面録画（`screenshots/demo-drag-and-track.png` / `.mp4`）はヘッドレスエミュレータで取得済みですが、実機でのドラッグ操作・軌跡描画は未実施です。特に Open Mobile Maps 側は OpenGL ES 3.2 対応の実機で確認してください。
:::

# 結論：使った API（MapConductor 1.3.1 で確認したこと）

依存は既存の BOM 1.3.1 のままで、新しいモジュールは追加していません（`core` と `compose`、両プロバイダ実装にすべて入っています）。

```toml:gradle/libs.versions.toml
mapconductorBom = "1.3.1"
```

署名は 1.3.1 のソース（Maven Central の `-sources.jar`）と AAR の `classes.jar` を `javap` で読み、実際にコンパイルして確かめました。

## マーカーのドラッグ

`com.mapconductor.core.marker.MarkerState` のコンストラクタは次のとおりです（1.3.1）。

```kotlin
MarkerState(
    position: GeoPointInterface,
    id: String? = null,
    extra: Serializable? = null,
    icon: MarkerIconInterface? = null,
    animation: MarkerAnimation? = null,
    zIndex: Int? = null,
    clickable: Boolean = true,
    draggable: Boolean = false,
    onClick: ((MarkerState) -> Unit)? = null,
    onDragStart: ((MarkerState) -> Unit)? = null,
    onDrag: ((MarkerState) -> Unit)? = null,
    onDragEnd: ((MarkerState) -> Unit)? = null,
    onAnimateStart: ((MarkerState) -> Unit)? = null,
    onAnimateEnd: ((MarkerState) -> Unit)? = null,
)
```

ポイントは次の4つです。

- ドラッグは `draggable = true` と `onDrag*` コールバックで完結します。地図側（`MapView`）にドラッグ用リスナーを登録する必要はありません。
- コールバックの引数は `MarkerState` 自身です。移動後の座標は `state.position` から読みます。
- `state.position` は `mutableStateOf` で保持されており、書き換えると描画が追従します。
- `MarkerState.position` を直接書き換えれば、ドラッグ以外の方法（擬似 GPS など）でも同じマーカーを動かせます。

```kotlin:demos/DragAndTrackScreen.kt
val markerState = remember {
    MarkerState(
        position = ROUTE.first(),
        id = "gps-presenter",
        icon = ColorDefaultIcon(fillColor = Color(0xFFFF6D00), label = "GPS"),
        clickable = true,
        draggable = true,
        onDragStart = { state ->
            isDragging = true
            isPlaying = false      // 擬似 GPS 再生中なら止める
            state.animate(null)    // 進行中のアニメーションを打ち切る
        },
        onDrag = { state ->
            appendTrail(GeoPoint(state.position.latitude, state.position.longitude))
        },
        onDragEnd = { state ->
            isDragging = false
            appendTrail(GeoPoint(state.position.latitude, state.position.longitude))
        },
    )
}
```

## 軌跡の Polyline

`com.mapconductor.core.polyline.PolylineState` はこうです。

```kotlin
PolylineState(
    points: List<GeoPointInterface>,
    id: String? = null,
    strokeColor: Color = Color.Black,
    strokeWidth: Dp = 1.dp,
    geodesic: Boolean = false,
    clickable: Boolean = true,
    zIndex: Int = 0,
    extra: Serializable? = null,
    onClick: ((PolylineEvent) -> Unit)? = null,
)
```

Compose 側は State を渡す版と、パラメータを直接渡す版があります。

```kotlin
Polyline(state: PolylineState)
Polyline(points, id, strokeColor, strokeWidth, geodesic, zIndex, extra, onClick)
```

軌跡のように「同じ線を少しずつ伸ばす」用途では **`PolylineState` を1個だけ作って `points` を書き換える**のが重要です。パラメータ版は呼ぶたびに `PolylineState` を作り直し、`id` も点列のハッシュから自動生成されるため、1フレームごとに別のポリラインとして追加・削除されます。State 版なら `id` が固定で、更新として扱われます。

```kotlin:demos/DragAndTrackScreen.kt
val trailState = remember {
    PolylineState(
        points = emptyList(),
        id = "gps-trail",
        strokeColor = Color(0xFF1E88E5),
        strokeWidth = 4.dp,
        geodesic = false,
        clickable = false,   // タップは下の地図へ通す
        zIndex = 1,
    )
}

val mapContent: @Composable MapViewScope.() -> Unit = {
    if (trailState.points.size >= 2) {
        Polyline(state = trailState)
    }
    Marker(state = markerState)
}
```

`points` が 2 点未満のときは `Polyline` 自体を呼ばないようにしています。1.3.1 の実装は 2 点未満を空の線として扱いますが、描くものが無いので呼ばないほうが素直です。

## プロバイダの対応宣言

1.3.1 には capability のレジストリがあり、`MapCapability.MarkerDrag` が定義されています。この画面では現在のプロバイダの宣言を読んで、画面上に表示しています。

```kotlin
val status = state.serviceRegistry.capabilityStatus(MapCapability.MarkerDrag)
```

- Open Mobile Maps: `OpenMobileMapsCapabilities` で `MarkerDrag = Supported` を明示宣言
- MapLibre: `MapCapability` の宣言は無し（`Unknown`）。ただし実装は入っていて、後述のとおり長押しドラッグは動きます

`Unknown` は「未宣言」であって「非対応」ではありません。UI では「未宣言（長押しドラッグで動作）」と出しています。

# マーカーのドラッグを実装する

## ドラッグは「長押し」で始まる

両プロバイダとも、**ドラッグ可能なマーカーの上で長押し**するとドラッグが始まります。1.3.1 の実装を読むと、どちらも同じ流れでした。

1. 長押し位置でマーカーをヒットテストする
2. `draggable` でなければ地図の長押しとして扱う
3. `draggable` なら地図のスクロールを止め、タッチを横取りするリスナーをビューに差し込む
4. `ACTION_MOVE` のたびに `state.position` を更新して `onDrag` を呼ぶ
5. `ACTION_UP` / `ACTION_CANCEL` で最終座標を確定してから `onDragEnd` を呼び、スクロールを戻す

実装が違うのは「地図を止める方法」です。

| 項目 | MapLibre | Open Mobile Maps |
|---|---|---|
| スクロール停止 | `uiSettings.isScrollGesturesEnabled = false` とタッチ横取りの併用 | 内側 `MapView.setTouchEnabled(false)` とタッチ横取り |
| ドラッグ中の描画 | `MarkerDragLayer` が専用の GeoJSON ソースを書き換える | 選択中マーカーのレイヤーを直接更新 |
| タイル方式マーカーとの関係 | `shouldTile = { !state.draggable && ... }` でドラッグ可能マーカーはタイル化しない | 同様に `draggable` はタイル化しない |
| capability 宣言 | なし（Unknown） | `MarkerDrag = Supported` |

「ドラッグ可能なマーカーは大量描画用のタイルに載せない」という判断がコア側で共通化されているのは助かります。大量マーカーとドラッグを同じ画面で使っても、ドラッグ対象だけがネイティブマーカーとして残ります。

## 座標のリアルタイム表示

移動後の座標は `state.position` をそのまま読みます。ドラッグ中は毎フレーム更新されるので、`Text` に出すだけで追随します。

```kotlin
Text(
    String.format(
        Locale.US,
        "マーカーの座標: %.5f, %.5f",
        markerState.position.latitude,
        markerState.position.longitude,
    ),
)
```

この画面では、毎フレーム変わる値を**小さな Composable の中だけで読む**ようにしています。状態を読む場所を子 Composable に閉じ込めると、再生中の再コンポーズがその範囲に収まり、地図側の `content` を毎フレーム作り直さずに済みます。

```kotlin
@Composable
private fun StatusPanel(
    position: () -> GeoPointInterface,
    travelledMeters: () -> Double,
    ...
) {
    Text("マーカーの座標: ${formatPosition(position())}")
    ...
}
```

<!-- スクリーンショット: 代表カットは screenshots/demo-drag-and-track.png（ヘッドレスエミュレータ）。Open Mobile Maps と未撮影カットは実機撮影待ち。 -->
![Drag & Track 画面の初期表示（エミュレータ撮影）](screenshots/demo-drag-and-track.png)

> このスクリーンショットはヘッドレスエミュレータ（MapLibre）で撮影しました。Open Mobile Maps 版と未撮影カットは OpenGL ES 3.2 対応の実機で撮影してください。

[▶ 動作動画（MP4）](screenshots/demo-drag-and-track.mp4)

## ドラッグ非対応だった場合の代替

この画面には「タップ移動」モードを用意しました。ON にすると地図のタップ位置へマーカーを移動し、その座標を軌跡に足します。`onMapClick` だけで実装できるので、ドラッグ API が使えないプロバイダでも同じ「座標を動かして軌跡を残す」体験になります。

```kotlin
fun handleMapClick(point: GeoPoint) {
    if (!tapMoveMode || isDragging) return
    isPlaying = false
    markerState.position = point
    travelledMeters = 0.0
    appendTrail(point)
}
```

ドラッグと違い、タップ移動は「移動の途中」がありません。`onDrag` に相当するイベントが無いので、軌跡は移動先に点が打たれるだけになります。プロバイダを増やすときは、`MapCapability.MarkerDrag` が `Unsupported` ならこのモードを既定にする、といった分岐が書けます。

# 擬似 GPS でリアルタイムに動かす

## ルートと補間

ルートは東京駅 → 皇居外苑 → 日比谷 → 有楽町 → 東京駅の周回です。

```kotlin
private val ROUTE = listOf(
    GeoPoint(35.68124, 139.76712),  // 東京駅
    GeoPoint(35.67977, 139.75689),  // 皇居外苑
    GeoPoint(35.67286, 139.75964),  // 日比谷
    GeoPoint(35.67512, 139.76302),  // 有楽町
)
```

4点をそのまま線形補間すると、角で向きが急に変わり、等速で歩いている感じになりません。そこで Catmull-Rom スプラインで周回ルートを密な点列に変換しています（1セグメント24分割）。周回なので、各点の前後は配列の端で折り返します。

```kotlin
private fun smoothClosedLoop(points: List<GeoPoint>, stepsPerSegment: Int): List<GeoPoint> {
    val result = ArrayList<GeoPoint>(points.size * stepsPerSegment + 1)
    for (index in points.indices) {
        val p0 = points[(index - 1 + points.size) % points.size]
        val p1 = points[index]
        val p2 = points[(index + 1) % points.size]
        val p3 = points[(index + 2) % points.size]
        for (step in 0 until stepsPerSegment) {
            result += catmullRom(p0, p1, p2, p3, step.toDouble() / stepsPerSegment)
        }
    }
    result += points.first()
    return result
}
```

補間した点列に対して、先頭からの累積距離（メートル）を配列で持ちます。再生中は「進んだ距離」だけを状態として持てば、座標は `positionAt(distance)` で引けます。距離はハバーサインで計算しました。

```kotlin
private fun distanceMeters(a: GeoPointInterface, b: GeoPointInterface): Double {
    val dLat = Math.toRadians(b.latitude - a.latitude)
    val dLon = Math.toRadians(b.longitude - a.longitude)
    val lat1 = Math.toRadians(a.latitude)
    val lat2 = Math.toRadians(b.latitude)
    val h = sin(dLat / 2).pow(2) + cos(lat1) * cos(lat2) * sin(dLon / 2).pow(2)
    return 2 * 6_371_000.0 * asin(sqrt(h.coerceIn(0.0, 1.0)))
}
```

## フレーム時刻で進める

`LaunchedEffect` の中で `withFrameNanos` を回し、前フレームからの経過時間 × 速度で距離を進めます。固定の `delay` ではなくフレーム時刻を使うので、端末のリフレッシュレートが違っても速度が変わりません。

```kotlin
LaunchedEffect(isPlaying, speedMps) {
    if (!isPlaying) return@LaunchedEffect
    var lastFrameNanos = 0L
    while (true) {
        withFrameNanos { frameNanos ->
            if (lastFrameNanos != 0L) {
                val deltaSeconds =
                    ((frameNanos - lastFrameNanos) / 1_000_000_000.0).coerceAtMost(0.1)
                travelledMeters = wrapDistance(travelledMeters + speedMps * deltaSeconds)
                val next = positionAt(travelledMeters)
                markerState.position = next
                appendTrail(next)
            }
            lastFrameNanos = frameNanos
        }
    }
}
```

経過時間は 0.1 秒で上限を切っています。ホーム画面から戻った直後などに巨大な `delta` が来ても、マーカーがワープしないようにするためです。速度は 4 / 15 / 50 m/s の3段階で切り替えられるようにしました。`LaunchedEffect` のキーに `speedMps` を入れているので、速度を変えるとループが再起動し、現在距離からそのまま再開します。

## 軌跡を伸ばす

毎フレーム点を足すと1周で数千点になり、ポリラインの更新コストが上がります。そこで「最後の点から 3m 以上離れたときだけ足す」ようにしました。移動は滑らか、軌跡の点は間引かれます。

```kotlin
fun appendTrail(point: GeoPoint) {
    if (trailState.points.size >= MAX_TRAIL_POINTS) return
    val last = trailState.points.lastOrNull()
    if (last != null && distanceMeters(last, point) < TRAIL_STEP_METERS) return
    trailState.points = trailState.points + point
    trailCount = trailState.points.size
}
```

`trailState.points` は `PolylineState` の snapshot state です。書き換えると、`OverlayCollector` が状態の変更を検知してポリラインを更新します（1.3.1 の collector は同一 State の書き換えを 5ms 窓でサンプリングし、最新値だけを反映する実装でした）。ドラッグ中も `onDrag` から同じ関数を呼ぶので、指で動かした線もそのまま軌跡になります。

「軌跡クリア」は `trailState.points = emptyList()` にするだけです。空リストは 2 点未満として描画されないため、地図上から線が消えます。マーカーの位置はそのまま残ります。

<!-- TODO: 周回中の軌跡スクショと、軌跡クリア後のスクショ -->
> 📷 未撮影（実機撮影待ち）: 擬似 GPS 再生中（MapLibre） （予定ファイル: `screenshots/issue-8-track-maplibre.png`）

> 📷 未撮影（実機撮影待ち）: 軌跡クリア後（MapLibre） （予定ファイル: `screenshots/issue-8-track-cleared-maplibre.png`）

<!-- TODO: 画面録画（10〜15秒）。再生 → 軌跡が伸びる → ドラッグで座標が変わる、の流れ -->
[TODO: 画面録画 issue-8-drag-and-track.mp4]

# プロバイダ切り替えとカメラ引き継ぎ

地図の出し方と切り替えは前回までの画面と同じです。`mapContent` を一度だけ書き、`MapLibreMapView` / `OpenMobileMapsMapView` に渡します。切り替え時は `LaunchedEffect` で `moveCameraTo()` を呼び、直前のカメラを引き継ぎます。

```kotlin
val mapContent: @Composable MapViewScope.() -> Unit = {
    if (trailState.points.size >= 2) {
        Polyline(state = trailState)
    }
    Marker(state = markerState)
}

LaunchedEffect(useOpenMobileMaps) {
    if (useOpenMobileMaps) {
        openMobileMapsState.moveCameraTo(mapLibreState.cameraPosition)
    } else {
        mapLibreState.moveCameraTo(openMobileMapsState.cameraPosition)
    }
}
```

マーカーの位置・軌跡の点列・再生状態は Compose の状態として画面側が持っているので、地図を差し替えてもそのまま引き継がれます。プロバイダを切り替えるボタンでは、再生中のまま切り替えると挙動が分かりにくいので `isPlaying = false` にしてから切り替えています。

| 確認したいこと | MapLibre | Open Mobile Maps |
|---|---|---|
| 長押しでドラッグが始まるか | TODO | TODO |
| ドラッグ中に地図が動かないか | TODO | TODO |
| ドラッグ中の座標表示が追随するか | TODO | TODO |
| 切り替え後に軌跡が残るか | TODO | TODO |
| 切り替え後に同じ位置から再生できるか | TODO | TODO |

:::note warn
Open Mobile Maps は OpenGL ES 3.2 対応の実機が必要です。Mac のエミュレータでは地図が真っ白になるため、この画面のスクショ・録画も実機で撮る前提です。
:::

# スクショ・録画の差し込みリスト


- [x] `screenshots/demo-drag-and-track.png` — ドラッグ中の座標表示（MapLibre）（エミュレータ撮影済み）
- [ ] `screenshots/issue-8-track-maplibre.png` — 擬似 GPS 再生中で軌跡が伸びている状態（MapLibre）
- [ ] `screenshots/issue-8-track-cleared-maplibre.png` — 軌跡クリア後
- [ ] `screenshots/issue-8-drag-openmobilemaps.png` — ドラッグ中（Open Mobile Maps）
- [ ] `screenshots/issue-8-track-openmobilemaps.png` — 軌跡描画（Open Mobile Maps）
- [ ] `screenshots/issue-8-same-camera-maplibre.png` / `issue-8-same-camera-openmobilemaps.png` — 切り替え直後の同一カメラ比較
- [ ] `screenshots/issue-8-drag-and-track.mp4` — 再生→ドラッグの画面録画

<!-- TODO: 実機で撮影し、screenshots/ へ置いてから URL を raw.githubusercontent.com 形式に差し替える -->

# ハマりどころ

- **ドラッグは長押しで始まります。** 押した瞬間に動き出すわけではありません。`draggable = true` にしただけだと「反応しない」と勘違いしやすいので、UI に「長押しでドラッグ」と明記しておくと親切です。
- **`Polyline(points = ...)` を毎フレーム呼ばないこと。** パラメータ版は毎回 `PolylineState` を作り、`id` も点列から自動生成されるため、更新ではなく追加・削除として扱われます。軌跡は `PolylineState` を1個作って `points` を書き換えます。
- **`MarkerState.position` は書き換えで描画が追従します。** 擬似 GPS でもドラッグでも同じ経路です。別の `MarkerState` を作り直す必要はありません。
- **ドラッグ可能なマーカーはタイル描画の対象外です。** 大量マーカーと併用しても、ドラッグ対象だけがネイティブマーカーとして残ります。
- **`clickable = false` のポリラインはタップを透過します。** 軌跡の下の地図をタップしたい場合はこれを指定します。`clickable` は `fingerPrint` に含まれないため、切り替えても線が作り直されません。
- **Open Mobile Maps の capability 宣言は「できないこと」を書くためのものです。** `MarkerDrag = Supported` が宣言されているのは OMM だけですが、MapLibre 側に宣言が無い＝動かない、ではありません（`Unknown`）。
- **この画面は `CatalogScreen` に登録済みです**（デモ ID: `drag-and-track`）。カタログ一覧から開けます。
- **ビルドには Android SDK が必要です。** この環境では `ANDROID_HOME=/Users/saitoujou/Library/Android/sdk` を明示して実行しました。

# 動作確認

```bash
ANDROID_HOME=/Users/saitoujou/Library/Android/sdk ./gradlew :app:assembleDebug
# BUILD SUCCESSFUL
```

- 追加したファイル：`DragAndTrackScreen.kt`、本記事ドラフト
- 追加した依存：なし（既存の MapConductor BOM 1.3.1 の `core` / `compose` / 両プロバイダ実装のみ）
- 編集していないファイル：`MainActivity.kt`、`CatalogScreen.kt`、`HelloMapScreen.kt`
- 未確認（TODO）：実機でのドラッグ操作、軌跡のリアルタイム描画、Open Mobile Maps 側の表示、スクショ・画面録画

# まとめ

- マーカーのドラッグは `MarkerState(draggable = true, onDragStart, onDrag, onDragEnd)` だけで実装できます。コールバックは `MarkerState` を受け取り、移動後の座標は `state.position` にあります。
- 擬似 GPS は「周回ルートを Catmull-Rom で密にする → 累積距離を持つ → `withFrameNanos` で進んだ距離から座標を引く」の3段で、`MarkerState.position` を書き換えるだけで滑らかに動きます。
- 軌跡は `PolylineState` を1個作って `points` を伸ばすのが正解です。3m 間隔で間引くと、見た目は滑らかなまま点数の増加を抑えられます。
- ドラッグ・軌跡・再生状態はすべて画面側の Compose 状態なので、プロバイダを切り替えてもカメラとあわせて引き継げます。

# 参考リンク

- [MapConductor（GitHub）](https://github.com/MapConductor)
- [MapConductor 日本語ドキュメント](https://mapconductor.com/ja/get-started/)
- [MapLibre Native](https://github.com/maplibre/maplibre-native)
- [Open Mobile Maps](https://github.com/openmobilemaps/maps-core)
- [Catmull–Rom spline（Wikipedia）](https://en.wikipedia.org/wiki/Catmull%E2%80%93Rom_spline)
