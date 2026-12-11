<!--
タイトル: 【Android】タブレット・折りたたみ対応 ― MapConductor でつくる 600dp ブレークポイントのレスポンシブ 2 ペイン UI
タグ: Android, Kotlin, JetpackCompose, MapLibre, MapConductor
-->

# はじめに

スマホの地図画面は「全画面の地図 + 下部リスト」で成立します。ところがタブレットや折りたたみ端末を広げると、同じ画面が横長になり、下部リストだけでは横幅を持て余します。逆にタブレット向けに左リストを常設すると、スマホでは無駄な余白になります。

本記事では、MapConductor 1.3.1 のデモ画面として `ResponsiveLayoutScreen.kt` を実装した記録をまとめます。画面幅が 600dp 以上のときは「左リスト + 右地図」の 2 ペイン、未満のときは「地図 + 下部リスト」の 1 ペインに自動で切り替わります。あわせて、スマホでも 2 ペインの挙動を確認できる「大画面プレビュー」トグルも付けました。

設計で一番気を使ったのは、**リサイズや回転で MapView を作り直さない**ことです。MapView はネイティブの描画側を持つComposableなので、レイアウト切り替えのたびに再生成されると、カメラ位置だけでなく表示のちらつきや初期化コストを払うことになります。本記事では「状態をどこに置くか」と「MapView の呼び出し場所を動かさないか」でそれを回避する話を中心に書きます。

<!-- スクリーンショット: 代表カットは screenshots/demo-responsive-layout.png（ヘッドレスエミュレータ）。Open Mobile Maps と未撮影カットは実機撮影待ち。 -->
![スマホ幅（1 ペイン、地図＋下部リスト・エミュレータ撮影）](screenshots/demo-responsive-layout.png)

> このスクリーンショットはヘッドレスエミュレータ（MapLibre）で撮影しました。Open Mobile Maps 版と未撮影カットは OpenGL ES 3.2 対応の実機で撮影してください。

<!-- TODO: 実機で撮影して screenshots/ へ置き、URL を差し替えてください。 -->
> 📷 未撮影（実機撮影待ち）: タブレット幅（2 ペイン、左リスト＋右地図） （予定ファイル: `screenshots/issue-36-responsive-two-pane.png`）

<!-- TODO: 実機で撮影して screenshots/ へ置き、URL を差し替えてください。 -->
> 📷 未撮影（実機撮影待ち）: 大画面プレビューを ON にしたスマホ幅 （予定ファイル: `screenshots/issue-36-responsive-force-preview.png`）

完成コード: https://github.com/saitojo1106/mapconductor-prc
画面本体: `app/src/main/java/com/example/mapconductorprc/demos/ResponsiveLayoutScreen.kt`
テスト: `app/src/test/java/com/example/mapconductorprc/demos/ResponsiveLayoutLogicTest.kt`

:::note info
代表スクリーンショットはヘッドレスエミュレータで撮影済みです（タブレット幅と大画面プレビューの実機カットは未撮影）。ビルドとユニットテスト（`./gradlew :app:testDebugUnitTest :app:assembleDebug`、ユニットテスト 302 件すべて成功）は通っていますが、実機タブレット・折りたたみ端末でのリサイズ挙動は未取得です。「コードで確認できたこと」と「実機で確かめたいこと」を分けて書いています。
:::

# 作ったもの

| 項目 | 内容 |
|---|---|
| 画面幅の判定 | `BoxWithConstraints` の `maxWidth`。600dp / 840dp の Material 3 ウィンドウサイズクラス境界 |
| compact（〜599dp） | 1 ペイン。地図の上に下部リスト（最大 280dp）を重ねる |
| medium / expanded（600dp〜） | 2 ペイン。左にリスト（最大 360dp）、右に地図 |
| 大画面プレビュー | トグル ON で実幅が 599dp 以下でも 2 ペイン表示。実幅は常にラベルに併記 |
| リストと地図の連動 | 行タップでカメラ移動 + `InfoBubble`、マーカータップで一覧へ自動スクロール |
| SDK 切替 | MapLibre ↔ Open Mobile Maps。切替時にカメラ位置を引き継ぎ |
| テスト | 境界値・トグル・モード整合の 12 ケース（全テスト 302 件中） |

データとフィルタ／選択状態は、Issue #19 の `SpotSearchSheetScreen.kt` が持つ `SPOT_SEARCH_SPOTS`（12 件）と `SpotSearchController` をそのまま再利用しました。レスポンシブ対応のために地図とリストの連動ロジックを二重に持たないための判断です。

# ブレークポイントは純粋関数に切り出す

画面幅の解釈を Composable の中に直書きすると、境界値のテストが書けず、「599dp と 600dp で本当に切り替わるのか」を実機なしに確かめられません。そこで判定だけを純粋関数に寄せました。

