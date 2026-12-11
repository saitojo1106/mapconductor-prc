<!--
タイトル: 【Android】MapConductor 1.3.1 のカメラ制御とマップイベントを試す（アニメーション移動・Bounds フィット・チルト/回転・タップでピン追加）
タグ: Android, Kotlin, JetpackCompose, MapLibre, MapConductor
-->

# はじめに

前の記事では、MapConductor で「地図に載せるもの」をプロバイダ非依存に書いて MapLibre と Open Mobile Maps を切り替えたり、マーカーの見た目を差し替えたりしました。今回はカメラとイベントに絞って深掘りします。

- プリセット地点（東京駅 / 渋谷駅 / 浅草駅 / 新宿駅）への**アニメーション付きカメラ移動**
- 複数地点が画面に収まる **Bounds フィット**
- **チルト（傾き）・ベアリング（回転）の操作とリセット**
- マップ**タップ／ロングタップで動的にマーカーを追加・クリア**
- 現在のカメラ状態（緯度・経度・ズーム・チルト・ベアリング）の**リアルタイム表示**と、カメラ移動イベント（開始／移動中／終了）のカウント
- MapLibre ↔ Open Mobile Maps の切り替え（カメラ引き継ぎ付き）

を1画面 `CameraEventsScreen.kt` にまとめました。API は Maven Central の `1.3.1` の AAR とタグ `1.3.1` のソースで確認したものだけを使っています（新しい資料の API が 1.3.1 に無い、という落とし穴は過去記事でも踏んでいます）。

<!-- スクリーンショット: 代表カットは screenshots/demo-camera-events.png（ヘッドレスエミュレータ）。Open Mobile Maps と未撮影カットは実機撮影待ち。 -->
![カメラ／イベント画面全体（MapLibre・エミュレータ撮影）](screenshots/demo-camera-events.png)

> このスクリーンショットはヘッドレスエミュレータ（MapLibre）で撮影しました。Open Mobile Maps 版と未撮影カットは OpenGL ES 3.2 対応の実機で撮影してください。

完成コード: https://github.com/saitojo1106/mapconductor-prc
画面本体: `app/src/main/java/com/example/mapconductorprc/demos/CameraEventsScreen.kt`

:::note info
このドラフトの時点で、実機でのスクショとイベント回数の実測は未取得です。「ソース（1.3.1）で確認できたこと」と「実機で確かめること」を分けて書いています。後者は本記事末尾の記録表を埋めてから結論を書き直してください。
:::

# 使った API（1.3.1 で確認したもの）

## カメラの型：`MapCameraPosition`

```kotlin
MapCameraPosition(
    position: GeoPointInterface,
    zoom: Double = 0.0,
    bearing: Double = 0.0,
    tilt: Double = 0.0,
    paddings: MapPaddingsInterface? = MapPaddings.Companion.Zeros,
    visibleRegion: VisibleRegion? = null,
)
```

`zoom` / `bearing` / `tilt` の既定値はすべて `0.0` です。`MapCameraPosition.Default` は位置 `(0.0, 0.0)`・ズーム 0 です。つまり「位置だけ渡してズームを指定しない」と世界全体が画面に入るような寄りになります。プリセットボタンでは `zoom = 15.0` を明示しています。

## カメラを動かす：`moveCameraTo` と `fitBounds`

`MapViewStateInterface`（両プロバイダの State が実装）にある共通 API はこの3つだけです。

```kotlin
fun moveCameraTo(cameraPosition: MapCameraPosition, durationMillis: Long? = 0)
fun moveCameraTo(position: GeoPoint, durationMillis: Long? = 0)
fun fitBounds(bounds: GeoRectBounds, padding: Int = 0)
```

大事なのは **`durationMillis` の意味**です。コアの `MapViewState.moveCameraTo` の実装はこうなっています。

- `durationMillis == null` または `0L` → コントローラの `moveCamera()`（**瞬間移動**）
- `durationMillis > 0` → コントローラの `animateCamera(cameraPosition, durationMillis)`（**アニメーション**）

既定値は `0` なので、`moveCameraTo(camera)` と書いただけではアニメーションしません。「アニメーション付きで移動したい」場合は `durationMillis = 1200L` のように明示します（この画面のプリセットボタンは 1200ms）。

