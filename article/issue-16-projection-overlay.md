<!--
タイトル: 【Android】MapConductor で画面中央の緯度経度をリアルタイム表示する ― toScreenOffset / fromScreenOffsetSync の投影オーバーレイ
タグ: Android, Kotlin, JetpackCompose, MapLibre, MapConductor
-->

# はじめに

地図アプリでは「画面の中央に照準（クロスヘア）を固定して、その直下の緯度経度を表示する」「特定のマーカーの画面座標に合わせて Compose のバッジを追従させる」といった、**地図座標と画面座標の相互変換（投影）**が必要になる場面がよくあります。

MapConductor 1.3.1 にはそのための投影 API が用意されています。ただし置き場所が少し分かりにくく、**`MapViewState` の直下には無く、`MapViewHolderInterface` 経由で呼ぶ形**になっています。本記事では、1.3.1 の AAR（`core` / `for-maplibre` / `for-openmobilemaps`）を実際に覗いて確認した API の所在とプロバイダ間の差を整理したうえで、画面中央のクロスヘア直下の緯度経度をリアルタイム表示し、「ここにピンを打つ」ボタンでその地点にマーカーを追加し、さらに追従対象マーカーに Compose バッジを追従させるデモ画面 `ProjectionOverlayScreen.kt` を実装しました。

<!-- スクリーンショット: 代表カットは screenshots/demo-projection-overlay.png（ヘッドレスエミュレータ）。Open Mobile Maps と未撮影カットは実機撮影待ち。 -->
![投影オーバーレイ画面全体（MapLibre、クロスヘア中央・緯度経度表示・エミュレータ撮影）](screenshots/demo-projection-overlay.png)

> このスクリーンショットはヘッドレスエミュレータ（MapLibre）で撮影しました。Open Mobile Maps 版と未撮影カットは OpenGL ES 3.2 対応の実機で撮影してください。

完成コード: https://github.com/saitojo1106/mapconductor-prc
画面本体: `app/src/main/java/com/example/mapconductorprc/demos/ProjectionOverlayScreen.kt`

:::note info
このドラフトの時点で、実機でのスクショとバッジ位置の実測は未取得です。「AAR とソースで確認できたこと」「コンパイルとユニットテストで確認できたこと」と「実機で確かめること」を分けて書いています。
:::

# 結論：いまの実装で言えること

| 項目 | 内容 |
|---|---|
| 投影 API の有無 | **あり**。ただし `MapViewStateInterface` 直下ではなく、`state.getMapViewHolder()` が返す `MapViewHolderInterface` 上にある |
| 緯度経度→画面座標 | `holder.toScreenOffset(position): Offset?`（同期） |
| 画面座標→緯度経度 | `holder.fromScreenOffsetSync(offset): GeoPoint?`（同期）と `suspend fun holder.fromScreenOffset(offset): GeoPoint?`（1.3.1 では既定実装が同期版へ委譲） |
| MapLibre 実装 | `Projection.toScreenLocation()` / `fromScreenLocation()` へのラッパー。`ScreenProjectionSync` capability の宣言は無い（`Unknown`） |
| Open Mobile Maps 実装 | `camera.screenPosFromCoord()` / `coordFromScreenPosition()` ＋ surface/inner 変換。capability は `Supported` と宣言済み |
| クロスヘアの緯度経度 | コンテナ中央の `Offset` を `fromScreenOffsetSync` に渡して同期取得。カメラが動くたびに再コンポーズされ、リアルタイムに更新される |
| バッジ追従 | 追従対象マーカー（初期は東京駅の固定マーカー、ピンを打つと最後のピン）について `toScreenOffset` を呼び、その画面座標に `Modifier.offset` でバッジを配置 |
| フォールバック | Holder が取れるまでは core の純数学 `WebMercatorScreenProjection` で代替（ベアリング対応、チルトとパディングは無視） |
| プロバイダ切替 | MapLibre / Open Mobile Maps を切り替え、カメラを引き継ぐ。投影結果も新しい Holder で再計算される |
| 実機での最終確認 | バッジの位置精度（特に OMM の座標系）は TODO。代表スクショは撮影済み（ヘッドレスエミュレータ） |

# 調査結果：投影 API はどこにあるか

## `MapViewState` には直下の変換メソッドが無い

まず `MapViewStateInterface`（`core` モジュール）の公開面を確認しました。カメラ操作の `moveCameraTo` / `fitBounds` はありますが、`toScreenOffset` / `fromScreenOffset` に相当するメソッドは**ありません**。`MapViewScope`（Compose の地図コンテンツ用スコープ）にも変換 API は無く、オーバーレイ収集用のコレクタしか公開されていません。

