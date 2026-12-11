<!--
タイトル: 【Android】MapConductor 1.3.1 の Polygon の穴あき（Holes）とエリア選択・内外判定を試す
タグ: Android, Kotlin, JetpackCompose, MapLibre, MapConductor
-->

# はじめに

エリア表示でよくあるのが「ドーナツ型」の表現です。皇居や公園のような施設用地を、周囲の町と分けて塗りたいのに、中央部まで同じ色で塗れてしまうと意味が変わります。今回は MapConductor 1.3.1 の `Polygon` / `PolygonState` が穴あき（`holes`）に対応しているかをソースで確認したうえで、次の3つを1画面 `PolygonHolesScreen.kt` にまとめました。

- 皇居周辺の模式エリアを**穴2つのドーナツ型ポリゴン**として描画（穴あり／なしの切替付き）
- 複数エリアをタップして選択ハイライト＋エリア情報表示（`PolygonState.onClick`）
- 地図タップ座標に対する**ポリゴン内外判定（Point-in-Polygon）**。リング内は「エリア内」、穴の中は「穴の中」、それ以外は「エリア外」と区別して判定ピンを表示
- MapLibre ↔ Open Mobile Maps の切り替え（カメラ引き継ぎ付き）

結論から言うと、**1.3.1 は `holes` に正式対応しています**。コアの `PolygonState` に穴の型があり、両プロバイダのレンダラが描画し、コアのヒットテスト `PolygonManager.find` も穴を除外します。ただしプロバイダ間には見た目の差（穴の輪郭線の有無など）があるので、後半で表にまとめます。

<!-- スクリーンショット: 代表カットは screenshots/demo-polygon-holes.png（ヘッドレスエミュレータ）。Open Mobile Maps と未撮影カットは実機撮影待ち。 -->
![Polygon 穴あき画面全体（MapLibre・エミュレータ撮影）](screenshots/demo-polygon-holes.png)

> このスクリーンショットはヘッドレスエミュレータ（MapLibre）で撮影しました。Open Mobile Maps 版と未撮影カットは OpenGL ES 3.2 対応の実機で撮影してください。

完成コード: https://github.com/saitojo1106/mapconductor-prc
画面本体: `app/src/main/java/com/example/mapconductorprc/demos/PolygonHolesScreen.kt`

:::note info
このドラフトの時点で、実機でのスクショとタップ配送の実測は未取得です。「ソース（1.3.1）で確認できたこと」と「実機で確かめること」を分けて書いています。後者は本記事末尾の記録表を埋めてから結論を書き直してください。
:::

# 使った API（1.3.1 で確認したもの）

## `PolygonState`：`holes` は第2引数

タグ `1.3.1` の `Polygon.kt`（core）:

```kotlin
class PolygonState(
    points: List<GeoPointInterface>,
    holes: List<List<GeoPointInterface>> = emptyList(),
    id: String? = null,
    strokeColor: Color = Color.Black,
    strokeWidth: Dp = 2.dp,
    fillColor: Color = Color.Transparent,
    geodesic: Boolean = false,
    clickable: Boolean = true,
    zIndex: Int = 0,
    extra: Serializable? = null,
    onClick: OnPolygonEventHandler? = null,
)
```

穴は「リングのリスト」で、外周と同じ `GeoPointInterface` の列です。リングは閉じていなくて構いません（コアが判定・描画の両方で先頭点へ閉じます）。各プロパティは `mutableStateOf` 裏付けの `var` で、書き換えが Compose の再コンポーズ／更新フローの対象になります。

描画の変化検知は `fingerPrint()` で行われ、**穴も含まれる**点が大事です（`PolygonFingerPrint` に `holes` フィールドがあり、ネストしたリストのハッシュを取ります）。つまり `holes` を変えれば再描画対象になります。一方 `clickable` は意図的に fingerprint に入っていません（変えるたびに再作り直しを避けるため、とソースにコメントがあります）。

タップイベントは `PolygonEvent(state, clicked)` で、`clicked` は生成時に `wrap()` されて `[-180, 180] / [-90, 90]` に正規化されます。

## `Polygon` コンポーザブルは3オーバーロード