`GeoPoint` を渡すオーバーラップは、今のカメラの `copy(position = ...)` として処理されるので、**現在のズーム・ベアリング・チルトを保ったまま位置だけ**変えられます。対して `MapCameraPosition` を渡すオーバーラップは渡した値そのもので移動します（指定省略した項目は `MapCameraPosition` の既定値＝0 になります）。

一方 `fitBounds` には **duration のパラメータがありません**。後述のとおり、両プロバイダとも即時フィットです。「フィットもアニメーションさせたい」という場合は共通 API では直接表現できない点に注意してください。

```kotlin
// GeoRectBounds は southWest / northEast が null の空の箱として作り、extend() で広げる
val bounds = GeoRectBounds()
points.forEach { bounds.extend(it) }   // extend(point: GeoPointInterface)
activeState.fitBounds(bounds, padding = 48)
```

`GeoRectBounds(southWest: GeoPoint? = null, northEast: GeoPoint? = null)` で、空の場合は `isEmpty == true` です。`extend()` は経度が日付変更線を跨ぐ場合の最小弧も考慮しています（本記事の範囲は国内なので関係しませんが、世界中の点を含む場合は効いてきます）。

## マップイベント：`MapView` のコールバック

`MapLibreMapView` / `OpenMobileMapsMapView` の共通パラメータ（1.3.1 のシグネチャ順）:

| パラメータ | 型 | この画面での用途 |
|---|---|---|
| `onMapLoaded` | `(MapViewStateInterface<*>) -> Unit` | 未使用（定義だけ確認） |
| `onMapClick` | `(GeoPoint) -> Unit` | 青ピンを追加 |
| `onMapLongClick` | `(GeoPoint) -> Unit` | 赤ピンを追加 |
| `onCameraMoveStart` | `(MapCameraPosition) -> Unit` | 「開始」カウンタ＋最終イベント表示 |
| `onCameraMove` | `(MapCameraPosition) -> Unit` | 「移動中」カウンタ＋最終イベント表示 |
| `onCameraMoveEnd` | `(MapCameraPosition) -> Unit` | 「終了」カウンタ＋最終イベント表示 |

普通のタップは「マーカーが当たればマーカー、次に他のオーバーレイ、最後に地図クリック」というカスケードで、**どれか1つだけ**が配送されます（コアの `dispatchTap`）。MapLibre は `handleMapClick(point) = dispatchTap(point.toGeoPoint())`、Open Mobile Maps は `onClickConfirmed` から `dispatchTap(position)` を呼ぶ形です。したがって既存ピンをタップすると地図クリックにはならず、ピンの `onClick`（吹き出し表示）が配送されるはずです（実機確認事項として記録表に残しています）。

長押しは両方とも「ドラッグ可能なマーカーの上ならドラッグ開始、そうでなければ地図の長押し」です。この画面のピンはドラッグ不可なので、そのまま `onMapLongClick` として配送されます。

## 現在のカメラを読む：`state.cameraPosition`

「カメラを読む正規の経路は `MapViewStateInterface.cameraPosition`」とコアのコメントに明記されています。プロパティの実体は Compose の `MutableState` 裏付け（`_cameraPosition by mutableStateOf(...)`）なので、コンポーザブルの中で読むだけでカメラが動くたびに再コンポーズされます。オーバーレイはこれをそのまま表示しています。

なお両プロバイダとも `optimisticCameraUpdate = false` が既定です。`moveCameraTo` を呼んでも **要求した値はすぐには `cameraPosition` に入りません**。ネイティブ SDK が実際に適用した値がカメライベント経由で `setCameraPositionInternal` されてから入ります（コントローラ未接続の間だけ要求値を保持します）。

# サンプル画面の組み立て

地図の出し方、プロバイダ切り替え、`mapContent` の共有、切り替え時のカメラ引き継ぎは前の記事と同じ方式です。新しいのはカメラ操作とイベント処理だけです。

## プリセット地点へのアニメーション移動

| 地点 | 緯度 | 経度 | アクセント色 |
|---|---|---|---|
| 東京駅 | 35.6812 | 139.7671 | 赤 |
| 渋谷駅 | 35.6580 | 139.7016 | 青 |
| 浅草駅 | 35.7101 | 139.8107 | 緑 |
| 新宿駅 | 35.6895 | 139.6917 | 橙 |

```kotlin
Button(
    onClick = {
        activeState.moveCameraTo(
            MapCameraPosition(position = preset.point, zoom = 15.0),
            durationMillis = PRESET_ANIMATION_MS,   // 1200L
        )
    },
) { Text(preset.shortLabel) }
```

