<!--
タイトル: 【Android】MapConductor を ViewModel + StateFlow（UDF/MVI）で設計する ― MapViewState を ViewModel に入れない理由
タグ: Android, Kotlin, JetpackCompose, ViewModel, StateFlow, UDF, MapConductor
-->

# はじめに

MapConductor のデモ画面はこれまで、`remember { mutableStateOf(...) }` と `rememberMapLibreMapViewState()` を Composable の中に置く「画面完結型」で書いてきました。単体のデモとしては十分ですが、実務の地図画面では次の問題が出ます。

- フィルタや選択状態を画面の外（テスト・別画面）から検証できない
- カメラ移動の要求が UI のあちこちに散らばり、「誰が・いつ・どこへ動かしたか」が追えない
- 画面回転で `remember` が作り直され、選択中スポットやフィルタが消える
- プロバイダ切替（MapLibre / Open Mobile Maps）のたびに、カメラ引き継ぎのコードが画面に重なる

この記事では、ViewModel から地図の UI 状態を `StateFlow` で公開し、カメラ移動のようなワンショットイベントを `SharedFlow` で画面（＝`MapViewState`）へ橋渡しする、単方向データフロー（UDF / MVI）の実践デモを紹介します。核となる判断は1つです。

> **`MapViewState` を ViewModel に入れない。** VM は「状態」と「意図（Effect）」だけを持ち、実際のカメラ操作は画面側のブリッジが行う。

完成コード:

- 画面: `app/src/main/java/com/example/mapconductorprc/demos/UdfArchitectureScreen.kt`
- ViewModel: `app/src/main/java/com/example/mapconductorprc/demos/UdfMapViewModel.kt`
- ユニットテスト: `app/src/test/java/com/example/mapconductorprc/demos/UdfMapViewModelTest.kt`

<!-- スクリーンショット: 代表カットは screenshots/demo-udf-architecture.png（ヘッドレスエミュレータ）。Open Mobile Maps と未撮影カットは実機撮影待ち。 -->
![スポット一覧と選択中マーカー、フィルタチップを備えた UDF デモ画面（エミュレータ撮影）](screenshots/demo-udf-architecture.png)

> このスクリーンショットはヘッドレスエミュレータ（MapLibre）で撮影しました。Open Mobile Maps 版と未撮影カットは OpenGL ES 3.2 対応の実機で撮影してください。

> 📷 未撮影（実機撮影待ち）: プロバイダ切替後（Open Mobile Maps）の画面 （予定ファイル: `screenshots/issue-27-udf-provider.png`）

> 📷 未撮影（実機撮影待ち）: 画面回転後も選択・フィルタ・カメラログが残る様子 （予定ファイル: `screenshots/issue-27-udf-rotation.png`）

:::note info
このドラフトの時点で、`ANDROID_HOME=... ./gradlew :app:testDebugUnitTest :app:assembleDebug` は成功しています（新規12ケースを含む全188テスト通過）。スクリーンショットはプレースホルダで、実機撮影は未取得です。また制約により `CatalogScreen.kt` / `MainActivity.kt` には接続していないため、動作確認時は `UdfArchitectureScreen()` を一時的にエントリへ追加してください。
:::

# 先に結論

- **状態は `StateFlow<UiState>`、一回きりの指示は `SharedFlow<UiEffect>`** に分ける。カメラ移動を `UiState` に混ぜると、回転のたびに再実行されてしまう
- **`MapViewState` は画面（Composable）が持ち、ViewModel は持たない。** `MapViewState` は `AndroidView` と密結合で回転により作り直される一方、VM は回転を生き延びる。寿命の違うものを一緒にすると、古い参照・リーク・テスト不能の三重苦になる
- **VM は現在のカメラ位置を知らないのが正しい。** 「ここへ寄ってください」という意図だけを `MoveCamera` として渡し、現在のズームを見て最終調整するのはブリッジ側の仕事
- **回転耐性は VM が担保する。** 選択・フィルタ・プロバイダ種別・カメラログは `UiState` に残り、作り直された `MapViewState` は初期カメラから始まるので、必要なら `Effect` で再橋渡しする

