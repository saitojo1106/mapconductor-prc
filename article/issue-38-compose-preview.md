<!--
タイトル: 【Android】@Preview で地図が落ちるのをやめる ― LocalInspectionMode で作る MapConductor プレビュー安全ラッパー
タグ: Android, Kotlin, JetpackCompose, MapLibre, MapConductor
-->

# はじめに

Android Studio の `@Preview` は、Composable のレイアウトをビルドせずに確認できる強力な仕組みです。ところが地図画面では、プレビューを開いた瞬間にレンダリングが失敗したり、真っ白なまま固まったり、最悪の場合はプレビュー全体がクラッシュします。

原因は Compose 側ではなく、地図 SDK のネイティブ描画側にあります。MapLibre や Open Mobile Maps の MapView は OpenGL のサーフェスとネイティブライブラリを前提にしていて、`@Preview` が動く layoutlib の環境にはその前提がありません。Google Maps も API キーと Google Play services の初期化を要求します。

この記事では、MapConductor 1.3.1 のデモリポジトリに `PreviewSafeMapContainer` を追加し、**`LocalInspectionMode.current` が true のときはネイティブ MapView を composition しない**プレビュー専用のプレースホルダを実装した記録をまとめます。

![Preview Safe Map 画面（エミュレータ撮影）](screenshots/demo-preview-safe-map.png)

> このスクリーンショットはヘッドレスエミュレータ（MapLibre）で撮影しました。`@Preview` の実画面と Open Mobile Maps 版は実機・Android Studio で確認してください。

- 画面本体: `app/src/main/java/com/example/mapconductorprc/demos/PreviewSafeMapScreen.kt`
- ロジックテスト: `app/src/test/java/com/example/mapconductorprc/demos/PreviewSafeMapLogicTest.kt`
- リポジトリ: https://github.com/saitojo1106/mapconductor-prc
- 実行コマンド: `./gradlew :app:testDebugUnitTest :app:assembleDebug`

:::note info
この記事の「ビルド・テスト結果」はこのリポジトリでの実測です。一方、Android Studio 上でプレビュー画像を目視確認する作業と、実機での地図表示・操作は未取得です。記事では「コードとテストで確定したこと」と「プレビュー／実機で確認したいこと」を分けて書きます。
:::

# なぜ `@Preview` で地図が落ちるのか

`@Preview` は APK を端末にインストールして動かしているわけではありません。Android Studio が layoutlib 上で Compose を実行し、静的な描画結果を作ります。この違いが地図にとって致命的です。

| 地図 SDK が期待するもの | `@Preview` の実行環境 |
|---|---|
| OpenGL / OpenGL ES のコンテキスト | 無い。`SurfaceView` / `TextureView` の本物の描画は動かない |
| ネイティブ `.so` のロードと ABI 一致 | 端末の ABI ではなく layoutlib 側。ロードできないことがある |
| 地図タイルのネットワーク取得 | プレビューでは通信やキャッシュが保証されない |
| Activity / Lifecycle / 権限 | `@Preview` には本物の Activity ライフサイクルが無い |
| Google Play services と API キー | プレビュー環境には無い |

MapLibre の `MapLibreMapView` は `AndroidView` の奥で GL サーフェスを作り、Open Mobile Maps は OpenGL ES 3.2 を要求します。つまり **Composable を composition した時点で** ネイティブ初期化が走ります。`Modifier.size(0.dp)` や `alpha = 0f` で隠しても、composition されてしまえば同じです。

だから必要なのは「見た目を隠す」ことではなく、**ネイティブ MapView を composition そのものから外す**ことです。

# `LocalInspectionMode` で分岐する

Compose には、いまが inspection（プレビューやツール）用の実行かどうかを示す `LocalInspectionMode` があります。

```kotlin
val inspectionMode = LocalInspectionMode.current // @Preview では true
```

この値が true のときだけプレースホルダを描き、false のときだけネイティブ MapView を組み立てます。分岐をラッパー 1 箇所に閉じ込めるのがポイントです。