`activeState` は表示中のプロバイダの State です。

```kotlin
val activeState: MapViewStateInterface<*> =
    if (useOpenMobileMaps) openMobileMapsState else mapLibreState
```

`zoom` / `bearing` / `tilt` は `MapCameraPosition` の既定値（`bearing = 0`、`tilt = 0`）が入るので、プリセットへ飛ぶたびに傾きと回転もまっすぐに戻ります。

## Bounds フィット

```kotlin
private fun boundsOf(points: List<GeoPoint>): GeoRectBounds {
    val bounds = GeoRectBounds()
    points.forEach { bounds.extend(it) }
    return bounds
}

// ボタン側
activeState.fitBounds(boundsOf(PRESETS.map { it.point }), padding = 48)
```

4駅すべての外接矩形に収まるようズームと中心が決まります。東京〜新宿〜浅草と広い範囲なので、フィット後はズームがかなり引いた状態になります。

## チルト／ベアリングの操作とリセット

```kotlin
// チルト +10°（上限 60°）
val current = activeState.cameraPosition
activeState.moveCameraTo(
    current.copy(tilt = (current.tilt + 10.0).coerceIn(0.0, 60.0)),
    durationMillis = ADJUST_ANIMATION_MS,   // 600L
)
// ベアリング +45°（360° でラップ）
activeState.moveCameraTo(
    current.copy(bearing = (current.bearing + 45.0).mod(360.0)),
    durationMillis = ADJUST_ANIMATION_MS,
)
// リセット
activeState.moveCameraTo(current.copy(bearing = 0.0, tilt = 0.0), durationMillis = 800L)
```

現在の `cameraPosition` を `copy()` して1項目だけ差し替えるので、位置とズームは保たれます。ベアリングは `(x).mod(360.0)` で `0〜360` に収め、`-45` や `405` のような値を渡しません。チルトはこの画面では `0〜60` の正の範囲だけを操作しています。負のチルトの意味は後述のプロバイダ差で説明します。

## タップ／ロングタップでピンを追加・クリア

追加ピンは `mutableStateListOf<TappedPin>()` で持ち、タップのたびに `MarkerState` を作って末尾に追加します。

```kotlin
fun addTappedPin(point: GeoPoint, isLongClick: Boolean) {
    tappedPinSeq += 1
    tappedPins += TappedPin(
        sourceLabel = if (isLongClick) "長押し" else "タップ",
        state = MarkerState(
            position = point,
            id = "user-pin-$seq",          // 連番で一意にする
            extra = seq,
            icon = ColorDefaultIcon(
                fillColor = if (isLongClick) Color(0xFFC2185B) else Color(0xFF1976D2),
                strokeColor = Color.White,
                strokeWidth = 2.dp,
            ),
            onClick = { clicked -> selectedMarker = clicked },
        ),
    )
}
```

`id` を明示するのは、省略すると位置などのハッシュから作られて同位置の複数マーカーで衝突しうるためです（大量マーカーの記事でも同じ注意点でした）。クリアボタンはリストを空にし、選択中だったピンの吹き出しも閉じます。

## カメラ状態オーバーレイとイベントのカウント

上部オーバーレイに、現在のカメラといまのプロバイダ、追加ピン数、カメライベントのカウントを表示します。

```kotlin
val camera = activeState.cameraPosition   // 読むだけで再コンポーズされる
Text(String.format(Locale.US, "緯度 %.4f / 経度 %.4f", camera.position.latitude, camera.position.longitude))
Text(String.format(Locale.US, "ズーム %.2f / チルト %.1f° / ベアリング %.1f°", camera.zoom, camera.tilt, camera.bearing))
```

イベント側は `onCameraMoveStart` / `onCameraMove` / `onCameraMoveEnd` でそれぞれカウンタを1つずつ増やし、「最終」イベント名を更新します。このカウンタはプロバイダ間の発火仕様の違いを画面上でそのまま観察するためのものです（次節）。

# プロバイダ間の挙動差（1.3.1 ソース確認＋実機確認待ち）

以下はタグ `1.3.1` のソースで確認できた実装の違いです。実機でカウンタとスクショを撮って裏を取る項目には「要実機確認」と付けています。

## アニメーションの実装