変換 API があるのは `MapViewHolderInterface` です。1.3.1 のメタデータと実装を AAR で確認したシグネチャは次の通りです。

```kotlin
interface MapViewHolderInterface<ActualMapView, ActualMap> {
    val mapView: ActualMapView
    val map: ActualMap

    fun toScreenOffset(position: GeoPointInterface): Offset?
    suspend fun fromScreenOffset(offset: Offset): GeoPoint?
    fun fromScreenOffsetSync(offset: Offset): GeoPoint?
}
```

補足として分かった点がいくつかあります。

- 戻り値はすべて `Offset?` / `GeoPoint?` の nullable です。「変換できない」ケースが型に表れています。
- `fromScreenOffsetSync` のインターフェース既定実装は `null` を返します。つまり新しいプロバイダ実装がオーバーライドし忘れると、静かに `null` になります。
- `suspend` 版の既定実装は同期版を呼ぶだけなので、1.3.1 の両プロバイダでは実質同じ経路です。Compose のコンポジション中からそのまま呼べる同期版を使うのが素直です。
- `MapViewStateInterface` から Holder を取る accessor はプロパティではなく **関数 `getMapViewHolder()`** です。Kotlin で `state.mapViewHolder` と書くとコンパイルエラー（`Unresolved reference 'mapViewHolder'`）になります。本デモで実際に踏みました。

## プロバイダごとの実装と差

| 観点 | MapLibre | Open Mobile Maps |
|---|---|---|
| 変換の実体 | SDK の `Projection.toScreenLocation(LatLng)` / `fromScreenLocation(PointF)` をラップ | `MapInterface.camera.screenPosFromCoord(Coord)` / `coordFromScreenPosition(Vec2F)` をラップ |
| 座標系の調整 | SDK の戻り値をそのまま `Offset` 化 | inner 座標と Surface 座標の変換（`fromInnerToSurface` / `fromSurfaceToInner`）を通す。ここで `MapView.getLeft()` / `getTop()` が加算される |
| 例外時の扱い | `runCatching` なし。地図が未準備のタイミングで例外になる余地があるため、呼び出し側でガード推奨 | 変換部が `runCatching` で包まれ、失敗時は `null` |
| `ScreenProjectionSync` capability | **宣言なし（`Unknown`）** | `Supported` と宣言済み（`OpenMobileMapsCapabilities.declare`） |
| 内部の利用 | `MapViewBase` が InfoBubble の配置などに `toScreenOffset` を使用 | 同様 |

ここで注意したいのが capability の扱いです。core の `ScreenProjectionRequirement.check` は、「既知の未対応（`isKnownUnsupported`）のときだけ `false` を返す」実装で、`Unknown`（未宣言）は通過します。実際、MapLibre は宣言が無いのに Holder の変換は実装されています。**「宣言が無いから使えない」と判断すると本末転倒**なので、本デモでは capability を表示専用に回し、実際の可否は Holder の戻り値（`null` か否か）で判定しています。

## 純数学のフォールバック：`WebMercatorScreenProjection`

地図がまだ準備できていない間や、単体で計算したい場合のために、core には `WebMercatorScreenProjection` という純数学の投影オブジェクトも公開されています。

```kotlin
WebMercatorScreenProjection.toScreenOffset(position, camera, widthPx, heightPx): Offset?
WebMercatorScreenProjection.fromScreenOffset(offset, camera, widthPx, heightPx): GeoPoint?
```

中身（バイトコードで確認）を要約すると、タイル 256px 換算の Web Mercator で「カメラ中心からの差分」を計算し、ベアリング（回転）だけ回転行列で補正する作りです。特徴は次の通りです。

- `widthPx` / `heightPx` が 0 以下なら `null`。
- **チルト（傾き）は無視**します（`getTilt` を参照していない）。傾けた状態では誤差が出ます。
- パディングも考慮しません。地図側のパディングでカメラ中心が画面中央からずれている場合、そのずれは反映されません。
- 画面中央を逆変換すると定義上カメラの `position` そのものになります。つまりフォールバックは「中央の緯度経度」には効かず、主にバッジ側の座標推定や、Holder 準備前の仮表示に使えます。

## その他の紛らわしい名前

調査の途中で同名の別物がいくつか混ざっていたので、切り分けを残しておきます。