# アーキテクチャ図

```mermaid
flowchart LR
    subgraph VM["ViewModel: UdfMapViewModel"]
        S["UiState<br/>StateFlow"]
        E["UiEffect<br/>SharedFlow (replay=0)"]
    end
    subgraph Screen["UdfArchitectureScreen (Composable)"]
        B["Effect ブリッジ<br/>LaunchedEffect + rememberUpdatedState"]
        M["rememberMapLibreMapViewState /<br/>rememberOpenMobileMapsMapViewState"]
    end
    S -->|"collectAsStateWithLifecycle"| Screen
    Screen -->|"Intents: onSpotSelected /<br/>onMarkerClicked / onCameraIdle ..." | VM
    VM -->|"MoveCamera / FitBounds / ShowMessage"| E
    E --> B
    B --> M
```

流れを言葉で書くと次のとおりです。

1. ユーザー操作はすべて **Intent**（`onSpotSelected`、`onMarkerClicked`、`onCategorySelected` など）として VM へ上がる
2. VM は `UiState` を更新し、必要なら `UiEffect` を発火する
3. 画面は `UiState` を購読してマーカー・チップ・一覧を描画する（下向き）
4. `UiEffect` は画面側のブリッジ（`LaunchedEffect` の収集ループ）が受け取り、`MapViewState.moveCameraTo()` / `fitBounds()` に変換する
5. カメラが止まったら `onCameraIdle()` で VM へ通知し、ログとして `UiState` に積む（上向き）

:::note warn
ステップ4のブリッジがこの設計の肝です。`MapViewState` を VM が直接操作しない代わりに、画面が「VM の意図を地図の操作に翻訳する」専任の翻訳者になります。
:::

# なぜ MapViewState を ViewModel に入れないか

「VM がカメラも持てば楽なのでは？」という誘惑に抗う理由は、寿命と型の二つです。

## 1. ライフサイクルが正反対

| | ViewModel | MapViewState |
|---|---|---|
| 画面回転 | **生き延びる** | `remember` なので**作り直される** |
| 所有者 | `ViewModelStore`（Activity / NavBackStack） | Composable のコンポジション |
| 中身 | 純粋な Kotlin の状態 | `AndroidView` / ネイティブ MapView への参照 |

VM に回転前の `MapViewState` を保持させると、破棄済みの `AndroidView` への参照が残り続けます。逆に「回転のたびに VM から新しい `MapViewState` を作り直す」設計にすると、VM が Compose の `remember` の仕事まで肩代わりすることになり、結局画面側にもう一つの状態管理が生まれます。

## 2. プロバイダごとに型が違う

MapConductor の `MapLibreMapViewState` と `OpenMobileMapsMapViewState` は別クラスです。VM が具体型を持つと、プロバイダ切替のたびに VM まで書き換えることになります。VM が `MapProvider`（種別だけ）を持ち、具体的な `MapViewState` の選択とカメラ引き継ぎを画面が担う方が、関心の分離がきれいです。

## 3. カメラは「表示中の瞬間」であって、ビジネス状態ではない

選択中スポット、フィルタ、検索クエリは「アプリの状態」ですが、今まさに画面中央にある座標は「ビュー状態」です。後者はドラッグ中も毎フレーム変わるため、`StateFlow` に載せると無駄な再コンポーズと保存設計の悩みを招きます。本デモではカメラ停止（`onCameraMoveEnd`）の結果だけを要約して VM へ上げ、ログとして残しています。

## 4. テストが Compose なしで書ける

VM が `MapViewState` を持たなければ、ユニットテストは JVM 上で完結します。`MoveCamera` が発火したかを `SharedFlow` で観測するだけで、「スポットを選んだらカメラ移動を要求した」まで検証できます。逆に `MapViewState` を持つ VM は、テストのためにモックオブジェクトの山が必要になります。

