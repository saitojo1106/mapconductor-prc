<!--
タイトル: 【Android】MapConductor 1.3.1 の InfoBubble 深掘り（複数表示・アニメーション・カスタム吹き出し）
タグ: Android, Kotlin, JetpackCompose, MapLibre, MapConductor
-->

# はじめに

MapConductor の吹き出し `InfoBubble` は、最初に触る時点では「マーカーをタップしたら1個だけ出るもの」と思いがちです。実際に既存のデモ画面（`HelloMapScreen` など）はすべて `selectedMarker?.let { InfoBubble(marker = it) { … } }` という単一選択パターンで書いてあります。

今回は 1.3.1 のソースまで読んで仕組みを確認し、次の3つを1画面 `InfoBubbleScreen.kt` にまとめました。

- **複数表示モード**: 単一表示と複数同時表示を画面上で切り替え、選択の追加／削除・全表示／全閉じを試す
- **リッチな吹き出し**: バッジ・タグ・「詳細」「ここへ移動」「閉じる」ボタン・お気に入りスター入りのカード型吹き出し。展開アニメーション（`AnimatedVisibility`）と色変化（`animateColorAsState`）付き
- **カスタム吹き出し**: ライブラリの描画枠を使わず、Canvas でしっぽ（テール）を自描きした `InfoBubbleCustom`
- MapLibre ↔ Open Mobile Maps の切り替え（カメラ引き継ぎ付き）

結論から言うと、**複数同時表示はライブラリ側で標準対応しています**。「1個だけ出す」のはライブラリの制限ではなく、アプリ側が `selectedMarker` を1件だけ保持しているためです。吹き出しは内部の `MutableMap<String, InfoBubbleEntry>` に `marker.id` をキーに登録され、`MapViewBase` が全件を描画します。逆に言えば単一表示にしたい場合は、アプリ側で選択を1件に絞る必要があります（本画面の「単一表示モード」がそれです）。

<!-- スクリーンショット: 代表カットは screenshots/demo-info-bubble.png（ヘッドレスエミュレータ）。Open Mobile Maps と未撮影カットは実機撮影待ち。 -->
![InfoBubble 複数表示画面全体（MapLibre・エミュレータ撮影）](screenshots/demo-info-bubble.png)

> このスクリーンショットはヘッドレスエミュレータ（MapLibre）で撮影しました。Open Mobile Maps 版と未撮影カットは OpenGL ES 3.2 対応の実機で撮影してください。

完成コード: https://github.com/saitojo1106/mapconductor-prc
画面本体: `app/src/main/java/com/example/mapconductorprc/demos/InfoBubbleScreen.kt`

:::note info
このドラフトの時点で、実機でのスクショとタップ配送・追従性の実測は未取得です。「ソース（1.3.1）で確認できたこと」と「実機で確かめること」を分けて書いています。後者は本記事末尾の記録表を埋めてから結論を書き直してください。
:::

# 使った API（1.3.1 で確認したもの）

## `InfoBubble` は3つのオーバーロードを持つ

タグ `1.3.1` の `InfoBubbleCompose.kt`（compose）:

```kotlin
// 1. マーカー追従版（枠の描画はライブラリ）
@Composable
fun MapViewScope.InfoBubble(
    marker: MarkerState,
    bubbleColor: Color = Color.White,
    borderColor: Color = Color.Black,
    borderWidth: Dp = 2.dp,
    contentPadding: Dp = 8.dp,
    cornerRadius: Dp = 4.dp,
    tailSize: Dp = 8.dp,
    content: @Composable () -> Unit,
)

// 2. 座標直接版（マーカー不要）
@Composable
fun MapViewScope.InfoBubble(
    position: GeoPoint,
    bubbleColor: Color = Color.White,
    borderColor: Color = Color.Black,
    borderWidth: Dp = 2.dp,
    contentPadding: Dp = 8.dp,
    cornerRadius: Dp = 4.dp,
    tailSize: Dp = 8.dp,
    content: @Composable () -> Unit,
)

// 3. 完全カスタム版（描画はアプリ。しっぽの描画も自分で）
@Composable
fun MapViewScope.InfoBubbleCustom(
    marker: MarkerState,
    tailOffset: Offset,
    content: @Composable () -> Unit,
)
```