| 観点 | MapLibre | Open Mobile Maps |
|---|---|---|
| `animateCamera` | ネイティブの `map.animateCamera(cameraUpdate, duration.toInt())` を呼ぶだけ | SDK にカメラアニメーションの受け口が無いため、自前でフレームを刻む（補間＋イージング）ループ |
| 補間の終端 | SDK 任せ | 最後に「要求された値そのもの」を適用して補間誤差を残さない |
| 途中で触れたら | SDK のアニメーション継続仕様に従う | タッチダウンで自前ループをキャンセル（消費せず通常操作は流す） |
| `fitBounds` | `CameraUpdateFactory.newLatLngBounds(bounds, padding)` を `moveCamera` で即時適用 | `moveToBoundingBox(RectCoord(SW/NE), paddingPc, false, null, null)` で即時適用 |

## `padding` の意味がプロバイダで違う

共通 API の `fitBounds(bounds, padding: Int)` は同じ数値を受け取りますが、実装が変換します。

- MapLibre：`padding` をそのまま px として `newLatLngBounds` に渡します。
- Open Mobile Maps：`paddingPc = (padding / viewportWidth).coerceIn(0f, 0.4f)` とビューポート幅に対する**割合に変換**してから渡します（上限 0.4 で頭打ち）。

つまり同じ `48` でも、画面幅によって効き方が変わります。余白を揃えたい場合はプロバイダごとに値を変える必要があるかもしれません。スクショで比較する項目です。

## チルトの表現

- **MapLibre**：`tilt >= 0` のときはネイティブカメラの `pitch` にそのまま渡します（`CameraPosition.Builder.tilt(tilt)`）。論理ズームは `ZoomAltitudeConverter` で MapLibre ズーム（256px タイル基準、論理ズームとは1段差）に変換してから渡し、読み戻しも変換します。
- **Open Mobile Maps**：2D カメラにピッチが無いため、ビュー自体を X 軸まわりに回して遠近感を作る擬似表現です（`OpenMobileMapsTiltEmulation`）。`tilt >= 0` のときは中心もズームも動かしません。
- **共通の約束事**：`tilt < 0` のときは「指定位置はターゲットではなくカメラ位置」と解釈し、ターゲットを進行方向（ベアリング）へ前進させる、という Google Maps 系の回避策が両プロバイダで**同じ定数**（距離スケール `1.83`、最大チルト 60° でのズームオフセット `-0.9`）で実装されています。プロバイダをまたいでカメラを引き継いでも論理カメラ（位置・ズーム・チルト）が揃うのはこのためです。

この画面のチルトボタンは `0〜60` の正の範囲だけを扱うので、概ね「MapLibre は本物のピッチ、Open Mobile Maps はビュー回転による擬似ピッチ」の見え方の差を観察できます。

## カメライベントの発火仕様（要実機確認）

ここがもっともプロバイダ差の大きいところです。

**MapLibre（1.3.1 ソース）**

- `onCameraMoveStart`：`MoveGestureDetector.onMoveBegin`（ユーザーのパン開始時）からだけ発行されます。プログラムからの `moveCameraTo` / `fitBounds` では開始イベントは出ません。
- `onCameraMove`：ネイティブの `onCameraMove` のたび、論理カメラと可視領域（4隅の逆投影）を組み立てて発行配布します。
- `onCameraMoveEnd`：ネイティブの `onCameraIdle` で発行される経路に加え、`handleMoveCamera` / `handleAnimateCamera` / `handleFitBounds` が**命令を出した直後に** `emitCameraMoveEnd` を発行する経路があります。プログラムアニメーションでは「開始直後の終了」と「アニメーション完了時の idle による終了」が両方数えられうる、というのがソースからの読みです。要実機確認。

**Open Mobile Maps（1.3.1 ソース）**

- `onCameraMoveStart`：プロバイダ内に `cameraMoveStartCallback` を呼ぶ箇所を確認できませんでした。設定口自体は共通ですが、**発行されない可能性**があります。要実機確認。
- `onCameraMove`：`onVisibleBoundsChanged` / `onRotationChanged` から `notifyCamera()` を通りますが、**1フレームに1回へ間引き**、前回とまったく同じカメラは配りません（ソースコメントによれば、この SDK は同じ値を1秒に388回通知してくるため、間引きないとメインスレッドの逆投影が膨大になるそうです）。同じ「移動中」でも MapLibre より通知回数が抑えられるはずです。
- `onCameraMoveEnd`：確認できたのはジェスチャ完了時（`onMoveComplete` → `emitCameraMoveEndFromGesture`）だけです。プログラムアニメーションが終わったときに終了イベントが出るかどうかはソース上はっきりしませんでした。要実機確認。