```kotlin
@Composable
fun PreviewSafeMapContainer(
    modifier: Modifier = Modifier,
    inspectionMode: Boolean = LocalInspectionMode.current,
    forcePreview: Boolean = false,
    markers: List<PreviewMapMarker> = PREVIEW_MAP_MARKERS,
    camera: MapCameraPosition = PREVIEW_CAMERA,
    nativeContent: @Composable () -> Unit,
) {
    val previewActive = isPreviewSafeMode(inspectionMode, forcePreview)
    Box(modifier = modifier) {
        if (previewActive) {
            PreviewMapPlaceholder(
                modifier = Modifier.fillMaxSize(),
                markers = markers,
                camera = camera,
            )
        } else {
            // ここで初めてネイティブ MapView の composable を呼ぶ
            nativeContent()
        }
    }
}

internal fun isPreviewSafeMode(inspectionMode: Boolean, forcePreview: Boolean): Boolean =
    inspectionMode || forcePreview
```

呼び出し側はこうなります。

```kotlin
PreviewSafeMapContainer(
    modifier = Modifier.fillMaxSize(),
    inspectionMode = inspectionMode,
    forcePreview = forcePreview,
    markers = PREVIEW_MAP_MARKERS,
    camera = PREVIEW_CAMERA,
    nativeContent = {
        NativePreviewMap(
            modifier = Modifier.fillMaxSize(),
            markers = PREVIEW_MAP_MARKERS,
            camera = PREVIEW_CAMERA,
        )
    },
)
```

`nativeContent` はラムダなので、呼ばれない限り中の Composable は composition されません。`MapLibreMapView` も `rememberMapLibreMapViewState` も `NativePreviewMap` の中に閉じています。

## やってはいけない置き方

次のように、状態の生成をラッパーの外に置くと意味がありません。

```kotlin
// NG: Preview でもネイティブ状態の初期化が走る
val state = rememberMapLibreMapViewState(
    cameraPosition = PREVIEW_CAMERA,
    mapDesign = MapLibreDesign.OsmBrightJa,
)

if (!LocalInspectionMode.current) {
    MapLibreMapView(state = state, ...)
}
```

`MapLibreMapView` 自体は呼ばれなくても、`rememberMapLibreMapViewState` がネイティブ側の準備をする実装なら、そこで落ちます。**ネイティブに触るものはすべて分岐の内側へ**、が原則です。

# プレースホルダはグリッド＋マーカー位置だけ描く

プレビュー用の Canvas は、地図タイルを偽装する必要はありません。設計レビューで見たいのは「どの位置に何が乗るか」「ライト／ダークで文字が読めるか」「タブレットで余白が破綻しないか」です。そこで、背景のグリッドとマーカーの位置だけを描きます。

```kotlin
Canvas(modifier = Modifier.fillMaxSize()) {
    drawRect(color = background)

    for (column in 1 until 8) {
        val x = size.width * column / 8
        drawLine(grid, Offset(x, 0f), Offset(x, size.height))
    }
    for (row in 1 until 6) {
        val y = size.height * row / 6
        drawLine(grid, Offset(0f, y), Offset(size.width, y))
    }

    markers.forEach { marker ->
        val point = normalizeToPreview(marker.position, bounds)
        if (!point.insideBounds) return@forEach
        drawCircle(
            color = marker.color,
            radius = 12.dp.toPx(),
            center = Offset(point.xFraction * size.width, point.yFraction * size.height),
        )
    }
}
```

マーカーの色は実画面と同じ `PreviewMapMarker` を使い回します。プレビュー用に別データを作ると、実画面とプレビューでマーカーの数や位置がずれて、レビューの意味が薄れるからです。

# 座標→Canvas の正規化を純粋関数にする

Canvas に描くには、緯度経度を 0.0〜1.0 の相対座標へ変換します。ここを Composable の中に直書きするとテストできないので、純粋関数に切り出しました。

```kotlin
internal data class PreviewBounds(
    val south: Double,
    val west: Double,
    val north: Double,
    val east: Double,
) {
    val latitudeSpan: Double get() = north - south
    val longitudeSpan: Double get() = east - west
}

internal fun previewBoundsFor(
    center: GeoPoint,
    latitudeSpanDegrees: Double,
    longitudeSpanDegrees: Double,
): PreviewBounds {
    val latitudeSpan = latitudeSpanDegrees.coerceIn(MIN_PREVIEW_SPAN_DEGREES, 180.0)
    val longitudeSpan = longitudeSpanDegrees.coerceIn(MIN_PREVIEW_SPAN_DEGREES, 360.0)
    return PreviewBounds(
        south = (center.latitude - latitudeSpan / 2).coerceIn(-90.0, 90.0),
        west = center.longitude - longitudeSpan / 2,
        north = (center.latitude + latitudeSpan / 2).coerceIn(-90.0, 90.0),
        east = center.longitude + longitudeSpan / 2,
    )
}

internal fun normalizeToPreview(
    position: GeoPoint,
    bounds: PreviewBounds,
): PreviewCanvasPoint {
    val x = ((position.longitude - bounds.west) / bounds.longitudeSpan).toFloat()
    // Canvas の y は下方向に増えるので、北を上にするため north から引く
    val y = ((bounds.north - position.latitude) / bounds.latitudeSpan).toFloat()
    return PreviewCanvasPoint(
        xFraction = x,
        yFraction = y,
        insideBounds = x in 0f..1f && y in 0f..1f,
    )
}
```