1・2 は枠（角丸＋下中央のしっぽ＋縁取り）をライブラリが `DrawInfoBubble` で描き、`content` はその内側に `contentPadding` 分の余白で入ります。しっぽの高さ分は下側に追加で確保されるので、本文がしっぽに被りません。色・縁・角丸・しっぽサイズはすべてパラメータで変えられます。

3 の `InfoBubbleCustom` は枠も含めて全部自描きです。代わりに「吹き出しのどこがマーカーと接続するか」を `tailOffset`（内容ボックス内の 0〜1 の相対位置）で渡します。既定の `Offset(0.5f, 1.0f)` は「下辺中央」で、通常の吹き出しのしっぽ先端です。横に出したい吹き出しなら `Offset(1.0f, 0.5f)`（右辺中央）のようにできます。**座標直接版（2の GeoPoint 版）にカスタム版はありません**。カスタム表示が要る場合はマーカー経由になります。

## 登録の仕組み：`marker.id` キーの Map に入れるだけ

内部実装はこうです（1.3.1 ソース確認済み）。

1. `InfoBubble(marker)` は `InfoBubbleEntry(id = marker.id, positionProvider = { marker.position }, icon = marker.icon ?: DefaultMarkerIcon(), content = wrapped)` を作り、`LocalInfoBubbleCollector`（`MutableStateFlow<MutableMap<String, InfoBubbleEntry>>`）の Map に `entry.id` キーで登録します。解除は `DisposableEffect` の `onDispose` で Map から消します
2. `MapViewBase` はこの Flow を `collectAsState()` し、**登録されている全件を `bubbles.forEach { key(entry.id) { InfoBubbleOverlay(...) } }` で描画します**
3. 描画位置は毎回 `entry.positionProvider()`（＝現在の `marker.position`）をホルダーの `toScreenOffset()` で画面座標へ変換して決まります。カメラが動くと `snapshotFlow { state.cameraPosition }` で tick が進み再コンポーズされるため、**吹き出しはパン／ズーム／回転に追従します**
4. アンカーの計算は `InfoBubbleOverlay` が行います。マーカー側の `anchor`／`infoAnchor` と吹き出し側の `tailOffset`、アイコンサイズと吹き出し自身の実測サイズ（`onGloballyPositioned`）からオフセットを組むので、アイコンを変えても接続位置が合います。GeoPoint 版は `icon = null` のためサイズ項が潰れ、しっぽ先端がちょうどその座標を指します

つまり「複数表示できるか」は、単に `InfoBubble` を複数回コンポーズするかどうかだけです。第2節の繰り返しコンポーズがそのまま同時表示になります。

## プロジェクション要件：同期変換が要る

`MapViewBase` は描画前に `ScreenProjectionRequirement.check(registry, provider, "InfoBubble")` で `MapCapability.ScreenProjectionSync` の宣言を見ます。同期の座標変換（`toScreenOffset`）が **Unsupported と明示宣言されたプロバイダだけ**吹き出しを落とします（未宣言＝Unknown では落としません。理由つきログを1回出すだけです）。これが「プロバイダ差で吹き出しだけ出ない」問題の入口です（後述）。

# サンプル画面の組み立て

対象は東京駅周辺の6駅（東京・大手町・神田・秋葉原・日本橋・有楽町）です。各地点に `BubblePlace`（名前・短縮ラベル・色・バッジ・タグ・説明・詳細文）を持たせ、初期カメラは6駅が画面に入るズームです。

## 表示モード：選択リストをアプリ側で持つ

選択状態は「タップ順を保持する `List<String>`（placeId）」で持ちます。単一／複数の切替はこのリストへの入れ方だけです。