# UiState の設計

```kotlin
internal data class UdfUiState(
    val spots: List<UdfSpot> = UDF_SPOTS,
    val category: UdfSpotCategory? = null,
    val query: String = "",
    val selectedSpotId: String? = null,
    val provider: MapProvider = MapProvider.MAPLIBRE,
    val cameraLog: List<String> = emptyList(),
) {
    // 保存するのではなく毎回導出する。フィルタと一覧の不整合が起きない。
    val visibleSpots: List<UdfSpot>
        get() = filterUdfSpots(spots, category, query)

    val selectedSpot: UdfSpot?
        get() = selectedSpotId?.let { id -> spots.firstOrNull { it.id == id } }
}
```

ポイントは3つです。

- **保持するのは入力だけ。** `visibleSpots` は保存せず導出します。「フィルタを変えたのに一覧が古いまま」という不整合が構造的に起きません
- **選択は ID で持つ。** `UdfSpot` オブジェクトそのものではなく `selectedSpotId: String?` を保持し、表示時に解決します。スポット一覧が差し替わっても選択が壊れません
- **VM は MapConductor / Compose の型を持たない。** 座標は独自の `UdfLatLng`、範囲は `UdfBounds` で表し、`GeoPoint` / `GeoRectBounds` への変換は画面側で行います。カテゴリの色も画面側の拡張関数に閉じています

フィルタ変更時に選択中スポットが見えなくなったら選択も解除する、という小さな整合ルールも VM に集約しています（`clearedSelectionIfHidden()`）。

# UiEffect の設計 ― なぜ SharedFlow か、なぜ Channel ではないか

```kotlin
internal sealed interface UdfUiEffect {
    data class MoveCamera(
        val position: UdfLatLng,
        val zoom: Double,
        val durationMillis: Long,
    ) : UdfUiEffect

    data class FitBounds(
        val bounds: UdfBounds,
        val paddingPx: Int,
    ) : UdfUiEffect

    data class ShowMessage(val text: String) : UdfUiEffect
}
```

| 観点 | StateFlow | SharedFlow（replay=0） | Channel |
|---|---|---|---|
| 意味 | 今の状態 | 一回きりの出来事 | 一回きりの出来事 |
| 回転後の再配送 | **される（危険）** | されない | されない |
| 複数収集者への配信 | ○ | ○ | ×（競合） |
| テストでの観測 | ○ | ○ | △ |

`Channel` も正解の一つですが、画面が一時的にいなくなる回転や、プロバイダ切替で収集が張り直される場面では、`SharedFlow(replay = 0, extraBufferCapacity = 64)` の方が「消費済みは再配送しない／未収集の発火はバッファで拾う」の両立がしやすいです。

もっとも大事なのは **replay 0** です。カメラ移動を再配送してしまうと、回転のたびに地図が意図せず飛びます。テスト `consumedEffectIsNotReplayedToLateCollector` でこの性質を固定しています。

# 画面側ブリッジの実装

画面は `StateFlow` を購読し、同時に `Effect` を一度だけ収集して `MapViewState` へ翻訳します。

```kotlin
val udfViewModel: UdfMapViewModel = viewModel()
val uiState by udfViewModel.uiState.collectAsStateWithLifecycle()

// Effect 収集は一度だけ張り、最新の activeState を参照し続ける。
val activeStateRef by rememberUpdatedState(activeState)

LaunchedEffect(udfViewModel) {
    udfViewModel.effects.collect { effect ->
        val target = activeStateRef
        when (effect) {
            is UdfUiEffect.MoveCamera -> {
                // VM は現在ズームを知らない。寄り過ぎている場合はユーザーを尊重する。
                val zoom = maxOf(effect.zoom, target.cameraPosition.zoom)
                target.moveCameraTo(
                    MapCameraPosition(position = effect.position.toGeoPoint(), zoom = zoom),
                    durationMillis = effect.durationMillis,
                )
            }
            is UdfUiEffect.FitBounds ->
                target.fitBounds(effect.bounds.toGeoRectBounds(), padding = effect.paddingPx)
            is UdfUiEffect.ShowMessage -> message = effect.text
        }
    }
}
```