```kotlin
@Composable fun MapViewScope.Polygon(state: PolygonState)
@Composable fun MapViewScope.Polygon(points, holes = emptyList(), id, strokeColor,
    strokeWidth = 1.dp, fillColor, geodesic = false, zIndex = 0, extra, onClick)
@Composable fun MapViewScope.Polygon(bounds: GeoRectBounds, ...) // 矩形用。holes パラメータなし
```

注意点が2つあります。

- インライン版（`points` を直接渡す版）には **`clickable` パラメータがありません**。タップ透過を切りたい場合は `PolygonState` を自分で組み立てて `Polygon(state)` 版を使う必要があります（本画面はその方式）。
- インライン版の `strokeWidth` 既定値は `1.dp`、`PolygonState` の既定値は `2.dp` と違います。同じつもりで切り替えると線が細くなります。

`Polygon(state)` 版は `LaunchedEffect(state)` でコレクタへ登録し、**`holes.size > 1` のとき `unionHolesInPlace()` を先に呼ぶ**実装です（後述の穴の和集合）。

## タップ判定：コアの `PolygonManager.find` が穴を除外する

描画とは別に、タップが「どのポリゴンに当たったか」はコアが判定します。`PolygonManager.find(position)` の手順は次のとおりです（1.3.1 ソース確認済み）。

1. `zIndex` 降順に走査し、`clickable == false` は透過してスキップ
2. 外周が3点未満ならスキップ。`geodesic == true` なら測地線補間で辺を密にし、失敗時は元の点列にフォールバック
3. リングを閉じて**巻き数（winding number）**で内外判定。辺上の点は内側扱い。日付変更線を跨ぐ場合は経度をアンラップする
4. 外周内でも、**いずれかの穴の中ならそのポリゴンは対象外**（穴も3点未満は無視、測地補間も同じ扱い）

つまり穴の中をタップしてもそのポリゴンの `onClick` は発火しません。タップ配送のカスケード（マーカー → 他オーバーレイ → 地図クリック、のいずれか1つだけ配送。Issue #7 参照）により、穴の中のタップは下のポリゴンか、無ければ地図クリックとして届くはずです。この「発火しない」性質が、本画面の内外判定と組み合わさって効いてきます（後述）。

# サンプル画面の組み立て

## エリア定義

皇居周辺の模式エリア4つを置きました。外周・穴とも矩形のリングですが、座標系や型は実データと同じです。

| エリア | 色 | 穴 | 備考 |
|---|---|---|---|
| 皇居エリア | 緑 | 2つ（皇居中央部＋南西の小穴） | ドーナツ型の主役 |
| 東京駅・丸の内エリア | 赤 | なし | 通常ポリゴン |
| 日比谷・有楽町エリア | 青 | 1つ（公園相当） | 2つ目の穴例 |
| 日本橋エリア | 橙 | なし | 丸の内の北東隣 |

```kotlin
AreaPolygon(
    id = "imperial-palace",
    name = "皇居エリア",
    description = "穴2つのドーナツ型。穴の中はエリア外として扱う",
    outer = listOf(
        GeoPoint(35.6950, 139.7460),
        GeoPoint(35.6950, 139.7640),
        GeoPoint(35.6750, 139.7640),
        GeoPoint(35.6750, 139.7460),
    ),
    holes = listOf(
        // 皇居中央部
        listOf(
            GeoPoint(35.6900, 139.7520),
            GeoPoint(35.6900, 139.7600),
            GeoPoint(35.6820, 139.7600),
            GeoPoint(35.6820, 139.7520),
        ),
        // 南西の小穴
        listOf(/* … */),
    ),
    strokeColor = Color(0xFF2E7D32),
    focusPoint = GeoPoint(35.6930, 139.7560),
)
```

「エリアへ移動」ボタンはこの `focusPoint`（穴の外のリング上に置いています）へカメラをアニメーション移動します。

## 描画と選択ハイライト：`copy()` で新しい State を作る

基本の `PolygonState` は一度だけ作り、`onClick` を持たせます。表示用には選択状態と穴の表示／非表示に応じて `copy()` した新しい State を渡します。