| 名前 | 実体 | 画面座標変換か |
|---|---|---|
| `MapViewHolderInterface.toScreenOffset` / `fromScreenOffset(Sync)` | 画面ピクセル座標 ⇔ 緯度経度 | **はい（本命）** |
| `WebMercatorScreenProjection` | カメラとサイズから純数学で画面座標 ⇔ 緯度経度 | はい（近似、フォールバック向き） |
| `ProjectionInterface`（`WebMercator` / `WGS84`） | 世界座標系の投影・逆投影 | いいえ（Hex セル等の内部計算用） |
| `MapProjection` enum（`Mercator` / `Globe`） | 地図の投影方式の種別 | いいえ |
| `buildVisibleRegion(holder, ...)` | Holder から可視範囲を組み立てるユーティリティ | 間接的に Holder を利用 |

# 実装：クロスヘアとリアルタイム取得

デモ画面は、既存デモと同じ「両プロバイダの `MapViewState` を `remember` し、`if` で表示を切り替える」構成です。地図コンテンツ（マーカー群）はプロバイダ共通の `mapContent` として一度だけ書き、オーバーレイ UI は地図の上に重ねる `Box` で構成します。

肝になるのは3点です。

## 1. コンテナサイズから中央の `Offset` を作る

クロスヘアは画面（地図コンテナ）の中央に固定するので、中央のピクセル座標は `onSizeChanged` で取得したコンテナサイズの半分です。

```kotlin
var containerSizePx by remember { mutableStateOf(IntSize.Zero) }

Box(modifier = Modifier.fillMaxSize().onSizeChanged { containerSizePx = it }) {
    // ... 地図・オーバーレイ ...
}

val centreOffset = if (containerSizePx.width > 0 && containerSizePx.height > 0) {
    Offset(containerSizePx.width / 2f, containerSizePx.height / 2f)
} else {
    null
}
```

サイズが判明する前の `0` の間は変換せず、表示側でも「取得不可」として扱います。

## 2. カメラ状態を読むことで再コンポーズに乗せる

投影は同期 API なので、コンポジション中に直接呼べます。再計算のトリガーとして重要なのが、`cameraPosition` が Compose の `MutableState` 裏付けである点です。コンポジションで `activeState.cameraPosition` を読むと、カメラが動くたびに再コンポーズされ、その場で投影も再計算されます。

```kotlin
val camera = activeState.cameraPosition          // MutableState なので読むだけで追従する
val holder = activeState.getMapViewHolder()      // nullable: 地図準備前は null

val centreFromHolder = centreOffset?.let { offset ->
    try {
        holder?.fromScreenOffsetSync(offset)
    } catch (e: Exception) {
        null
    }
}
val centrePoint = centreFromHolder
    ?: centreOffset?.let { offset ->
        WebMercatorScreenProjection.fromScreenOffset(
            offset = offset,
            camera = camera,
            widthPx = containerSizePx.width.toFloat(),
            heightPx = containerSizePx.height.toFloat(),
        )
    }
```

`try/catch` で包んであるのは、MapLibre 実装に `runCatching` が無く、未準備のタイミングで例外になり得るためです（前述）。OMM 側は失敗時に `null` を返すので、ガードは無害に効きます。

なお「カメラ中心 ＝ 画面中央の緯度経度」とは限らない点も、この形にしておく理由です。地図のパディングでカメラの抽点位置がずれたり、チルトが入ったりすると、画面中央の緯度経度は `camera.position` からずれます。デモでは参考としてカメラ中心との距離（m）も表示し、ずれがあれば確認できるようにしています。

## 3. Holder が「いつ準備できるか」を Compose に知らせる

`getMapViewHolder()` は `MutableState` ではありません。地図の非同期な準備が終わって Holder が現れても、Compose はそれを検知できません。そこで本デモでは、Holder が現れるまでフレームを待ってから手動の tick（`projectionTick`）を上げ、その tick をコンポジションで読むことで再計算を起こす形にしています。あわせて `onCameraMoveEnd` でも tick を上げています。

```kotlin
LaunchedEffect(useOpenMobileMaps) {
    val targetState = if (useOpenMobileMaps) openMobileMapsState else mapLibreState
    while (targetState.getMapViewHolder() == null) {
        withFrameNanos { }
    }
    projectionTick += 1
}
```

ライブラリ内部でも、`MapViewBase` が InfoBubble やマーカーアニメーション層の配置に `toScreenOffset` を使っており、配置フェーズで同期変換するのが想定された使い方のようです。まずはこの形で十分に動きます。

# 実装：ピンを打つとバッジが追従する

