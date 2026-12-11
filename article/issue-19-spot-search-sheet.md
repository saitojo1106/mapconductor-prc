<!--
タイトル: 【Android】MapConductor でつくる店舗・スポット検索 UI ― BottomSheet × カードカルーセル × 地図マーカーの双方向連動
タグ: Android, Kotlin, JetpackCompose, MapLibre, MapConductor
-->

# はじめに

「地図で探す」UI を作るとき、いちばん悩むのが**地図とリストのどちらが主役か**という問題です。マーカーをタップしたら下のリストがその項目までスクロールし、リストのカードをタップしたら地図がその地点へ寄って吹き出しが出る。この双方向の連動があるだけで、アプリの体験は一気に「地図アプリらしく」なります。

本記事では、MapConductor 1.3.1 と Material3 の `BottomSheetScaffold` を使って、東京周辺のカフェ・公園・美術館・駅 12 件を検索できるデモ画面 `SpotSearchSheetScreen.kt` を実装した記録をまとめます。ポイントは見た目よりも**状態の持ち方**です。地図側とリスト側で別々の「選択中」を持たず、1 つの状態を両方が参照する設計にすると、双方向連動は「イベントを流す」だけの素直な実装になります。

<!-- スクリーンショット: 代表カットは screenshots/demo-spot-search-sheet.png（ヘッドレスエミュレータ）。Open Mobile Maps と未撮影カットは実機撮影待ち。 -->
![スポット検索画面全体（MapLibre、カード選択中で吹き出し表示・エミュレータ撮影）](screenshots/demo-spot-search-sheet.png)

> このスクリーンショットはヘッドレスエミュレータ（MapLibre）で撮影しました。Open Mobile Maps 版と未撮影カットは OpenGL ES 3.2 対応の実機で撮影してください。

完成コード: https://github.com/saitojo1106/mapconductor-prc
画面本体: `app/src/main/java/com/example/mapconductorprc/demos/SpotSearchSheetScreen.kt`
テスト: `app/src/test/java/com/example/mapconductorprc/demos/SpotSearchSheetTest.kt`

:::note info
代表スクリーンショットはヘッドレスエミュレータで撮影済みです（実機のシート操作カットは未撮影）。ビルドとユニットテスト（`./gradlew :app:testDebugUnitTest :app:assembleDebug`）は通っていますが、実機でのタップ挙動の実測は未取得です。「コードで確認できたこと」と「実機で確かめたいこと」を分けて書いています。
:::

# 作ったもの

| 項目 | 内容 |
|---|---|
| 画面 | 全画面の地図＋下部ボトムシート（`BottomSheetScaffold`、peek 292dp） |
| データ | 東京周辺 12 スポット。カフェ4・公園3・美術館3・駅2 |
| 検索 | キーワード入力（店名・説明・タグの部分一致、大文字小文字無視）＋ カテゴリ `FilterChip` |
| リスト | `LazyRow` の横スクロールカードカルーセル。選択中カードは色が変わる |
| カード→地図 | カメラをアニメーション移動（650ms）し、`InfoBubble` を表示 |
| マーカー→リスト | フィルタを調整して該当カードが必ず現れるようにし、`animateScrollToItem` で自動スクロール＋シートを展開 |
| SDK 切替 | MapLibre ↔ Open Mobile Maps。切替時にカメラ位置を引き継ぎ |
| テスト | フィルタ・可視化調整・インデックス解決・コントローラの 16 ケース |

# 全体設計：状態は 1 か所に集める

地図とリストの双方向連動でやりがちな失敗は、`selectedMarker` と `selectedCard` のように**両側に選択状態を持ってしまう**ことです。すると「マーカーをタップしたのにカードは未選択」「フィルタで消えたのに吹き出しが残る」といった不整合が必ず出ます。

そこで、この画面では次の 3 つだけを状態として持ちます。