```kotlin
internal const val MEDIUM_BREAKPOINT_DP = 600
internal const val EXPANDED_BREAKPOINT_DP = 840

internal enum class WindowSizeClass(val label: String) {
    COMPACT("compact"),
    MEDIUM("medium"),
    EXPANDED("expanded"),
}

internal enum class ResponsiveLayoutMode(val label: String) {
    ONE_PANE("1 ペイン（縦積み）"),
    TWO_PANE("2 ペイン（左リスト＋右地図）"),
}

internal fun windowSizeClassForWidthDp(widthDp: Int): WindowSizeClass = when {
    widthDp < MEDIUM_BREAKPOINT_DP -> WindowSizeClass.COMPACT
    widthDp < EXPANDED_BREAKPOINT_DP -> WindowSizeClass.MEDIUM
    else -> WindowSizeClass.EXPANDED
}
```

境界は Material 3 のウィンドウサイズクラスに揃えています（compact は 600dp 未満、medium は 600dp 以上 840dp 未満、expanded は 840dp 以上）。ライブラリの `WindowSizeClass` を取り込む判断もできましたが、ここでは「境界値の数値」だけを共有し、判定は自前の純粋関数に閉じました。後からライブラリ側へ寄せたくなっても、差し替えるのはこの関数の内側だけです。

## 大画面プレビューは「幅の下限を引き上げる」だけ

スマホで 2 ペインを確認するには、幅の判定を偽装できれば十分です。ただし実幅の表示まで偽装すると「いま何が起きているのか」分からなくなるので、実幅は常にラベルに残し、判定に使う幅だけを引き上げます。

```kotlin
internal fun effectiveWidthDp(actualWidthDp: Int, forceLargePreview: Boolean): Int =
    if (forceLargePreview) maxOf(actualWidthDp, MEDIUM_BREAKPOINT_DP) else actualWidthDp

internal fun responsiveWindowSizeClass(
    widthDp: Int,
    forceLargePreview: Boolean,
): WindowSizeClass =
    windowSizeClassForWidthDp(effectiveWidthDp(widthDp, forceLargePreview))

internal fun layoutModeForWidth(
    widthDp: Int,
    forceLargePreview: Boolean,
): ResponsiveLayoutMode =
    if (responsiveWindowSizeClass(widthDp, forceLargePreview) == WindowSizeClass.COMPACT) {
        ResponsiveLayoutMode.ONE_PANE
    } else {
        ResponsiveLayoutMode.TWO_PANE
    }
```

ポイントは 3 つです。

- トグル OFF のときは実幅そのまま。タブレットでは自動で 2 ペインになります
- トグル ON でも、実幅が 600dp 以上なら実幅をそのまま使います（切り詰めません）。1280dp のタブレットで ON にしても expanded のままです
- 2 ペインの条件は「compact でないこと」。medium と expanded でレイアウトを分けていないので、条件は 1 行で済みます

コントロールバーには `実幅 360dp / compact / 1 ペイン（縦積み）` のように実幅と判定結果を併記しています。プレビュー中は `medium` の表示になるので、「偽装中」であることもラベルから分かります。

# 2 ペイン設計：リストは兄弟要素として重ねる

画面本体は、判定結果を受けてレイアウトを組み立てます。

```kotlin
BoxWithConstraints(modifier = modifier.fillMaxSize()) {
    val actualWidthDp = maxWidth.value.roundToInt()
    val sizeClass = responsiveWindowSizeClass(actualWidthDp, forceLargePreview)
    val mode = layoutModeForWidth(actualWidthDp, forceLargePreview)
    val twoPane = mode == ResponsiveLayoutMode.TWO_PANE
    val listPaneWidth = minOf(LIST_PANE_WIDTH, maxWidth * TWO_PANE_LIST_FRACTION)
    val listPaneHeight = minOf(LIST_PANE_HEIGHT, maxHeight * STACKED_LIST_FRACTION)
    val mapModifier = Modifier
        .fillMaxSize()
        .then(
            if (twoPane) {
                Modifier.padding(start = listPaneWidth)
            } else {
                Modifier.padding(bottom = listPaneHeight)
            },
        )

    Box(modifier = Modifier.fillMaxSize()) {
        // MapView は常に同じ場所で組み立てる
        if (useOpenMobileMaps) {
            OpenMobileMapsMapView(modifier = mapModifier, /* ... */)
        } else {
            MapLibreMapView(modifier = mapModifier, /* ... */)
        }

        ResponsiveSpotListPane(
            /* ... */
            modifier = if (twoPane) {
                Modifier.align(Alignment.CenterStart).width(listPaneWidth).fillMaxHeight()
            } else {
                Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(listPaneHeight)
            },
        )
        // コントロールバーは右上に重ねる
    }
}
```