実際のコードでは、0 除算を避けるために span に `coerceAtLeast(MIN_PREVIEW_SPAN_DEGREES)` を入れています。数式にすると次の 2 行です。

```text
x = (経度 - west) / (east - west)
y = (north - 緯度) / (north - south)
```

`y` は「北が 0、南が 1」になります。Canvas の座標系は下方向が正なので、`north - latitude` の順にするのがポイントです。ここを `latitude - south` にすると上下が反転し、東京駅が皇居の北に表示されるようなズレになります。

# ライト／ダーク／タブレットのプレビューを並べる

`@Preview` を複数用意し、テーマと画面幅を変えます。

```kotlin
@Preview(name = "Light", showBackground = true, locale = "ja")
@Composable
private fun PreviewSafeMapLightPreview() {
    MaterialTheme {
        Surface(modifier = Modifier.fillMaxSize()) {
            PreviewSafeMapScreen(modifier = Modifier.fillMaxSize())
        }
    }
}

@Preview(
    name = "Dark",
    showBackground = true,
    locale = "ja",
    uiMode = Configuration.UI_MODE_NIGHT_YES,
)
@Composable
private fun PreviewSafeMapDarkPreview() {
    MaterialTheme(colorScheme = darkColorScheme()) {
        Surface(modifier = Modifier.fillMaxSize()) {
            PreviewSafeMapScreen(modifier = Modifier.fillMaxSize())
        }
    }
}

@Preview(
    name = "Tablet",
    showBackground = true,
    locale = "ja",
    widthDp = 1280,
    heightDp = 800,
)
@Composable
private fun PreviewSafeMapTabletPreview() {
    MaterialTheme {
        Surface(modifier = Modifier.fillMaxSize()) {
            PreviewSafeMapScreen(modifier = Modifier.fillMaxSize())
        }
    }
}
```

`PreviewSafeMapScreen` の中では `LocalInspectionMode.current` が true になるため、どのプレビューでもネイティブ MapView は通りません。ライト／ダークは色のコントラスト、タブレットは余白と凡例の位置を確認できます。

# 実行時にも「擬似プレビュー」で確認できるようにする

`LocalInspectionMode` は実行時には false です。プレビューでしかプレースホルダを確認できないと、「実機でトグルしたときに本当に MapView が外れるのか」を確かめられません。そこで、実行時用に `forcePreview` トグルを足しました。

```kotlin
var forcePreview by remember { mutableStateOf(false) }
val inspectionMode = LocalInspectionMode.current
val previewActive = isPreviewSafeMode(inspectionMode, forcePreview)

PreviewModeControlBar(
    inspectionMode = inspectionMode,
    forcePreview = forcePreview,
    previewActive = previewActive,
    onForcePreviewChange = { forcePreview = it },
    // ...
)
```

`forcePreview` が ON のときは、実行時でも `nativeContent` を composition しません。コントロールバーには `LocalInspectionMode = false` と `プレースホルダ表示` の両方を出しておくと、「いまどちらの分岐にいるのか」が分かってデバッグしやすくなります。

ただし、これはあくまで検証用のトグルです。本番の機能フラグとして使うものではありません。ユーザーが地図を消せてしまうので、リリースビルドではデバッグメニューに隠すか、デモ画面限定にしてください。

# ユニットテストで正規化を固定する

座標変換は目視だとズレに気づきにくいので、境界値をテストします。今回追加したのは 11 ケースです。