```kotlin
val basePolygonStates = remember {
    AREAS.associateBy({ it.id }) { area ->
        PolygonState(
            points = area.outer,
            holes = area.holes,
            id = area.id,
            strokeColor = area.strokeColor,
            strokeWidth = 2.dp,
            fillColor = area.strokeColor.copy(alpha = 0.28f),
            zIndex = 1,
            onClick = { event ->
                selectedAreaId = area.id
                judgementPoint = GeoPoint(event.clicked.latitude, event.clicked.longitude)
                pinSelected = false
            },
        )
    }
}

val polygonStates = remember(selectedAreaId, showHoles) {
    AREAS.map { area ->
        val selected = area.id == selectedAreaId
        basePolygonStates.getValue(area.id).copy(
            holes = if (showHoles) area.holes else emptyList(),
            fillColor = area.strokeColor.copy(alpha = if (selected) 0.55f else 0.28f),
            strokeColor = area.strokeColor,
            strokeWidth = if (selected) 4.dp else 2.dp,
        )
    }
}
```

ポイントは `id` です。`copy()` は既定で元の `id` を引き継ぐので、新しい State オブジェクトに差し替えてもプロバイダ側からは「同じポリゴンの更新」として扱われ（fingerprint 比較で差分更新）、`Polygon(state)` の `LaunchedEffect(state)` も新しい登録を流します。色だけ変えたい場合に State を作り直す手間が要らないのはこのためです。

「穴を閉じる（穴なし描画）」ボタンは全エリアの `holes` を空にして同じ `copy()` 経路で再描画します。穴を閉じると中央部まで塗られ、判定も「エリア内」に変わることで、穴の有無の影響を画面上で比較できます。

## 内外判定：自前の巻き数方式で3分類する

ライブラリの `onClick` は「リング内（穴の外）」しか発火しないため、**穴の中かエリア外かはアプリ側で判定する必要があります**。本画面はコアと同じ巻き数方式を、経度・緯度の平面上で実装しています（日付変更線のアンラップと測地補間は省略した東京向けの単純化です）。

```kotlin
internal fun classifyPoint(point: GeoPointInterface, showHoles: Boolean): Judgement {
    var holeHit: Judgement? = null
    for (area in AREAS) {
        if (!pointInRing(point, area.outer)) continue
        val holes = if (showHoles) area.holes else emptyList()
        if (holes.any { hole -> pointInRing(point, hole) }) {
            if (holeHit == null) holeHit = Judgement(JudgementKind.IN_HOLE, area)
        } else {
            return Judgement(JudgementKind.INSIDE, area)
        }
    }
    return holeHit ?: Judgement(JudgementKind.OUTSIDE, null)
}
```

分類の優先順位は「エリア内 > 穴の中 > エリア外」です。エリアが重なる場合でも、どこかのエリアのリング内（穴の外）に入っていればそちらを優先し、穴ヒットは記録して後回しにします。`pointInRing` はコアに倣って辺上の点を内側扱いにしています（境界タップで「外」にならないよう揃えています）。

巻き数方式を選んだ理由は、リングの巻き方向に依存しないからです。描画側では OMM が外周 CCW／穴 CW を前提にするなど方向の規約がある（後述）一方、アプリ側の判定は方向を気にせず `wn != 0` で見られます。

判定ロジックは `PolygonHolesClassifyTest`（ユニットテスト）で、リング内・各穴の中・エリア間ギャップ・穴を閉じたときの変化・辺上の点、を検証しています。

```bash
ANDROID_HOME=/Users/saitoujou/Library/Android/sdk ./gradlew :app:testDebugUnitTest
# PolygonHolesClassifyTest 8 tests BUILD SUCCESSFUL
```

## タップの合流：ポリゴン `onClick` と地図クリックの両方から判定する

タップは経路によって届く場所が違います。

- **リング内（穴の外）**：ポリゴンの `onClick` が発火し、地図クリックにはなりません（カスケード）。ここでは選択したエリアと判定ピンを置きます
- **穴の中・エリア外**：ポリゴンの `onClick` は発火しないので `onMapClick` が受けます。ここで自前の `classifyPoint` を回し、「穴の中」なら親エリアを選択状態に、「エリア外」なら選択を外します

```kotlin
fun handleMapTap(point: GeoPoint) {   // onMapClick とテスト地点ボタンで共有
    pinSelected = false
    judgementPoint = point
    selectedAreaId = classifyPoint(point, showHoles).area?.id
}
```