画面中央のクロスヘアは `Canvas` で描画します。ポインタインプットを持たせていないので、地図のドラッグやピンチを奪いません。

「ここにピンを打つ」ボタンは、その時点で計算済みの `centrePoint` を新しい `MarkerState` として追加するだけです。追従対象（バッジが追いかけるマーカー）は「最後に打ったピン」があればそれを、無ければ初期表示用の固定マーカー（東京駅、オレンジ色）を指すようにしています。

バッジの配置は、追従対象の画面座標を計算し、その位置へ `Modifier.offset` で寄せます。バッジ自身のサイズを測って水平中央に寄せるのが地味な要点です。

```kotlin
val trackedFromHolder = try {
    holder?.toScreenOffset(trackedPoint)
} catch (e: Exception) {
    null
}
val trackedOffset = trackedFromHolder
    ?: WebMercatorScreenProjection.toScreenOffset(
        position = trackedPoint,
        camera = camera,
        widthPx = containerSizePx.width.toFloat(),
        heightPx = containerSizePx.height.toFloat(),
    )

if (trackedOnScreen) {
    val badgeOffset = checkNotNull(trackedOffset)
    Box(
        modifier = Modifier
            .fillMaxSize()
            .offset {
                IntOffset(
                    x = (badgeOffset.x - badgeSizePx.width / 2f).roundToInt(),
                    y = (badgeOffset.y - badgeSizePx.height - 8.dp.roundToPx()).roundToInt(),
                )
            },
    ) {
        Surface(
            shape = RoundedCornerShape(50),
            color = Color(0xFFFF6D00),
            modifier = Modifier.onSizeChanged { badgeSizePx = it },
        ) {
            Text("追従中: $trackedLabel", modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp))
        }
    }
}
```

画面座標がコンテナ外になる場合はバッジを描かず、パネル側に「画面外」と表示します。マーカーを画面外へパンしたときに、変な位置にバッジが張り付く事故を防ぐためです。

# プロバイダ切り替えとカメラ引き継ぎ

既存デモと同じパターンです。切り替え時に、表示元プロバイダの `cameraPosition` を切り替え先へ `moveCameraTo` します。投影の Holder はプロバイダごとに別物ですが、`getMapViewHolder()` をアクティブな State から取り直すので、切替後も同じコードで変換し続けられます。

```kotlin
LaunchedEffect(useOpenMobileMaps) {
    if (useOpenMobileMaps) {
        openMobileMapsState.moveCameraTo(mapLibreState.cameraPosition)
    } else {
        mapLibreState.moveCameraTo(openMobileMapsState.cameraPosition)
    }
}
```

上部パネルには、プロバイダ名に加えて `ScreenProjectionSync` の capability 状態も表示します。MapLibre では `Unknown（未宣言）`、Open Mobile Maps では `Supported（宣言あり）` と出ますが、変換自体は両方で動作する（はず）ことが、このデモの検証ポイントになります。

# スクショ・録画の差し込みリスト


- [x] `screenshots/demo-projection-overlay.png` — MapLibre、クロスヘア中央と緯度経度表示（エミュレータ撮影済み）
- [ ] `screenshots/issue-16-projection-openmobilemaps.png` — Open Mobile Maps、同上
- [ ] `screenshots/issue-16-projection-badge.png` — ピンを打った直後、バッジがピンに追従している状態
- [ ] `screenshots/issue-16-projection-offscreen.png` — 追従対象が画面外に出て「画面外」と表示される状態
- [ ] `screenshots/issue-16-projection-same-camera.png` — プロバイダ切替直後の同一カメラ比較
- [ ] `screenshots/issue-16-projection.mp4` — 地図をパンして中央座標が変わる＋ピン打つ画面録画

<!-- TODO: 実機で撮影し、screenshots/ へ置いてから URL を raw.githubusercontent.com 形式に差し替える -->

# ハマりどころ