:::note warn
この差は「どちらが正しい」ではなくプロバイダの素性の違いです。`onCameraMove` の回数に依存する処理（状態の書き込み、DB 書き込みなど）はプロバイダを替えると頻度が変わる前提で書く必要があります。このサンプル自体も、カウンタを増やすために毎フレーム再コンポーズが発生する“デモ用の重さ”を持っています。本番コードで `onCameraMove` に重い処理を置かないでください。
:::

<!-- TODO: 実機で両プロバイダのカウンタを撮影し、上の「要実機確認」を確定させる -->
> 📷 未撮影（実機撮影待ち）: MapLibre でプリセット移動後のカウンタ表示 （予定ファイル: `screenshots/issue-7-camera-events-counter-maplibre.png`）

> 📷 未撮影（実機撮影待ち）: Open Mobile Maps で同じ操作後のカウンタ表示 （予定ファイル: `screenshots/issue-7-camera-events-counter-openmobilemaps.png`）

## スクショ差し込みリスト

- [ ] `screenshots/issue-7-camera-events-maplibre.png` — 画面全体（MapLibre）
- [ ] `screenshots/issue-7-camera-events-openmobilemaps.png` — 同一カメラ位置（Open Mobile Maps）
- [ ] `screenshots/issue-7-preset-animation-shibuya.png` — 渋谷プリセット到達直後（チルト 0 / ベアリング 0）
- [ ] `screenshots/issue-7-fit-bounds.png` — Bounds フィット後（4駅が収まる画角）
- [ ] `screenshots/issue-7-tilt-bearing.png` — チルト +60° / ベアリング +45°（疑似表現の見え方、両プロバイダ分）
- [ ] `screenshots/issue-7-tap-pins.png` — タップ（青）・長押し（赤）で追加したピンと吹き出し
- [ ] `screenshots/issue-7-camera-events-counter-maplibre.png` / `...-openmobilemaps.png` — イベントカウンタの比較

# 実機での記録表（未計測）

条件：実機（Open Mobile Maps はエミュレータでは描画されない）。各行を両プロバイダで実施し、カウンタ（開始／移動／終了）と最終カメラ表示を転記する。

| 操作 | プロバイダ | 開始 | 移動 | 終了 | 最終カメラ表示 | 備考 |
|---|---|---|---|---|---|---|
| プリセット移動（アニメーション 1200ms） | MapLibre | TODO | TODO | TODO | | 二重に数えるか確認 |
| プリセット移動（アニメーション 1200ms） | Open Mobile Maps | TODO | TODO | TODO | | 終了イベントが出るか確認 |
| ユーザーパン（ジェスチャ） | MapLibre | TODO | TODO | TODO | | |
| ユーザーパン（ジェスチャ） | Open Mobile Maps | TODO | TODO | TODO | | 開始イベントが出るか確認 |
| Bounds フィット | MapLibre | TODO | TODO | TODO | | 即時か、余白の見え方 |
| Bounds フィット | Open Mobile Maps | TODO | TODO | TODO | | padding の効き方 |
| チルト +60° | MapLibre | TODO | TODO | TODO | | 本物ピッチの見え方 |
| チルト +60° | Open Mobile Maps | TODO | TODO | TODO | | 擬似表現の見え方 |
| 空きマップをタップ | 両方 | - | - | - | | 青ピンが増えるか |
| 既存ピンをタップ | 両方 | - | - | - | | 新規ピンが増えず吹き出しが出るか（カスケード確認） |
| 空きマップを長押し | 両方 | - | - | - | | 赤ピンが増えるか |

# ハマりどころ