判定結果の表示は `judgementPoint` と `showHoles` からコンポーズ中に導出するので、穴の表示を切り替えた瞬間に、同じピンのまま「穴の中 → エリア内」と表示が変わります。判定ピンは `judgementPoint` を key に作り直す単一の `MarkerState` で、タップすると `InfoBubble` に判定結果と座標が出ます。

画面下の「判定テスト地点」ボタン（皇居リング内／皇居の穴の中／東京駅エリア内／日比谷の穴の中／エリア外）は、地図を正確に狙ってタップしなくても分類を確認できるように置いています。

# プロバイダ間の挙動差（1.3.1 ソース確認＋実機確認待ち）

| 観点 | MapLibre | Open Mobile Maps |
|---|---|---|
| 塗り | GeoJSON `Polygon`（外周＋穴リング）を `FillLayer` で描画。`buildUnwrappedPolygonRings` 経由で ±180 跨ぎでも単一リングとして保持 | `PolygonInfo` を `PolygonLayerInterface.setPolygons` へ一括投入。外周 CCW／穴 CW に正規化して渡す（逆向きだと SDK のテッセレータが黙って塗らないため） |
| 穴の扱い | 穴は常に含められる（unwrap 版パイプラインで外周1リング＋全穴） | 分割版パイプラインのため、**外周が子午線で分割された場合は穴を含めない**仕様（国内では起きません） |
| 輪郭線 | **外周のみ**ストローク。穴の縁には線が引かれない（輪郭は `toPolylineState()` で外周だけを Polyline 化） | **外周＋穴の両方**に輪郭線を引く |
| 穴が複数個 | `holes.size > 1` で `unionHoles()` してから描画 | 同じく `unionHoles()` |
| capability 宣言 | `MapCapability.PolygonHoles` の宣言は 1.3.1 の MapLibre ドライバに見つかりませんでした（未宣言＝Unknown扱い。実装自体は穴対応） | `OpenMobileMapsCapabilities` で `PolygonHoles = Supported` と明示宣言 |
| 判定（onClick） | コア共通 `PolygonManager.find`（穴を除外） | コア共通 `PolygonManager.find`（穴を除外） |

代表的な見た目の差は「穴の縁に線があるかどうか」です。MapLibre ではドーナツの内側の境界は塗りの境目だけで表現され、Open Mobile Maps では内側にも輪郭線が走ります。スクショ記録表で確定させてください。

もう1つ地味に大事なのが capability の非対称性です。`PolygonHoles` という capability はコアに定義されていますが、MapLibre 側は宣言が無く Unknown のままです。「Unknown は非対応と断定しない」というコアの方針上、アプリ側で capability を見て穴あきを無効化するような分岐を書くと、動くはずの MapLibre で穴が消える事故になります。1.3.1 時点では「capability を見ずに `holes` を渡す」方が安全です。

## 穴の和集合（unionHoles）

穴が重なると、塗り規則によっては重なり部分が「穴の穴」として塗り戻されてしまいます。これを避けるため、両プロバイダとも穴が2つ以上ある場合は事前に `unionHoles()`（経度・緯度平面での和集合）で重なりを解消してから描画します。`Polygon(state)` コンポーザブルも登録前に `unionHolesInPlace()` を呼びます。失敗時は元の穴をそのまま使うフォールバックです。

実務的には「穴同士が重ならないようデータ側で作る」のが基本で、この自動和集合は防御策として考えてください。本画面の皇居エリアの穴2つは重ならない配置にしています。

# ハマりどころ