```kotlin
internal fun toggleBubbleSelection(
    selected: List<String>,
    placeId: String,
    mode: BubbleDisplayMode,
): List<String> = when (mode) {
    BubbleDisplayMode.SINGLE ->
        if (selected == listOf(placeId)) emptyList() else listOf(placeId)

    BubbleDisplayMode.MULTIPLE ->
        if (placeId in selected) selected - placeId else selected + placeId
}
```

- 単一表示：別のマーカーをタップすれば置き換え、同じマーカーを再タップすれば閉じます
- 複数表示：タップ順に追加され、開いているマーカーを再タップするとその1件だけ閉じます
- 複数→単一へ切り替える場合は `takeLast(1)` で最後に開いた吹き出しを残します（元の単一選択画面と同じ見え方にするため）
- 地図クリックでは全件クリアします（既存デモと同じ挙動）

このロジックは `InfoBubbleSelectionTest`（ユニットテスト）で検証しています。

```bash
ANDROID_HOME=/Users/saitoujou/Library/Android/sdk ./gradlew :app:testDebugUnitTest
# InfoBubbleSelectionTest 6 tests BUILD SUCCESSFUL
```

吹き出しの描画側は、選択リストをそのまま回すだけです。

```kotlin
selectedIds.toList().forEach { placeId ->
    val (place, marker) = /* placeId に対応する MarkerState */
    when (bubbleStyle) {
        BubbleStyle.STANDARD -> InfoBubble(marker = marker) { /* … */ }
        BubbleStyle.CARD -> InfoBubble(marker = marker, /* 色・角丸など変更 */) { /* … */ }
        BubbleStyle.CUSTOM -> InfoBubbleCustom(marker = marker, tailOffset = Offset(0.5f, 1.0f)) { /* … */ }
    }
}
```

ライブラリ側に「単一表示モード」のようなスイッチは無く、この `forEach` の有無と選択リストの持ち方がモードそのものです。

## 見た目スタイル：標準／カード／カスタムの3段

下部パネルのボタンで、開いている全吹き出しの見た目を一括で切り替えます。

| スタイル | API | 枠 | 中身 |
|---|---|---|---|
| 標準 | `InfoBubble(marker)`（既定値のみ） | ライブラリ既定（白・黒縁2dp・角丸4dp・しっぽ8dp） | 名前・説明・座標・「閉じる」のみの素のテキスト列 |
| カード | `InfoBubble(marker, bubbleColor=…, borderColor=駅色, borderWidth=2.dp, cornerRadius=16.dp, tailSize=12.dp, contentPadding=12.dp)` | 駅色の縁・大きめの角丸 | バッジ＋スター、タイトル、タグチップ、説明、展開詳細、アクションボタン3つ |
| カスタム | `InfoBubbleCustom(marker, tailOffset)` | 自描き（駅色ベタ塗りの角丸ボックス＋Canvas 三角形のしっぽ） | カードと同じ中身を暗色テーマで表示 |

カード型とカスタム型の中身は同一の `richContent(place, dark)` コンポーザブルで、文字色だけを切り替えています。

```kotlin
@Composable
fun richContent(place: BubblePlace, dark: Boolean) {
    val expanded = place.id in expandedIds
    val favorite = place.id in favoriteIds
    val starColor by animateColorAsState(
        targetValue = if (favorite) Color(0xFFFFC107) else Color.Gray,
        label = "favoriteStar",
    )
    Column(modifier = Modifier.animateContentSize()) {
        // バッジ（駅色のピル）＋ お気に入りスター
        // 名称・タグチップ・説明
        AnimatedVisibility(
            visible = expanded,
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut(),
        ) {
            Column { /* 詳細文と座標 */ }
        }
        Row {
            Button(onClick = toggleExpand) { Text(if (expanded) "詳細を閉じる" else "詳細") }
            Button(onClick = moveHere) { Text("ここへ移動") }
            TextButton(onClick = closeThisBubble) { Text("閉じる") }
        }
    }
}
```

### 吹き出し内アニメーションのポイント