```kotlin
internal class SpotSearchController(private val spots: List<Spot>) {
    var category by mutableStateOf<SpotCategory?>(null)   // カテゴリフィルタ
        private set
    var query by mutableStateOf("")                       // 検索キーワード
        private set
    var selectedId by mutableStateOf<String?>(null)       // 選択中スポット
        private set

    val visibleSpots: List<Spot>
        get() = filterSpots(spots, category, query)

    val selectedSpot: Spot?
        get() = selectedId?.let { id -> spots.firstOrNull { it.id == id } }
}
```

`visibleSpots` と `selectedSpot` は**導出値**で、保持しません。Compose の `mutableStateOf` を class のプロパティに置いているので、どれかを書き換えれば `visibleSpots` を読んでいる Composables（地図のマーカー列・シートのカード列・件数表示）が一斉に再評価されます。地図とリストは同じ `visibleSpots` を見ているため、片方だけ更新されて食い違うことが原理的に起きません。

# フィルタリングは純粋関数に切り出す

検索ロジックは Composable から追い出して、テスト可能な純粋関数にします。

```kotlin
internal fun filterSpots(
    spots: List<Spot>,
    category: SpotCategory?,
    query: String,
): List<Spot> {
    val keyword = query.trim()
    return spots.filter { spot ->
        (category == null || spot.category == category) &&
            (keyword.isEmpty() || spot.matchesQuery(keyword))
    }
}

private fun Spot.matchesQuery(query: String): Boolean =
    name.contains(query, ignoreCase = true) ||
        description.contains(query, ignoreCase = true) ||
        tags.any { it.contains(query, ignoreCase = true) }
```

カテゴリは AND、キーワードは「名前・説明・タグのどれかに含む」の OR です。`trim()` をここで掛けておくと、`"   "` のような空白だけの入力が「全件ヒット」として扱われ、UI 側で空文字判定を書かずに済みます。

## マーカータップ時の「カテゴリ絞り込み」をどう解釈するか

要件には「マーカータップ → 該当カードへ自動スクロール＆カテゴリ絞り込み」とあります。ここは素直に「タップしたら必ずそのカテゴリに絞る」と実装すると、**すでにそのスポットが見えている場合でも一覧が勝手に狭くなり、カードが 1 枚に減る**という体験になります。マーカーは地図上で自由にタップできるので、これはかなり唐突です。

そこで「**そのスポットがカード一覧に現れるようにフィルタを寄せる**」という意味に解釈しました。

```kotlin
internal fun ensureSpotVisible(
    spots: List<Spot>,
    category: SpotCategory?,
    query: String,
    spotId: String,
): SpotFilterSelection {
    val spot = spots.firstOrNull { it.id == spotId }
        ?: return SpotFilterSelection(category, query)
    // すでに見えているならフィルタは触らない
    if (filterSpots(listOf(spot), category, query).isNotEmpty()) {
        return SpotFilterSelection(category, query)
    }
    // カテゴリで弾かれていればそのカテゴリへ寄せる
    val nextCategory = if (category != null && category != spot.category) spot.category else category
    // キーワードで弾かれていればキーワードを消す
    val nextQuery = if (filterSpots(listOf(spot), nextCategory, query).isEmpty()) "" else query
    return SpotFilterSelection(nextCategory, query = nextQuery)
}
```

- すでに表示されている → フィルタはそのまま（スクロールだけ）
- 別カテゴリで絞っている → そのスポットのカテゴリへ切り替え
- キーワードで消えている → キーワードをクリア

「勝手に絞る」のではなく「見えるように合わせる」ので、ユーザーの操作意図を壊さずにカードへ辿り着けます。テストでは「変更しない」「カテゴリを合わせる」「キーワードを消す」「未知 ID では何もしない」の 4 パターンを固定しています。

# BottomSheet × カルーセルの実装ポイント

## シートは `BottomSheetScaffold` の peek で常時見せる

地図を全画面に置きつつ下部にカード列を常時見せたいので、`ModalBottomSheet` ではなく `BottomSheetScaffold` を使います。モーダルと違い、シートが出ていても地図のパン／ズームができるのが利点です。