- **穴の中をタップしてもポリゴンの `onClick` は発火しません。** コアのヒットテストが穴を除外するためです。「穴の中」かどうかを知りたい場合は、本画面のように地図クリック側で自前に判定してください。逆に言えば、穴の中のタップを下のレイヤーへ透過させたい場合は、ライブラリ任せで自然にそうなります。
- **穴・外周とも3点未満のリングは無視されます。** 判定側（`find`）も描画側（3点未満の穴を除外）も同じです。小さな穴を作るときは最低3点、描画では閉じたときに4点以上になる形にしてください。
- **穴は外周の完全に内側に置いてください。** はみ出した穴や自己交差リングの挙動は保証されません（和集合の対象は穴同士の重なりだけです）。
- **インライン版 `Polygon(points, holes = …)` には `clickable` がありません。** 透過制御が要る場合は `PolygonState` を直接組み立てます。`strokeWidth` の既定値もインライン版は `1.dp`、State は `2.dp` と違います。
- **選択ハイライトは `copy()` の差し替えで実装しています。** 同じ State オブジェクトの色だけを書き換えても fingerprint が変われば更新されますが（`var by mutableStateOf`）、コンポーザブルの登録は `LaunchedEffect(state)` なので、オブジェクト自体を差し替える方が確実です。`id` が同じなら更新扱いになります。
- **判定の境界条件はコアと揃えていても、経路は一致しません。** 自前判定は平面（lon/lat）で、日付変更線のアンラップと測地補間を省略しています。広範囲・高緯度・子午線跨ぎで正確さが要る場合は、コアの `PolygonManager.find` 相当の処理（または `geodesic = true` の意味合い）まで含めて検討してください。本画面の `geodesic` は既定の `false` です。
- **この画面は `CatalogScreen` に登録済みです**（デモ ID: `polygon-holes`）。カタログ一覧から開けます。
- **Open Mobile Maps のスクショは実機で撮る必要があります。** Mac のエミュレータでは OpenGL ES 3.2 の要件で真っ白になります。

# スクショ差し込みリスト

- [x] `screenshots/demo-polygon-holes.png` — 画面全体（MapLibre）。皇居エリアの穴2つが抜けていること、穴の縁に線が無いこと（エミュレータ撮影済み）
- [ ] `screenshots/issue-10-polygon-holes-openmobilemaps.png` — 同一カメラ位置（Open Mobile Maps）。穴の縁にも輪郭線があること
- [ ] `screenshots/issue-10-polygon-selected.png` — 皇居エリア選択時（透明度と線幅のハイライト、エリア情報）
- [ ] `screenshots/issue-10-polygon-in-hole.png` — 判定ピンが穴の中に立ち「穴の中: 皇居エリア の穴」と表示される画面
- [ ] `screenshots/issue-10-polygon-holes-off.png` — 「穴を閉じる」状態。皇居中央部まで塗られ、判定が「エリア内」に変わること
- [ ] `screenshots/issue-10-polygon-provider-switch.png` — プロバイダ切替直後（カメラ位置が維持されていること）

# 実機での記録表（未計測）

条件：実機（Open Mobile Maps はエミュレータでは描画されない）。各行を両プロバイダで実施し、表示される分類を転記する。

| 操作 | プロバイダ | 期待される分類 | 実測 | 備考 |
|---|---|---|---|---|
| 皇居リング内（穴の外）をタップ | MapLibre | エリア内: 皇居エリア（Polygon onClick 経由） | TODO | |
| 皇居リング内をタップ | Open Mobile Maps | エリア内: 皇居エリア | TODO | |
| 皇居の穴の中をタップ | MapLibre | 穴の中: 皇居エリア の穴（地図クリック経由） | TODO | 穴が下の地図へ貫通しているか |
| 皇居の穴の中をタップ | Open Mobile Maps | 穴の中: 皇居エリア の穴 | TODO | |
| 東京駅エリア内をタップ | 両方 | エリア内: 東京駅・丸の内エリア | TODO | |
| 日比谷の穴の中をタップ | 両方 | 穴の中: 日比谷・有楽町エリア の穴 | TODO | |
| エリア外（エリア間のギャップ）をタップ | 両方 | エリア外、選択解除 | TODO | |
| 「穴を閉じる」→ 同じ穴の中心をタップ | 両方 | エリア内: 皇居エリア | TODO | holes 空での再描画と判定の変化 |
| 判定ピンをタップ | 両方 | 吹き出しに分類と座標 | TODO | ピンがタップを消費し、地図クリックにならないか |
| プロバイダ切替 | 両方 | カメラ位置・選択・判定ピンを維持 | TODO | |

# 動作確認

```bash
ANDROID_HOME=/Users/saitoujou/Library/Android/sdk ./gradlew :app:testDebugUnitTest
# PolygonHolesClassifyTest 8 tests BUILD SUCCESSFUL
ANDROID_HOME=/Users/saitoujou/Library/Android/sdk ./gradlew :app:assembleDebug
# BUILD SUCCESSFUL
```