レイアウトの見た目は「左リスト + 右地図」「上部地図 + 下部リスト」ですが、実装は `Row` / `Column` の分岐ではなく、**全画面の `Box` にリストペインを重ねる**形にしています。地図側は `padding` で表示領域をずらすだけです。

リストのサイズには上限の割合も付けています。

- 2 ペイン時: 左リストは最大 360dp、ただし画面幅の 45% まで
- 1 ペイン時: 下部リストは最大 280dp、ただし画面高さの 45% まで

この上限がないと、強制プレビューを ON にした幅 360dp のスマホでは「左リスト 360dp + 地図 0dp」になってしまいます。45% の上限で、プレビューでも地図側が潰れずに見えるようになります。実機のタブレット（600dp 以上）では 360dp の上限が効いて、リストが広がりすぎません。

# リサイズ時の MapView 再生成を避ける工夫

本記事の中心です。狙いは「画面サイズが変わっても、MapView の Composable 自体は同じ場所に居座り続ける」ことです。そのために 3 つの工夫をしています。

## 1. 状態は `BoxWithConstraints` の外で作る

```kotlin
val mapLibreState = rememberMapLibreMapViewState(
    cameraPosition = INITIAL_CAMERA,
    mapDesign = MapLibreDesign.OsmBrightJa,
)
val openMobileMapsState = rememberOpenMobileMapsMapViewState(
    cameraPosition = INITIAL_CAMERA,
    mapDesign = OpenMobileMapsDesign.OpenStreetMapJapan,
)
val controller = remember { SpotSearchController(SPOT_SEARCH_SPOTS) }
val listState = rememberLazyListState()
```

プロバイダの `MapViewState`、コントローラ、マーカー群、リストのスクロール状態はすべてサイズ判定の外側で `remember` しています。`BoxWithConstraints` の内側でモードによって作ったり消したりしないので、1 ペインと 2 ペインを往復しても、カメラ位置・選択中のスポット・フィルタ・スクロール位置は保持されます。

## 2. MapView の呼び出し場所を固定し、`Modifier` だけ変える

`if (twoPane) Row { ListPane(); MapView() } else Column { MapView(); ListPane() }` のように分岐すると、MapView はツリー上の親が変わるため、組み立て直し（AndroidView の再生成）が起きやすくなります。

この画面では MapView を常に同じ `Box` の 1 番目の子として呼び、変わるのは `Modifier.padding(start = ...)` / `Modifier.padding(bottom = ...)` だけです。サイズが変わったときの扱いは「AndroidView のリサイズ」であって、再生成ではありません。リストペインも同じ呼び出し場所のまま、`align` とサイズの `Modifier` だけが変わります。

:::note warning
これはコード構造からの設計判断であり、「再生成されていないこと」を実機で計測したわけではありません。折りたたみ端末の開閉やマルチウィンドウのリサイズで、マーカーやカメラがどう振る舞うかは実機で確かめる必要があります。少なくとも、状態オブジェクトが作り直されないことまではユニットテストとコードで担保しています。
:::

## 3. プロバイダ切替だけはカメラを引き継ぐ

MapLibre と Open Mobile Maps は別の Composable なので、プロバイダ切替ではどうしても MapView が差し替わります。ここは既存の画面と同じく、`LaunchedEffect` で相手側へカメラ位置を移してから差し替えます。

```kotlin
LaunchedEffect(useOpenMobileMaps) {
    if (useOpenMobileMaps) {
        openMobileMapsState.moveCameraTo(mapLibreState.cameraPosition)
    } else {
        mapLibreState.moveCameraTo(openMobileMapsState.cameraPosition)
    }
}
```

「リサイズでは再生成しない」「プロバイダ切替では引き継ぐ」という切り分けです。

| イベント | MapView | カメラ位置 | 選択・フィルタ・スクロール |
|---|---|---|---|
| 回転・リサイズ・折りたたみ開閉 | 作り直さない（padding のみ変化） | そのまま | そのまま |
| 大画面プレビューの ON / OFF | 作り直さない | そのまま | そのまま |
| MapLibre ↔ Open Mobile Maps | 差し替わる | 相手側へ引き継ぎ | そのまま（コントローラは共通） |

# リストと地図の連動

連動の核は Issue #19 のコントローラです（状態の集約先は 1 か所、という設計はあちらの記事に詳しいので、ここではレスポンシブ側の差分だけ書きます）。

## リストの行タップ → カメラ移動

```kotlin
fun focusSpot(spot: Spot) {
    controller.select(spot.id)
    activeState.moveCameraTo(
        MapCameraPosition(
            position = spot.position,
            zoom = focusZoom(activeState.cameraPosition.zoom),
        ),
        durationMillis = 650L,
    )
}
```