```kotlin
val sheetState = rememberStandardBottomSheetState(
    initialValue = SheetValue.PartiallyExpanded,
    skipHiddenState = true,
)
val scaffoldState = rememberBottomSheetScaffoldState(bottomSheetState = sheetState)

BottomSheetScaffold(
    scaffoldState = scaffoldState,
    sheetPeekHeight = 292.dp,
    sheetContent = { /* 検索欄 + チップ + LazyRow + 詳細 */ },
) {
    Box(Modifier.fillMaxSize()) { /* 地図 + 上部の切替バー */ }
}
```

`skipHiddenState = true` にしておくと、下スワイプで完全に消える状態を挟まず「縮む ⇔ 広がる」の 2 状態で落ち着きます。`sheetPeekHeight` は検索欄＋チップ＋カード 1 行が見える高さ（292dp）にしました。`sheetContent` の高さはカード列＋詳細パネル（`heightIn(min = 132.dp)`）で確保しているので、上にドラッグすると選択中スポットの詳細が現れます。

## マーカータップ → カードへスクロール（タイミングが本題）

`LazyRow` の自動スクロールは `LazyListState.animateScrollToItem(index)` ですが、**フィルタ変更とスクロールを同じフレームでやるとインデックスがずれます**。フィルタを書き換えた直後の `visibleSpots` はまだ古い構成のまま Compose に反映されていない可能性があるためです。

そこで「スクロールしたいスポット ID」を状態に積み、一覧が更新された後の `LaunchedEffect` で解決します。

```kotlin
var pendingScrollId by remember { mutableStateOf<String?>(null) }

fun onMarkerTap(spotId: String) {
    controller.selectFromMap(spotId)   // フィルタ調整 + 選択
    pendingScrollId = spotId           // スクロール予約
}

LaunchedEffect(controller.category, controller.query, pendingScrollId) {
    val id = pendingScrollId ?: return@LaunchedEffect
    val index = indexOfSpot(controller.visibleSpots, id)
    if (index >= 0) {
        sheetState.expand()                    // まずシートを開く
        cardListState.animateScrollToItem(index)
        pendingScrollId = null
    }
}
```

`pendingScrollId` をキーに入れているので、フィルタが変わって `visibleSpots` が再構成された次のフレームで必ず 1 回だけ実行されます。見つからなければ（`index < 0`）何もせず予約を残すので、非同期に一覧が追いついても破綻しません。

`sheetState.expand()` を `animateScrollToItem` の前に置いているのは、シートが縮んでいるとカード列が画面外にあり、スクロールしても見えないためです。

## カードタップ → カメラ移動 + 吹き出し

カード側はシンプルです。選択を書き換えて、カメラをアニメーション移動します。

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

internal fun focusZoom(currentZoom: Double): Double =
    if (currentZoom >= SPOT_FOCUS_ZOOM) currentZoom else SPOT_FOCUS_ZOOM
```

`focusZoom()` は「寄っていればそのズームを尊重し、引いていれば 15.5 まで寄せる」だけの関数です。ユーザーが 18 倍まで拡大して眺めているときにカードを押してズームが戻ると不快なので、**ズームインのみ行い、ズームアウトはしない**ようにしました。

吹き出しは `MapViewScope` の中、マーカーを合成したあとに置きます。

```kotlin
val markers: Map<String, MarkerState> = remember { /* 12 件を id 引きで作る */ }