- 追加したファイル：`app/src/main/java/com/example/mapconductorprc/demos/PolygonHolesScreen.kt`、`app/src/test/java/com/example/mapconductorprc/demos/PolygonHolesClassifyTest.kt`、本記事ドラフト
- 編集したファイル：`app/build.gradle.kts`（ユニットテスト用の `testImplementation(libs.junit)` を1行追加）
- 編集していないファイル：`CatalogScreen.kt`、`MainActivity.kt`、`HelloMapScreen.kt`
- 追加した依存：なし（既存の `core` / `compose` / `for-maplibre` / `for-openmobilemaps` のみ。テストは既存の junit を使用）

# まとめ

- MapConductor 1.3.1 の `PolygonState` は `holes` に正式対応し、両プロバイダがドーナツ型を描画できます。外周＋穴のリングを渡すだけで、閉じ処理や穴の和集合までライブラリ側で面倒を見てくれます。
- ただし穴の縁の輪郭線はプロバイダ差があります（MapLibre は外周のみ、Open Mobile Maps は穴にも線）。また MapLibre 側に `PolygonHoles` capability の宣言が無い（Unknown）一方、実装は対応しているため、capability で分岐するコードは 1.3.1 では危険です。
- タップ判定はコアが共通で、穴の中はポリゴン対象外になります。したがって「穴の中かどうか」をアプリで区別したい場合は、地図クリック側で自前に Point-in-Polygon を実装する必要があります。本画面の巻き数方式はコアの `find` と同じ考え方で、境界を内側扱いに揃えています。
- 選択ハイライトや穴の表示切替は、`id` を保ったまま `copy()` した `PolygonState` へ差し替えるのが素直でした。再描画の検知に `holes` も fingerprint に含まれるため、穴の有無の切替も同じ経路で効きます。

# 参考リンク

- [MapConductor: android-sdk-core（Polygon.kt, tag 1.3.1）](https://github.com/MapConductor/android-sdk-core/blob/1.3.1/src/main/java/com/mapconductor/core/polygon/Polygon.kt)
- [MapConductor: android-sdk-core（PolygonManager.kt, tag 1.3.1）](https://github.com/MapConductor/android-sdk-core/blob/1.3.1/src/main/java/com/mapconductor/core/polygon/PolygonManager.kt)
- [MapConductor: android-sdk-core（PolygonUnion.kt, tag 1.3.1）](https://github.com/MapConductor/android-sdk-core/blob/1.3.1/src/main/java/com/mapconductor/core/polygon/PolygonUnion.kt)
- [MapConductor: android-sdk-core（OverlayGeometry.kt, tag 1.3.1）](https://github.com/MapConductor/android-sdk-core/blob/1.3.1/src/main/java/com/mapconductor/core/geometry/OverlayGeometry.kt)
- [MapConductor: android-sdk-compose（PolygonComponent.kt, tag 1.3.1）](https://github.com/MapConductor/android-sdk-compose/blob/1.3.1/src/main/java/com/mapconductor/compose/polygon/PolygonComponent.kt)
- [MapConductor: android-for-maplibre（MapLibrePolygonConductor.kt, tag 1.3.1）](https://github.com/MapConductor/android-for-maplibre/blob/1.3.1/src/main/java/com/mapconductor/maplibre/polygon/MapLibrePolygonConductor.kt)
- [MapConductor: android-for-maplibre（MapLibrePolyUtils.kt, tag 1.3.1）](https://github.com/MapConductor/android-for-maplibre/blob/1.3.1/src/main/java/com/mapconductor/maplibre/MapLibrePolyUtils.kt)
- [MapConductor: android-for-openmobilemaps（OpenMobileMapsOverlays.kt, tag 1.3.1）](https://github.com/MapConductor/android-for-openmobilemaps/blob/1.3.1/src/main/java/com/mapconductor/openmobilemaps/OpenMobileMapsOverlays.kt)
- [MapConductor: android-for-openmobilemaps（OpenMobileMapsCapabilities.kt, tag 1.3.1）](https://github.com/MapConductor/android-for-openmobilemaps/blob/1.3.1/src/main/java/com/mapconductor/openmobilemaps/OpenMobileMapsCapabilities.kt)