`activeState` は表示中のプロバイダを指すので、どちらの SDK でも同じコードで動きます。`focusZoom` は Issue #19 のもので、「すでに寄っていればズームを尊重し、引いていれば 15.5 まで寄せる」だけの純粋関数です。

## マーカータップ → リストへスクロール

```kotlin
fun onMarkerTap(spotId: String) {
    controller.selectFromMap(spotId)   // フィルタ調整 + 選択
    pendingScrollId = spotId           // スクロール予約
}

LaunchedEffect(controller.category, controller.query, pendingScrollId) {
    val id = pendingScrollId ?: return@LaunchedEffect
    val index = indexOfSpot(controller.visibleSpots, id)
    if (index >= 0) {
        listState.animateScrollToItem(index)
        pendingScrollId = null
    }
}
```

Issue #19 のボトムシート版と違うのは、シートの展開が不要な点だけです。一覧が常に画面上に見えている（下部または左側）ので、スクロールするだけで済みます。フィルタ変更の反映後にインデックスを解決する「予約してから解決する」方式はそのまま使っています。

フィルタで選択中のスポットが消えたら吹き出しも消えるよう、`clearSelectionIfHidden()` を `LaunchedEffect` から呼ぶ点も Issue #19 と同じです。

# テストで固定したこと

`ResponsiveLayoutLogicTest.kt` は 12 ケース。UI を持たない純粋関数だけを対象にしています。実行結果は `BUILD SUCCESSFUL`、ユニットテスト全体は 302 件すべて成功（うち本ファイルは 12 件）です。

| ケース | 検証内容 |
|---|---|
| compact | 0 / 360 / 599dp は compact |
| medium 境界 | 600dp が medium の開始（境界込み）、839dp も medium |
| expanded 境界 | 840dp が expanded の開始、1280dp も expanded |
| 負の幅 | compact として扱い、1 ペインになる |
| 実効幅（OFF） | 実幅そのまま |
| 実効幅（ON） | 360dp → 600dp へ引き上げ、800 / 1280dp は切り詰めない |
| トグル切替 | 360dp で OFF は 1 ペイン、ON は 2 ペインかつ medium |
| 2 ペイン境界 | 599dp は false、600dp から true |
| expanded + トグル | expanded と 2 ペインを維持する |
| モード整合 | 10 幅 × トグル 2 値で `layoutModeForWidth` と `isTwoPaneLayout` が一致 |
| 定数 | 600 / 840 とラベル文字列 |
| データ共有 | 12 件・ID 一意・4 カテゴリ（Issue #19 との共有データ） |

特に「実効幅（ON）で広い側を切り詰めない」と「10 幅 × 2 値の整合」は、トグル実装でやりがちな「ON のとき常に 600dp 固定に潰れる」「モード判定と 2 ペイン判定が食い違う」への保険です。

# 実測したもの／していないもの

## 実測したもの

- `./gradlew :app:testDebugUnitTest :app:assembleDebug` の成功（ユニットテスト 302 件中失敗・エラー・スキップ 0 件、本変更のテスト 12 件を含む）
- 対象テスト単体（`--tests "...ResponsiveLayoutLogicTest"`）の成功
- 判定ロジックの境界値（599 / 600 / 840dp、トグル ON / OFF）

## 実測していないもの

- 実機タブレット・折りたたみ端末での表示、開閉やマルチウィンドウのリサイズ時の挙動
- 大画面プレビュー ON 時のスマホでの見た目（スクリーンショットはプレースホルダ）
- 折りたたみ端末のヒンジ位置（ポスチャー）を考慮したレイアウト。本実装は画面幅だけを見ています
- `BoxWithConstraints` の追加の測定コスト。サイズ依存の分岐はこの画面の中だけに閉じているので、影響範囲は限定的です

# まとめ

- 画面幅の判定は純粋関数に切り出し、600dp / 840dp の境界をユニットテストで固定しました
- 2 ペインは `Row` の分岐ではなく「同じ `Box` にリストを重ね、地図側を `padding` でずらす」形にしました
- `MapViewState`・コントローラ・マーカー・スクロール状態をサイズ判定の外に置くことで、回転やリサイズで状態を作り直しません
- 大画面プレビューは「判定に使う幅の下限を引き上げる」だけの仕組みで、実幅は常にラベルに併記します
- プロバイダ切替のときだけ MapView が差し替わるので、カメラ引き継ぎの `LaunchedEffect` を入れています

ファイル一覧:

- 画面本体: `app/src/main/java/com/example/mapconductorprc/demos/ResponsiveLayoutScreen.kt`
- テスト: `app/src/test/java/com/example/mapconductorprc/demos/ResponsiveLayoutLogicTest.kt`
- 再利用したデータとコントローラ: `app/src/main/java/com/example/mapconductorprc/demos/SpotSearchSheetScreen.kt`（Issue #19）