ここで効いているのが `rememberUpdatedState` です。プロバイダごとに `LaunchedEffect` を張り直すと、張り直しの隙間に発火した `MoveCamera` を取りこぼします。収集ループは1本に固定し、`activeState` だけを差し替え続けることで、切替直後の発火も確実に届きます。

プロバイダ切替時のカメラ引き継ぎも画面の責務です（既存デモと同じ `LaunchedEffect(provider)` で相手側へ `moveCameraTo`）。

上向きの通知はカメラ停止時のみ VM へ上げます。ドラッグ中の毎フレーム通知はしません。

```kotlin
onCameraMoveEnd = {
    val camera = mapLibreState.cameraPosition
    udfViewModel.onCameraIdle(
        latitude = camera.position.latitude,
        longitude = camera.position.longitude,
        zoom = camera.zoom,
    )
}
```

VM 側は文字列に整形して最大5件だけ保持します（`takeLast(5)`）。画面は末尾3件を表示します。回転しても `UiState` のログは残ります。

# 画面回転（Configuration Change）への耐性

| 対象 | 回転後の扱い |
|---|---|
| ViewModel / `UiState` | **そのまま存続**（選択・フィルタ・プロバイダ種別・カメラログ） |
| `MapViewState` | 作り直される。初期カメラ（東京駅 z13）から再開 |
| 消費済み `Effect` | 再配送されない（replay 0） |
| 未選択スポットの吹き出し | `UiState` から復元され、作り直された `MapViewState` 上に再描画される |

つまり「状態は VM、道具は画面」という分担そのものが回転耐性になっています。もしカメラ位置自体を復元したい場合は、`UiState` に「最後のカメラスナップショット」を1件だけ持ち、画面の初期化時に `LaunchedEffect` で一度だけ適用するのが次の手です（本デモでは意図的に入れていません。理由は下記参照）。

:::note warn
「最後のカメラ位置を VM に保存して回転時に復元する」設計もありえますが、ユーザーが意図的にパンした位置と、プログラムが移動させた位置の区別が曖昧になります。本デモは「復元するのはアプリの状態だけ、カメラは初期位置から」という割り切りを明示しています。プロダクトで復元が要る場合は、保存するスナップショットに「復元してよいか」のフラグも一緒に持たせるのがおすすめです。
:::

# Intent 一覧

| Intent | UiState の変化 | Effect |
|---|---|---|
| `onSpotSelected(id)` | 選択を変更 | `MoveCamera` |
| `onMarkerClicked(id)` | フィルタを寄せて（必要なら）選択を変更 | `MoveCamera` |
| `onCategorySelected` / `onQueryChanged` | フィルタ変更。隠れた選択は解除 | なし |
| `onFitBoundsClicked()` | なし | `FitBounds`（表示中が空なら `ShowMessage`） |
| `onProviderSelected(p)` | プロバイダ種別を変更 | `ShowMessage` |
| `onCameraIdle(lat, lon, zoom)` | カメラログへ追記（最大5件） | なし |
| `onMapClicked()` / `onClearSelection()` | 選択を解除 | なし |

特に `onMarkerClicked` は、フィルタで隠れているスポットを地図からタップされた場合に、カテゴリとクエリをそのスポットが見える形へ寄せてから選択します。`ensureUdfSpotVisible()` という純粋関数に切り出してあるので、画面とテストが同じ規則を共有できます。

# テスト

`UdfMapViewModelTest` に12ケースを追加しました。