- `AnimatedVisibility` で詳細文を展開／折りたたみします。吹き出しの位置は `tailOffset.y = 1.0`（下辺中央）をアンカーにしているので、内容が縦に伸びると吹き出しは**上方向に伸びて、しっぽ先端はマーカー位置に固定されたまま**になります。`animateContentSize()` を併用すると伸び方が滑らかになります
- スターは `animateColorAsState` で灰色↔琥珀色に変化します。内部の枠色（`bubbleColor` / `borderColor`）はアニメーション対象にしていません。後述のとおり、枠のパラメータは登録時に固定されるため、色を毎フレーム変える用途には向きません
- 「ここへ移動」は `activeState.moveCameraTo(MapCameraPosition(place.position, zoom = 16.0), durationMillis = 800)` で、吹き出しを開いたままカメラが寄ります。追従性が目に見える操作なので、スクショ記録表にも入れています

### カスタム（`InfoBubbleCustom`）のしっぽ自描き

```kotlin
InfoBubbleCustom(marker = marker, tailOffset = Offset(0.5f, 1.0f)) {
    Column(modifier = Modifier.width(240.dp)) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(place.accentColor)
                .padding(12.dp),
        ) {
            richContent(place, dark = true)
        }
        Canvas(
            modifier = Modifier
                .align(Alignment.CenterHorizontally)
                .width(20.dp)
                .height(10.dp),
        ) {
            val path = Path().apply {
                moveTo(0f, 0f); lineTo(size.width, 0f); lineTo(size.width / 2f, size.height); close()
            }
            drawPath(path, color = place.accentColor)
        }
    }
}
```

`tailOffset = (0.5, 1.0)` は「内容ボックス全体の下辺中央」。ここでは Canvas の三角形の底辺先端が全体の下端中央に来るよう、カードの下に三角形を素直に積んでいます。枠と三角形で同じ色を使うので継ぎ目が目立ちません。縁取りを付けたい場合は `drawRoundRect` 等の `Stroke` を同じ `drawBehind` で足す形になりますが、ライブラリ枠と違って**角丸と三角形の接合部は自前で面倒を見る**必要があります。

## ピンなし吹き出し（GeoPoint 版）

「ピンなし吹き出し」ボタンで、皇居の座標にマーカー無しで吹き出しを置く `InfoBubble(position = GeoPoint(...))` も試せます。`icon = null` として登録されるため、しっぽ先端がそのまま座標を指します。ID は `remember { UUID.randomUUID() }` で発行され、位置が変わると `DisposableEffect(position)` で再登録されます（移動する吹き出しを作る場合の参考になります）。

一方で、この版には「マーカーの `position` が変わったら追従する」性質も、「アイコンのアンカーに接続する」計算もありません。動かしたい対象があるならマーカー版、固定地点の注釈なら GeoPoint 版、と使い分けてください。

## カメラ引き継ぎ

プロバイダ切替とカメラ引き継ぎは既存デモと同じ定型です。`LaunchedEffect(useOpenMobileMaps)` で切り替え先に現在カメラを `moveCameraTo` し、開いている吹き出し・選択・お気に入りは Compose 側の状態なのでそのまま引き継がれます（吹き出し自体はプロバイダ非依存の共通 `MapViewBase` が描画します）。

# プロバイダ間の挙動差（1.3.1 ソース確認＋実機確認待ち）

吹き出しの描画そのものは共通コード（compose の `MapViewBase`）ですが、画面座標変換（`toScreenOffset`）はプロバイダのホルダー実装に依存します。