| テスト | 確認していること |
|---|---|
| `previewBoundsFor_centersSpansOnCamera` | 中心と緯度経度 span から bounds を作る |
| `previewBoundsFor_clampsDegenerateSpansToMinimum` | span が 0 や負でも 0 除算しない |
| `previewBoundsFor_clampsLatitudeAtPoles` | 極付近で緯度が ±90 を超えない |
| `normalizeToPreview_centerMapsToHalfOfCanvas` | 中心が (0.5, 0.5) になる |
| `normalizeToPreview_northWestMapsToTopLeft` | 北西が (0, 0) になる |
| `normalizeToPreview_southEastMapsToBottomRight` | 南東が (1, 1) になる |
| `normalizeToPreview_northIsAboveCenter` | 北が上（y < 0.5）になる |
| `normalizeToPreview_flagsPointsOutsideBounds` | 範囲外を `insideBounds = false` で返す |
| `normalizeToPreview_usesMinimumSpanForZeroWidthBounds` | 縮退 bounds でも落ちない |
| `isPreviewSafeMode_activatesForEitherFlag` | 2 つのフラグの OR が正しい |
| `sampleMarkersFitInsidePlaceholderBounds` | サンプルマーカーが全部プレースホルダ内に収まる |

特に最後のテストは、地図データを差し替えたときに「プレビューにマーカーが 1 つも出ない」事故を防ぎます。サンプル座標が bounds の外に出たらテストが落ちるので、`PREVIEW_LATITUDE_SPAN_DEGREES` の調整漏れに気づけます。

実行結果は次のとおりです。

```bash
$ ANDROID_HOME=/Users/saitoujou/Library/Android/sdk \
    ./gradlew :app:testDebugUnitTest :app:assembleDebug

BUILD SUCCESSFUL in 17s
42 actionable tasks: 12 executed, 30 up-to-date
```

ユニットテストは **313 件すべて成功**（うち今回の追加が 11 件）です。`assembleDebug` も成功しています。

# デザインレビュー・テストでどう使うか

プレースホルダ表示は「地図の代わり」ではなく、**地図以外のレイアウトを高速にレビューするための土台**です。向いている用途と向かない用途を分けて考えます。

## 向いている用途

- PR に添付する「マーカー位置と凡例の配置」のスクリーンショット
- ダークテーマでコントロールバーの文字が読めるかの確認
- タブレット幅で凡例が地図の邪魔をしないかの確認
- Compose UI テストの初期画面（ネイティブ初期化なしで高速）
- デザイナーが Android Studio だけで画面構成を確認する

## 向いていない用途

- 実際の地図タイル・スタイルの色味
- パン／ズーム／回転などのジェスチャー
- マーカーのタップ判定や InfoBubble の位置
- OpenGL の描画性能、端末ごとの差異
- 地図 SDK のライフサイクルやメモリ解放

つまり、**プレビューでレイアウトを固め、実機で SDK の挙動を確かめる**という分担になります。`@Preview` が通ったからといって、実機で地図が表示される保証にはなりません。

# このリポジトリでの統合について

Issue の制約で `CatalogScreen.kt`、`MainActivity.kt`、`HelloMapScreen.kt` は編集していません。そのため、現時点では `PreviewSafeMapScreen` はカタログに登録されておらず、`@Preview` と単体テストからのみ確認できます。

カタログへ出す場合は、`CatalogScreen.kt` の `demos` に 1 行追加するだけです。

```kotlin
DemoEntry(
    id = "preview-safe-map",
    title = "Preview Safe Map (Compose Preview)",
    description = "LocalInspectionMode でネイティブ MapView を回避し、Canvas プレースホルダを表示",
    content = { PreviewSafeMapScreen(modifier = Modifier.fillMaxSize()) },
),
```

コンフリクトを避けるため、この追加は別 Issue で行うのが安全です。

# まとめ

- `@Preview` で地図が落ちるのは、ネイティブ GL / 地図 SDK が layoutlib 上に無いため
- `alpha = 0f` や `size(0.dp)` では遅い。**composition 自体を分岐で外す**
- `LocalInspectionMode.current` をラッパーで見て、true なら Canvas プレースホルダを描く
- `rememberMapLibreMapViewState` などのネイティブ準備も分岐の内側に置く
- 座標→Canvas の正規化は純粋関数に切り出し、境界値・範囲外・0 除算をテストする
- ライト／ダーク／タブレットの `@Preview` と、実行時の擬似プレビュートグルを用意する
- プレビューはレイアウトレビュー用。地図タイルやジェスチャーの確認は実機で行う

地図画面は「Compose のレイアウト」と「ネイティブの描画」が混ざる数少ない領域です。境界を 1 つのラッパーに閉じ込めておくと、プレビュー・UI テスト・実機のどこで何を確認するかが明確になります。