- 初期状態（全8スポット表示・未選択・カメラログ空）
- カテゴリフィルタで一覧が絞られ、隠れた選択が解除されること
- クエリフィルタ（名前・説明にマッチ）と、残る選択の保持
- スポット選択で `MoveCamera` が発火すること
- マーカータップでフィルタが寄り、スポットが見えるようになること
- `FitBounds` の範囲が表示中スポットから計算されること／表示中0件ではメッセージになること
- プロバイダ切替で状態とメッセージが1回だけ発火すること（同一プロバイダの再選択は無発火）
- カメラログが追記され、上限5件で切り捨てられること
- 地図タップで選択解除され、Effect が出ないこと
- 存在しないスポット ID が無視されること
- 消費済み Effect が後から来た収集者へ再配送されないこと（replay 0 の固定）

`viewModelScope` を JVM テストで動かすため、`Dispatchers.setMain(UnconfinedTestDispatcher())` を `@Before` に置き、`runTest` 内で収集ジョブを起動して `advanceUntilIdle()` でフラッシュする、Android 公式推奨のパターンを使っています。

```kotlin
@Before
fun setUp() {
    Dispatchers.setMain(UnconfinedTestDispatcher())
}

@Test
fun selectingSpotUpdatesStateAndEmitsMoveCamera() = runTest(UnconfinedTestDispatcher()) {
    val viewModel = UdfMapViewModel()
    val effects = mutableListOf<UdfUiEffect>()
    val collectJob = launch { viewModel.effects.collect { effects += it } }

    viewModel.onSpotSelected("udf-museum-tnm")

    advanceUntilIdle()
    collectJob.cancel()
    // assertEquals(listOf(UdfUiEffect.MoveCamera(...)), effects)
}
```

```bash
ANDROID_HOME=/Users/saitoujou/Library/Android/sdk ./gradlew :app:testDebugUnitTest :app:assembleDebug
```

結果は `BUILD SUCCESSFUL`。新規12ケースを含む全188テストが通過し、debug APK も生成できました。

# 導入した依存

このデモのために、次を明示的な依存として追加しました（いずれも既存の推移依存と同じバージョンです）。

- `androidx.lifecycle:lifecycle-viewmodel-compose:2.9.4`（`viewModel()`）
- `androidx.lifecycle:lifecycle-runtime-compose:2.9.4`（`collectAsStateWithLifecycle()`）
- `org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0`
- `org.jetbrains.kotlinx:kotlinx-coroutines-test:1.9.0`（テストのみ）

# まとめ

- **状態は `StateFlow`、一回きりの指示は `SharedFlow(replay = 0)`。** カメラ移動を状態に混ぜないことが、回転時の誤動作を防ぐ
- **`MapViewState` は画面が持ち、ViewModel は持たない。** 寿命（回転で作り直される／生き延びる）と型（プロバイダ別）が違うものを抱えさせない
- **VM は「意図」だけを出し、「現在のカメラ」を見て翻訳するのは画面側ブリッジの仕事。** `rememberUpdatedState` で収集ループを1本に固定すると、切替直後の発火も取りこぼさない
- **回転耐性は分担から生まれる。** アプリの状態は `UiState` に、地図道具は画面に。消費済み Effect を再配送しないことで、作り直された `MapViewState` も安全に再開できる

地図画面は「ビジネス状態」と「ビューの瞬間状態」が混ざりやすい分野です。ViewModel に状態と意図だけを持たせ、地図操作を画面側の小さなブリッジに閉じ込めると、テストも回転もプロバイダ切替も、ずっと素直になります。

# 参考

- リポジトリ: https://github.com/saitojo1106/mapconductor-prc
- 画面: `app/src/main/java/com/example/mapconductorprc/demos/UdfArchitectureScreen.kt`
- ViewModel: `app/src/main/java/com/example/mapconductorprc/demos/UdfMapViewModel.kt`
- テスト: `app/src/test/java/com/example/mapconductorprc/demos/UdfMapViewModelTest.kt`
- スポット検索デモ（Issue #19）: `article/issue-19-spot-search-sheet.md`
- プロバイダ比較（Issue #25）: `article/issue-25-provider-comparison.md`
- Android Developers: ViewModel と UDF（単方向データフロー）https://developer.android.com/topic/architecture/data-layer