| 観点 | MapLibre | Open Mobile Maps |
|---|---|---|
| 同期投影 | `map.projection.toScreenLocation(LatLng)` をそのまま返す（常に非 null） | `camera.screenPosFromCoord()`（失敗時は null）＋内側座標からの補正 |
| `ScreenProjectionSync` 宣言 | 1.3.1 に明示宣言を確認できませんでした（未宣言＝Unknown。`check` は落としません） | `OpenMobileMapsCapabilities.declare` で `Supported` と明示 |
| 画面外の吹き出し | 座標が画面外でも非 null のため計算はされる（描画領域は `clipToBounds` でクリップ） | 変換失敗時は null になり、そのフレームは描画されない |
| チルト時 | ネイティブの投影にそのまま追従 | チルトは2Dカメラのエミュレーション（回転＋平行移動）のため、内側ビューの拡大・回転を `fromInnerToSurface` で畳んでから返す。畳まないと吹き出しとマーカーがずれる（ホルダーのコメントで明記） |

代表的な違いは「画面外や変換失敗時の扱い」です。MapLibre は常に座標を返すので、吹き出しは画面端でクリップされて見えます。Open Mobile Maps は変換できない点では描画されません。どちらも「カメラが動けば追従する」骨格は同じです。

もう1つ重要なのが宣言の非対称性です。Open Mobile Maps は `ScreenProjectionSync = Supported` を明示宣言しますが、MapLibre 側に宣言は見つかりませんでした（Unknown）。コアの方針どおり「Unknown は非対応と断定しない」ため、アプリ側で capability を見て吹き出しを無効化するような分岐を書くと、動くはずの MapLibre で吹き出しが消える事故になります。1.3.1 では capability で分岐せず、そのまま `InfoBubble` を使うのが安全です。

# ハマりどころ

- **同じマーカーに吹き出しを2個付けると潰し合います。** 登録キーは `marker.id` で、`DisposableEffect` が Map へ上書き登録／削除します。`InfoBubble` と `InfoBubbleCustom` を同じマーカーに同時に出すと片方だけが残り、片方を閉じるともう片方まで消える可能性があります。本画面はスタイルを排他に切り替えて回避しています
- **`id` を省略した `MarkerState` は自動採番（位置・アイコン等のハッシュ）に寄っています。** 同じ位置・同じアイコンで作った2つのマーカーは同じ `id` を持ち得ます。吹き出しを複数出す場合は本画面のように `id` を明示してください
- **枠のパラメータ（色・角丸・縁幅など）は登録時に固定されます。** マーカー版は `DisposableEffect(marker)` で登録するため、同じマーカーのまま `bubbleColor` だけを変えても再登録されず、古い枠のまま描画されます（`content` 内の状態読み取りは追随します）。枠の見た目を変える場合は、吹き出しを閉じて開き直すか、マーカーのインスタンスを差し替えるか、本画面のように別コールサイト（別スタイル）で出し直してください。カスタム版は `DisposableEffect(marker, tailOffset)` なので `tailOffset` の変更では再登録されます
- **マーカーの `position` はライブで追従しますが、アイコンは登録時固定です。** `positionProvider = { marker.position }` は描画のたびに現在の位置を読むため、ドラッグや `marker.position = …` への書き換えに吹き出しは付いてきます。一方 `icon`（アンカー計算用）は登録時の値です。ドラッグ中にアイコン自体を差し替える場合は再登録が必要です
- **カスタム版に GeoPoint 版はありません。** 座標直接で自描き吹き出しを置きたい場合は、見えないマーカー（ラベルの無いアイコン等）を用意してマーカー版カスタムを使う形になります
- **吹き出しが画面外に出ると描画されません。** 変換が null（プロバイダ次第）か、クリップの範囲外になると見えなくなります。再表示はカメラを戻すだけです（状態は保持されます）
- **内容サイズの変化は1フレーム遅れて反映されます。** 吹き出しサイズは `onGloballyPositioned` で実測してアンカー計算するため、`AnimatedVisibility` の展開直後は一瞬ずれてから settle します。実機で気になる場合は記録表の「詳細を開く」行で確認してください
- **この画面は `CatalogScreen` に登録済みです**（デモ ID: `info-bubble`）。カタログ一覧から開けます。
- **Open Mobile Maps のスクショは実機で撮る必要があります。** Mac のエミュレータでは OpenGL ES 3.2 の要件で真っ白になります

# スクショ差し込みリスト