val mapContent: @Composable MapViewScope.() -> Unit = {
    visibleSpots.forEach { spot -> markers[spot.id]?.let { Marker(it) } }

    val marker = selectedSpot
        ?.takeIf { spot -> visibleSpots.any { it.id == spot.id } }
        ?.let { spot -> markers[spot.id] }
    if (selectedSpot != null && marker != null) {
        InfoBubble(
            marker = marker,
            bubbleColor = MaterialTheme.colorScheme.surface,
            borderColor = selectedSpot.category.color,
            borderWidth = 2.dp,
            cornerRadius = 14.dp,
        ) { /* カテゴリ・★・説明 */ }
    }
}
```

`MarkerState` をフィルタごとに作り直さず、**12 件を `remember` で 1 回だけ生成して id 引きする**のがポイントです。`Marker` コンポーザブルに渡すのは「現在表示中のものだけ」なので、フィルタで消えたマーカーは地図から消えますが、状態オブジェクト自体は生き続けます。マーカーの `onClick` は初回生成時のクロージャが残るため、その中から最新の状態を触れるよう、コントローラ（`remember` した同一インスタンス）と状態（`mutableStateOf`）だけを参照するようにしています。

なお、`InfoBubble` はマーカーをアンカーにするため、**フィルタで選択中スポットが外れたら吹き出しも出す対象から外す**必要があります。これは

```kotlin
LaunchedEffect(controller.category, controller.query) {
    controller.clearSelectionIfHidden()
}
```

で、フィルタ変更時に選択を落として整合させています。地図の空白タップでも `controller.clearSelection()` で閉じます。

# MapLibre ↔ Open Mobile Maps の切り替え

2 つの `MapViewState` を `remember` し、表示する `MapView` だけを差し替えます。切替時は相手側のカメラを引き継ぎます。

```kotlin
val mapLibreState = rememberMapLibreMapViewState(INITIAL_CAMERA, MapLibreDesign.OsmBrightJa)
val openMobileMapsState = rememberOpenMobileMapsMapViewState(INITIAL_CAMERA, OpenMobileMapsDesign.OpenStreetMapJapan)
val activeState: MapViewStateInterface<*> =
    if (useOpenMobileMaps) openMobileMapsState else mapLibreState

LaunchedEffect(useOpenMobileMaps) {
    if (useOpenMobileMaps) {
        openMobileMapsState.moveCameraTo(mapLibreState.cameraPosition)
    } else {
        mapLibreState.moveCameraTo(openMobileMapsState.cameraPosition)
    }
}
```

カードタップの `focusSpot()` は `activeState` 経由で移動するので、プロバイダを切り替えても同じコードで動きます。`mapContent` はプロバイダ非依存の `MapViewScope` 拡張ラムダなので、`Marker` も `InfoBubble` もそのまま両方に渡せます。

# テストで固定したこと

`SpotSearchSheetTest.kt` は 16 ケース。UI を持たない純粋関数とコントローラだけを対象にしています。

| ケース | 検証内容 |
|---|---|
| データ | 12 件・ID 重複なし・4 カテゴリが揃う |
| フィルタ | カテゴリ単独、キーワードの名前／説明／タグ一致、trim、大文字小文字無視 |
| 複合 | カテゴリ AND キーワード |
| 可視化調整 | 見えていれば不変／カテゴリを合わせる／キーワードを消す／未知 ID は不変 |
| インデックス | 見つかれば位置、なければ -1 |
| 集計 | カテゴリ件数の合計が全件と一致 |
| ズーム | 引いていれば寄る、寄っていれば変えない |
| コントローラ | マーカータップ相当でフィルタが変わり新しいインデックスを返す／フィルタで隠れた選択は消える／見えていれば残る |

たとえば可視化調整のテストはこうです。

```kotlin
@Test
fun ensureSpotVisibleSwitchesCategoryWhenFilteredOut() {
    val selection = ensureSpotVisible(spots, SpotCategory.CAFE, "", "museum-a")

    assertEquals(SpotFilterSelection(SpotCategory.MUSEUM, ""), selection)
    assertEquals(
        listOf("museum-a"),
        filterSpots(spots, selection.category, selection.query).map { it.id },
    )
}