- **変換 API は `MapViewState` 直下には無い。** `state` からは `getMapViewHolder()` 経由で Holder を取り、そこで `toScreenOffset` / `fromScreenOffsetSync` を呼びます。`MapViewScope` にも変換 API はありませんでした。
- **`getMapViewHolder()` はプロパティではなく関数です。** `state.mapViewHolder` と書くとコンパイルエラーになります（本デモで実際に踏みました）。
- **Holder は地図準備前は `null` です。** しかも `MutableState` ではないため、準備完了で自動的に再コンポーズされません。本デモでは「Holder が現れるまで待って tick を上げる」対策を入れています。
- **capability の宣言有無と変換の可否は一致しません。** MapLibre は `ScreenProjectionSync` 未宣言（`Unknown`）ですが変換は実装されています。可否判定は宣言ではなく戻り値でするのが安全です。
- **MapLibre 実装には例外ガードがありません。** 未準備のタイミングでは例外になり得るため、呼び出し側で `try/catch` して `null` に寄せるのが無難です。OMM 実装は失敗時に `null` を返します。
- **純数学フォールバックはチルトとパディングを無視します。** ベアリングには対応していますが、傾けた状態やパディングでカメラ中心がずれた状態では Holder 経由の結果とずれます。あくまで準備前の仮表示・推定用として扱ってください。
- **座標の原点と単位はピクセルです。** `Offset` は地図コンテナ左上原点のピクセル座標として扱い、Compose 側は `onSizeChanged` のピクセルサイズと揃えてください。OMM 実装は内部で `getLeft()` / `getTop()` を加算する変換を通すため、コンテナ内で地図ビューがオフセットされている配置では実機での位置ずれ確認が必要です（本デモでは地図ビューを `fillMaxSize` で全面に置く前提です）。
- **画面中央 ≠ カメラ中心になり得ます。** パディングやチルトがあると、画面中央の緯度経度は `camera.position` からずれます。「中央の緯度経度はカメラの座標を読めばいい」と決めつけず、投影 API で取るのが確実です。
- **この画面は `CatalogScreen` に登録済みです**（デモ ID: `projection-overlay`）。カタログ一覧から開けます。
- **同名のヘルパー関数を画面ファイル間で再定義すると衝突します。** 同一パッケージの別デモに `distanceMeters` があるため、本デモのヘルパーは `distanceMetersBetween` と名付けて回避しました。

# 動作確認

```bash
ANDROID_HOME=/Users/saitoujou/Library/Android/sdk ./gradlew :app:assembleDebug
# BUILD SUCCESSFUL

ANDROID_HOME=/Users/saitoujou/Library/Android/sdk ./gradlew :app:testDebugUnitTest --tests "com.example.mapconductorprc.demos.ProjectionOverlayTest"
# BUILD SUCCESSFUL（4 tests passed）
```

- 追加したファイル：`ProjectionOverlayScreen.kt`、`ProjectionOverlayTest.kt`、本記事ドラフト
- 追加した依存：なし（既存の MapConductor BOM 1.3.1 の `core` / `compose` / 両プロバイダ実装のみ）
- 編集していないファイル：`MainActivity.kt`、`CatalogScreen.kt`、`HelloMapScreen.kt`
- ユニットテストで確認したこと：緯度経度の整形（小数5桁・null のプレースホルダ）、2点間距離の基本性質（同一地点で 0、往復で対称、東京駅–神田駅で約 1.2km）
- 未確認（TODO）：実機でのクロスヘア追従とバッジ位置の精度（MapLibre / Open Mobile Maps 両方）、OMM の `getLeft()/getTop()` を含む座標変換のズレ、チルト・ベアリング時の挙動、スクショ・画面録画

# まとめ

- MapConductor 1.3.1 の画面座標⇔緯度経度変換は `MapViewHolderInterface.toScreenOffset` / `fromScreenOffsetSync`（と `suspend` 版）で提供されます。`MapViewState` 直下には無く、`getMapViewHolder()` 経由で取ります。
- 変換は同期 API なので、Compose のコンポジション中で `cameraPosition` を読みながら呼ぶことで、カメラ移動に追従するオーバーレイが素直に作れます。ライブラリ内部の InfoBubble 配置も同じ考え方です。
- プロバイダ差は「capability の宣言」より「戻り値の `null` 判定」で吸収するのが安全です。MapLibre は未宣言でも実装あり、OMM は宣言ありで失敗時は `null` を返します。
- Holder が取れるまでの間は `WebMercatorScreenProjection` の純数学版が使えますが、チルトとパディングを無視する点には注意が必要です。
- クロスヘア中央の緯度経度表示、中央へのピン打ち、特定マーカーへのバッジ追従はいずれも、コンテナサイズの取得と Holder 経由の同期変換だけで実装できました。

# 参考リンク

- [MapConductor（GitHub）](https://github.com/MapConductor)
- [MapConductor 日本語ドキュメント](https://mapconductor.com/ja/get-started/)
- [MapLibre Native](https://github.com/maplibre/maplibre-native)
- [Open Mobile Maps](https://github.com/openmobilemaps/maps-core)