- [x] `screenshots/demo-info-bubble.png` — 画面全体（MapLibre）。カード型吹き出しの見た目、タグとボタン列（エミュレータ撮影済み）
- [ ] `screenshots/issue-12-infobubble-multiple.png` — 複数表示モードで3駅分の吹き出しが同時に見える画面
- [ ] `screenshots/issue-12-infobubble-custom.png` — カスタム型（駅色ベタ塗りカード＋自描きしっぽ）
- [ ] `screenshots/issue-12-infobubble-expanded.png` — 「詳細」展開アニメーション通過後（詳細文と座標表示、吹き出しが上方向に伸びていること）
- [ ] `screenshots/issue-12-infobubble-anchor.png` — ピンなし吹き出し（皇居）が座標を指している画面
- [ ] `screenshots/issue-12-infobubble-openmobilemaps.png` — 同一カメラ位置（Open Mobile Maps）で吹き出しが追従していること

# 実機での記録表（未計測）

条件：実機（Open Mobile Maps はエミュレータでは描画されない）。各行を両プロバイダで実施する。

| 操作 | プロバイダ | 期待される結果 | 実測 | 備考 |
|---|---|---|---|---|
| マーカーをタップ（単一表示） | MapLibre | その駅の吹き出し1件のみ表示 | TODO | |
| マーカーをタップ（単一表示） | Open Mobile Maps | その駅の吹き出し1件のみ表示 | TODO | |
| 複数表示で3駅を連続タップ | 両方 | 吹き出し3件が同時表示され、互いに潰し合わない | TODO | |
| 開いているマーカーを再タップ | 両方 | 単一表示では閉じ、複数表示ではその1件だけ閉じる | TODO | |
| 複数→単一へ切替 | 両方 | 最後に開いた1件だけ残る | TODO | |
| 「詳細」を押す | 両方 | 詳細文が展開し、しっぽ先端はマーカー位置に固定される | TODO | 展開直後の位置ずれ（1フレーム遅延）も記録 |
| スターを押す | 両方 | 星が灰→琥珀にアニメーション変化 | TODO | |
| 「ここへ移動」を押す | 両方 | 吹き出しを表示したままカメラが寄り、追従する | TODO | |
| カメラをパン／ズーム／回転 | 両方 | 吹き出しがマーカーから離れず追従する | TODO | チルト時は OMM の座標補正が効くかも確認 |
| ピンなし吹き出しを表示 | 両方 | 皇居の座標をしっぽ先端が指す | TODO | 表示モード（単一／複数）と無関係に出ること |
| プロバイダ切替 | 両方 | カメラ位置・表示中吹き出し・お気に入りを維持 | TODO | |
| 画面外へカメラを動かす | 両方 | 吹き出しが消える／クリップされる（状態は保持） | TODO | MapLibre は非 null 座標、OMM は null の差を確認 |

# 動作確認

```bash
ANDROID_HOME=/Users/saitoujou/Library/Android/sdk ./gradlew :app:testDebugUnitTest
# InfoBubbleSelectionTest 6 tests BUILD SUCCESSFUL
ANDROID_HOME=/Users/saitoujou/Library/Android/sdk ./gradlew :app:assembleDebug
# BUILD SUCCESSFUL
```

- 追加したファイル：`app/src/main/java/com/example/mapconductorprc/demos/InfoBubbleScreen.kt`、`app/src/test/java/com/example/mapconductorprc/demos/InfoBubbleSelectionTest.kt`、本記事ドラフト
- 編集したファイル：なし
- 編集していないファイル：`CatalogScreen.kt`、`MainActivity.kt`、`HelloMapScreen.kt`
- 追加した依存：なし（既存の `core` / `compose` / `for-maplibre` / `for-openmobilemaps` のみ。テストは既存の junit を使用）

# まとめ