@Test
fun ensureSpotVisibleClearsQueryWhenKeywordHidesSpot() {
    val selection = ensureSpotVisible(spots, null, "銀座", "museum-a")

    assertEquals(SpotFilterSelection(null, ""), selection)
    // カテゴリ未指定なら他も見える。ここで保証するのは「必ず含まれる」こと
    assertTrue(filterSpots(spots, selection.category, selection.query).any { it.id == "museum-a" })
}
```

最後の 1 行は実装当初「そのスポットだけになる」と誤解して書いて落とした箇所です。`ensureSpotVisible` の責務は**一覧に含めること**であり、一覧を 1 件に絞ることではありません。テストが設計の誤解を炙り出してくれました。

# ハマりどころと設計メモ

- **`BottomSheetScaffold` は `ExperimentalMaterial3Api`**。`@OptIn(ExperimentalMaterial3Api::class)` が必要です。Material3 1.4.0 で確認しています。
- **`LazyRow` の中に `LazyRow` を入れない**。チップ行とカード行は別々の `LazyRow` を縦に並べています（横スクロール同士のネストはしない）。
- **カードの高さを揃える**。説明文は `maxLines = 2` + `Ellipsis` にして、カード幅 232dp 固定・内容の行数差でカルーセルの高さが揺れないようにしています。
- **選択の解除はフィルタ側で一元化**。`LaunchedEffect(category, query)` で `clearSelectionIfHidden()` を呼ぶだけ。地図・リスト双方に解除処理を書くと漏れます。
- **`remember` したマーカーのコールバックは古いクロージャ**。`onClick` から最新の状態を読みたいときは、状態オブジェクト（`mutableStateOf` / コントローラ）を参照する形にしておけば、クロージャが古くても現在値が取れます。
- **エミュレータでは Open Mobile Maps が真っ白**（OpenGL ES 3.2 必須）。動作確認は実機で行ってください。MapLibre はエミュレータでも表示できます。

# 動作確認とスクリーンショット状況

ビルドとテストは次のコマンドで確認済みです。

```sh
ANDROID_HOME=$HOME/Library/Android/sdk ./gradlew :app:testDebugUnitTest :app:assembleDebug
```

実機で撮る予定のスクリーンショット（未取得）:

- [ ] `screenshots/issue-19-spot-search-sheet-maplibre.png` — 画面全体（MapLibre）。シートが peek 状態で検索欄・チップ・カード列が見える
- [ ] `screenshots/issue-19-spot-search-sheet-selected.png` — カード選択後にカメラが寄り、吹き出しが出ている状態
- [ ] `screenshots/issue-19-spot-search-sheet-marker-tap.png` — マーカータップでカードが該当位置までスクロールした状態
- [ ] `screenshots/issue-19-spot-search-sheet-search.png` — キーワード「銀座」で絞った状態（件数表示の変化）
- [ ] `screenshots/issue-19-spot-search-sheet-expanded.png` — シートを上にドラッグして詳細パネルが見えている状態
- [ ] `screenshots/issue-19-spot-search-sheet-openmobilemaps.png` — Open Mobile Maps に切り替え、同じカメラ位置が引き継がれていること

実機で確かめたいこと:

- マーカータップ時の `expand()` → `animateScrollToItem` の順で、シートの開くアニメーションとスクロールがカクつかないか
- MapLibre と Open Mobile Maps で `InfoBubble` の位置（マーカー直上）がずれないか
- キーボード表示中にシートが持ち上がり、カード列が隠れないか

# まとめ

- 双方向連動は「状態を 1 か所に集め、両側が同じ導出値を読む」だけで素直に書ける
- マーカータップ時のフィルタ調整は「絞る」ではなく「見えるように寄せる」純粋関数にしてテストで固定する
- フィルタ変更を伴う自動スクロールは、ID を予約して一覧更新後の `LaunchedEffect` で解決する
- `BottomSheetScaffold` × `LazyRow` は地図を操作可能なままカード列を常時見せられる
- MapConductor は `MapViewScope` 拡張ラムダがプロバイダ非依存なので、カメラ引き継ぎだけで 2 SDK を行き来できる

地図とリストの連動は「どちらかを正にすればよい」と分かってしまえば、あとは UI の細部だけです。ぜひ自分のアプリのスポット検索に置き換えて試してみてください。