- **`moveCameraTo` は既定で瞬間移動です。** アニメーションさせたい場合は `durationMillis` を正の値で明示します（`null` も瞬間移動扱い）。
- **`fitBounds` にアニメーションの指定はありません。** 両プロバイダとも即時フィットです。共通 API の制約として押さえてください。
- **`padding` の単位感覚がプロバイダで違います。** MapLibre は px そのまま、Open Mobile Maps はビューポート比（上限 0.4）へ変換します。同じ数値で余白が揃うとは限りません。
- **`cameraPosition` は「要求値」ではなく「実際に適用された値」です**（既定 `optimisticCameraUpdate = false`）。`moveCameraTo` 直後に読んでも古い値が返ってくることがあります。ただし、まだコントローラが接続されていない間は要求値が保持され、接続時にその位置へ移動します。
- **カメライベントの回数はプロバイダ依存です。** 特に `onCameraMoveStart` / `onCameraMoveEnd` は発火元そのものが違います。回数を前提にしたロジックは実機で確かめてから書いてください。
- **チルトの上限は画面側で抑えています。** この画面は `0〜60` に `coerceIn` しています。ライブラリ側でも最大 60° の定数（`MAX_TILT_DEGREES`、負チルト時の換算）があります。
- **ベアリングは 0〜360 にラップしましょう。** `(current.bearing + 45.0).mod(360.0)` のように正規化しないと、画面表示もプロバイダへの受け渡しも想定外の値になります。
- **この画面は `CatalogScreen` に登録済みです**（デモ ID: `camera-events`）。カタログ一覧から開けます。
- **Open Mobile Maps のスクショは実機で撮る必要があります。** Mac のエミュレータでは OpenGL ES 3.2 の要件で真っ白になります。

# 動作確認

```bash
ANDROID_HOME=/Users/saitoujou/Library/Android/sdk ./gradlew :app:assembleDebug
# BUILD SUCCESSFUL
```

- 追加したファイル：`app/src/main/java/com/example/mapconductorprc/demos/CameraEventsScreen.kt`、本記事ドラフト
- 編集していないファイル：`CatalogScreen.kt`、`MainActivity.kt`、`HelloMapScreen.kt`
- 追加した依存：なし（既存の `core` / `compose` / `for-maplibre` / `for-openmobilemaps` のみ）

# まとめ

- カメラ操作は `moveCameraTo(cameraPosition, durationMillis)` と `fitBounds(bounds, padding)` の2系統で、**アニメーションの有無は `durationMillis` の正負ではなく「0 か正か」**で決まります。`fitBounds` にアニメーション指定はありません。
- 現在のカメラは `state.cameraPosition`（Compose の状態）を読むだけで追随できます。ただし値は「実際に適用されたカメラ」で、要求値が即座に入るわけではありません。
- チルトは MapLibre が本物のピッチ、Open Mobile Maps がビュー回転による擬似表現で、負チルト時は両者とも同じ定数でターゲットをずらす換算を共有しています。`padding` の解釈（px か、ビューポート比か）もプロバイダで違います。
- カメライベント（開始／移動中／終了）は発火元がプロバイダごとに違い、回数も揃いません。本記事のサンプルはカウンタを画面に出してその差を観察できるようにしています。実機での最終確認は記録表に残してあります。

# 参考リンク

- [MapConductor: android-sdk-core（MapViewState.kt, tag 1.3.1）](https://github.com/MapConductor/android-sdk-core/blob/1.3.1/src/main/java/com/mapconductor/core/map/MapViewState.kt)
- [MapConductor: android-sdk-core（MapCameraPositionBase.kt, tag 1.3.1）](https://github.com/MapConductor/android-sdk-core/blob/1.3.1/src/main/java/com/mapconductor/core/map/MapCameraPositionBase.kt)
- [MapConductor: android-for-maplibre（MapLibreMapView.kt, tag 1.3.1）](https://github.com/MapConductor/android-for-maplibre/blob/1.3.1/src/main/java/com/mapconductor/maplibre/MapLibreMapView.kt)
- [MapConductor: android-for-maplibre（MapLibreViewControllerCamera.kt, tag 1.3.1）](https://github.com/MapConductor/android-for-maplibre/blob/1.3.1/src/main/java/com/mapconductor/maplibre/MapLibreViewControllerCamera.kt)
- [MapConductor: android-for-maplibre（MapCameraPosition.kt, tag 1.3.1）](https://github.com/MapConductor/android-for-maplibre/blob/1.3.1/src/main/java/com/mapconductor/maplibre/MapCameraPosition.kt)
- [MapConductor: android-for-openmobilemaps（OpenMobileMapsMapView.kt, tag 1.3.1）](https://github.com/MapConductor/android-for-openmobilemaps/blob/1.3.1/src/main/java/com/mapconductor/openmobilemaps/OpenMobileMapsMapView.kt)
- [MapConductor: android-for-openmobilemaps（OpenMobileMapsTiltEmulation.kt, tag 1.3.1）](https://github.com/MapConductor/android-for-openmobilemaps/blob/1.3.1/src/main/java/com/mapconductor/openmobilemaps/OpenMobileMapsTiltEmulation.kt)