- 1.3.1 の `InfoBubble` は「マーカー版（ライブラリ枠）」「座標直接版」「完全カスタム版（`InfoBubbleCustom`）」の3オーバーロードです。枠の色・縁・角丸・しっぽはパラメータで変えられ、カスタム版は `tailOffset` で接続位置だけを指定して描画を丸ごと自作できます
- 複数同時表示はライブラリが標準対応です。吹き出しは `marker.id` キーの Map に登録され全件描画されるため、アプリ側が選択リストを持てば単一／複数を切り替えられます。「1個だけ」はアプリ側の選択管理の問題です
- 吹き出しは `marker.position` を毎フレーム読み直して投影するため、カメラ操作やマーカー移動に追従します。プロバイダ差は投影（`toScreenOffset`）の実装と `ScreenProjectionSync` の宣言有無（OMM は Supported 明示、MapLibre は未宣言で Unknown）に出ます。capability で分岐せずそのまま使うのが安全です
- 注意点は登録キーと登録タイミングです。同じマーカーに複数付けると潰し合い、枠パラメータは登録時に固定されるため、動的に変えたい場合は出し直しが必要です。一方、内容内の状態（展開・お気に入り色など）はそのままアニメーションさせられます

# 参考リンク

- [MapConductor: android-sdk-compose（InfoBubbleCompose.kt, tag 1.3.1）](https://github.com/MapConductor/android-sdk-compose/blob/1.3.1/src/main/java/com/mapconductor/compose/info/InfoBubbleCompose.kt)
- [MapConductor: android-sdk-compose（DrawInfoBubble.kt, tag 1.3.1）](https://github.com/MapConductor/android-sdk-compose/blob/1.3.1/src/main/java/com/mapconductor/compose/info/DrawInfoBubble.kt)
- [MapConductor: android-sdk-compose（InfoBubbleEntry.kt, tag 1.3.1）](https://github.com/MapConductor/android-sdk-compose/blob/1.3.1/src/main/java/com/mapconductor/compose/info/InfoBubbleEntry.kt)
- [MapConductor: android-sdk-compose（LocalInfoBubbleCollector.kt, tag 1.3.1）](https://github.com/MapConductor/android-sdk-compose/blob/1.3.1/src/main/java/com/mapconductor/compose/info/LocalInfoBubbleCollector.kt)
- [MapConductor: android-sdk-compose（InfoWindowOverlay.kt, tag 1.3.1）](https://github.com/MapConductor/android-sdk-compose/blob/1.3.1/src/main/java/com/mapconductor/compose/info/InfoWindowOverlay.kt)
- [MapConductor: android-sdk-compose（MapViewBase.kt, tag 1.3.1）](https://github.com/MapConductor/android-sdk-compose/blob/1.3.1/src/main/java/com/mapconductor/compose/map/MapViewBase.kt)
- [MapConductor: android-sdk-core（ScreenProjectionRequirement.kt, tag 1.3.1）](https://github.com/MapConductor/android-sdk-core/blob/1.3.1/src/main/java/com/mapconductor/core/map/ScreenProjectionRequirement.kt)
- [MapConductor: android-sdk-core（MapCapability.kt, tag 1.3.1）](https://github.com/MapConductor/android-sdk-core/blob/1.3.1/src/main/java/com/mapconductor/core/map/MapCapability.kt)
- [MapConductor: android-for-maplibre（MapLibreMapViewHolder.kt, tag 1.3.1）](https://github.com/MapConductor/android-for-maplibre/blob/1.3.1/src/main/java/com/mapconductor/maplibre/MapLibreMapViewHolder.kt)
- [MapConductor: android-for-openmobilemaps（OpenMobileMapsMapViewHolder.kt, tag 1.3.1）](https://github.com/MapConductor/android-for-openmobilemaps/blob/1.3.1/src/main/java/com/mapconductor/openmobilemaps/OpenMobileMapsMapViewHolder.kt)
- [MapConductor: android-for-openmobilemaps（OpenMobileMapsCapabilities.kt, tag 1.3.1）](https://github.com/MapConductor/android-for-openmobilemaps/blob/1.3.1/src/main/java/com/mapconductor/openmobilemaps/OpenMobileMapsCapabilities.kt)
