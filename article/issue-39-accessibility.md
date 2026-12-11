<!--
タイトル: 【Android】TalkBack・コントラスト・ボタン操作でつくるアクセシブルな地図画面 ― MapConductor で WCAG 2.1 を測る
タグ: Android, Kotlin, JetpackCompose, MapLibre, MapConductor, アクセシビリティ, TalkBack
-->

# はじめに

地図アプリは、見た目がリッチなぶんアクセシビリティの穴が大きくなりがちです。マーカーは色と形だけでカテゴリを伝え、ピンチでズームし、ドラッグでパンする。スクリーンリーダー（TalkBack）にとっては、地図キャンバスが「何かひとつの大きな View」に見え、中のスポットを個別に選べないことも珍しくありません。

本記事では、MapConductor 1.3.1 のデモ画面として `AccessibleMapScreen.kt` を実装した記録をまとめます。次の 5 つを 1 画面に同居させました。

- 地図上の全スポットを読み上げ順に選べる **代替リストパネル**
- 操作結果を読み上げる **ライブリージョン**（`liveRegion = Polite`）
- `semantics { contentDescription / stateDescription }` による **明示的なラベルと状態**
- **高コントラストモード**（色覚多様性対応パレット＋太線）
- ピンチ・ドラッグ不要の **ズーム＋／−・上下左右パン** ボタン

あわせて、WCAG 2.1 の相対輝度・コントラスト比計算と、アクセシビリティラベル生成を純粋関数に切り出し、JVM ユニットテスト 21 ケースで固定しました。

<!-- スクリーンショット: 代表カットは screenshots/demo-accessible-map.png（ヘッドレスエミュレータ）。Open Mobile Maps と未撮影カットは実機撮影待ち。 -->
![アクセシブル地図の全景（代替リスト＋操作ボタン・エミュレータ撮影）](screenshots/demo-accessible-map.png)

> このスクリーンショットはヘッドレスエミュレータ（MapLibre）で撮影しました。Open Mobile Maps 版と未撮影カットは OpenGL ES 3.2 対応の実機で撮影してください。

> 📷 未撮影（実機撮影待ち）: 高コントラストモード ON（太線マーカーと Okabe-Ito 配色） （予定ファイル: `screenshots/issue-39-accessible-high-contrast.png`）

> 📷 未撮影（実機撮影待ち）: TalkBack のフォーカスが代替リストの行に当たっている様子 （予定ファイル: `screenshots/issue-39-accessible-talkback.png`）

完成コード: https://github.com/saitojo1106/mapconductor-prc
画面本体: `app/src/main/java/com/example/mapconductorprc/demos/AccessibleMapScreen.kt`
純粋ロジック: `app/src/main/java/com/example/mapconductorprc/demos/AccessibleMapLogic.kt`
テスト: `app/src/test/java/com/example/mapconductorprc/demos/AccessibleMapLogicTest.kt`

:::note info
この記事の代表スクリーンショットはヘッドレスエミュレータで撮影済みです（高コントラスト表示と TalkBack の実機カットは未撮影）。`:app:testDebugUnitTest`（新規 21 ケースを含む全 323 件成功）と `:app:assembleDebug` の成功は確認していますが、実機での TalkBack 読み上げ・ジェスチャー・Open Mobile Maps 側の描画は未検証です。本画面は `CatalogScreen` に登録済みです（デモ ID: `accessible-map`）。
:::

# 地図 UI でありがちなアクセシビリティ課題

実装前の前提を整理しておきます。地図画面は、一般的なリスト画面と違って次の問題を抱えています。

| 課題 | 何が起きるか | 本画面での対策 |
|---|---|---|
| 地図キャンバスが 1 つの View | TalkBack がマーカーを個別に列挙できず、視覚情報に依存する | 全スポットを `LazyColumn` の代替リストとして別に持つ |
| カテゴリを色だけで表現 | 色覚特性やモノクロ表示で区別できない | 頭文字ラベル＋Okabe-Ito 系配色＋太い輪郭 |
| ピンチ・ドラッグ前提 | 運動機能に制約があるとズームも移動もできない | 6 つのボタン（拡大・縮小・上下左右）を常設 |
| 操作結果が視覚だけ | カメラが動いても読み上げられない | `liveRegion` に操作アナウンスを流す |
| 低コントラストな地図ラベル | 背景タイルと文字が同化する | パネル・ラベル・輪郭を WCAG 比で検証 |
| 状態が読み上げられない | どのスポットが選択中か分からない | `stateDescription` とラベル内の「選択中／未選択」 |

WCAG 2.1 との対応では、主に次を意識しました。

- **1.1.1 非テキストコンテンツ**: マーカーとボタンに代替テキスト
- **1.4.3 コントラスト（最低限）**: 通常テキスト 4.5:1
- **1.4.11 非テキストのコントラスト**: マーカー輪郭・グラフィック 3:1
- **2.1.1 キーボード**: ボタンだけで全操作が完結
- **2.5.1 ポインタジェスチャー**: ピンチなしでズーム可能
- **4.1.2 名前・役割・値**: `contentDescription` / `stateDescription`
- **4.1.3 ステータスメッセージ**: `liveRegion` でカメラ移動を通知

# 作ったもの

| 項目 | 内容 |
|---|---|
| 代替リスト | 12 スポットを順番・件数つきで読み上げ。行タップでカメラ移動＋吹き出し |
| ライブラリ領域 | カメラ移動・プロバイダ切替・コントラスト切替を `liveRegion` で通知 |
| 明示セマンティクス | 行に `contentDescription` と `stateDescription`、ボタンに操作名と現在ズーム |
| 高コントラスト | Okabe-Ito 系 4 色、ラベルは黒／白の高コントラスト側、輪郭 4dp |
| 操作ボタン | ズーム＋／−、上下左右パン。ズームは 3.0〜20.0 にクランプ |
| SDK 切替 | MapLibre ↔ Open Mobile Maps。切替時にカメラ位置を引き継ぎ |
| テスト | WCAG 計算・ラベル生成・ズーム／パンの 21 ケース（全 323 件中） |

データは Issue #19 の `SPOT_SEARCH_SPOTS`（東京周辺 12 件）と `SpotSearchController` を再利用しました。アクセシビリティ対応のためにスポットの定義を二重に持たないための判断です。

# 1. 代替リストとライブリージョン

TalkBack 利用者にとって、地図キャンバスをなぞってマーカーを探すのは現実的ではありません。そこで画面下部に、地図と同じ 12 件を並べたリストを常設します。

```kotlin
LazyColumn(
    modifier = Modifier.fillMaxWidth().weight(1f),
    verticalArrangement = Arrangement.spacedBy(4.dp),
) {
    itemsIndexed(SPOT_SEARCH_SPOTS, key = { _, spot -> spot.id }) { index, spot ->
        AccessibleSpotRow(
            spot = spot,
            index = index,
            total = SPOT_SEARCH_SPOTS.size,
            selected = controller.selectedId == spot.id,
            palette = palette,
            onClick = { onSpotClick(spot) },
        )
    }
}
```

行のラベルは「何件目か」「名称」「カテゴリ」「評価」「座標」「説明」「選択状態」を 1 文にまとめます。視覚 UI の都合で省略されがちな情報を、読み上げ側では落とさないのが狙いです。

```kotlin
internal fun accessibleSpotLabel(
    spot: Spot,
    index: Int,
    total: Int,
    selected: Boolean,
): String {
    val position = "緯度 ${formatAccessibleCoordinate(spot.position.latitude)}、" +
        "経度 ${formatAccessibleCoordinate(spot.position.longitude)}"
    val rating = String.format(Locale.US, "評価 %.1f", spot.rating)
    val state = if (selected) "選択中" else "未選択"
    return "${index + 1} / $total 件。${spot.name}。カテゴリ ${spot.category.label}。" +
        "$rating。$position。${spot.description}。$state"
}
```

実際の読み上げは次のようになります。

```text
1 / 12 件。カフェ・ド・ランブル。カテゴリ カフェ。評価 4.4。
緯度 35.6717、経度 139.7650。銀座の路地裏にある老舗喫茶。…。未選択
```

行には `contentDescription` と `stateDescription` を付けます。`stateDescription` を分けておくと、TalkBack が「選択中」を状態として読んでくれます。

```kotlin
Row(
    modifier = Modifier
        .clickable(onClickLabel = "地図の中心に表示", onClick = onClick)
        .semantics {
            contentDescription = label
            stateDescription = if (selected) "選択中" else "未選択"
        },
) { /* 視覚 UI */ }
```

ライブリージョンは、操作アナウンス用の `Text` に `liveRegion = Polite` を付けます。`Assertive` にすると割り込みが強すぎるため、カメラ移動のような連続操作は `Polite` が扱いやすいです。

```kotlin
Text(
    text = announcement,
    modifier = Modifier.semantics {
        liveRegion = LiveRegionMode.Polite
    },
)
```

行を選ぶと、カメラ移動と同時にアナウンスが更新されます。

```kotlin
fun focusSpot(spot: Spot) {
    controller.select(spot.id)
    val next = MapCameraPosition(
        position = spot.position,
        zoom = focusZoom(activeState.cameraPosition.zoom),
    )
    activeState.moveCameraTo(next, durationMillis = 650L)
    announcement = accessibleSpotAnnouncement(spot, next)
}
```

```kotlin
internal fun accessibleSpotAnnouncement(spot: Spot, camera: MapCameraPosition): String =
    "${spot.name}（${spot.category.label}）を選択しました。" +
        accessibleCameraDescription(camera)
```

これで「選んだ」「どこへ動いた」「いまのズームはいくつか」が、視覚に頼らず把握できます。

# 2. ピンチ不要のズーム・パン

地図操作をボタンに置き換えるとき、画面側にロジックを直書きすると境界値のテストが書けません。カメラ計算は純粋関数へ寄せました。

```kotlin
internal const val ACCESSIBLE_MIN_ZOOM = 3.0
internal const val ACCESSIBLE_MAX_ZOOM = 20.0
internal const val ACCESSIBLE_ZOOM_STEP = 0.75
internal const val ACCESSIBLE_PAN_FRACTION = 0.25

internal fun zoomCamera(
    camera: MapCameraPosition,
    delta: Double,
): MapCameraPosition {
    val nextZoom = (camera.zoom + delta)
        .coerceIn(ACCESSIBLE_MIN_ZOOM, ACCESSIBLE_MAX_ZOOM)
    return camera.copy(zoom = nextZoom)
}
```

パン量は「ズーム 0 のときの世界幅 360 度」を基準に、現在のズームで割ります。ズームインするほど 1 回の移動量が小さくなり、ボタン操作でも感覚が破綻しません。

```kotlin
internal fun panStepDegrees(zoom: Double): Double {
    val safeZoom = zoom.coerceIn(ACCESSIBLE_MIN_ZOOM, ACCESSIBLE_MAX_ZOOM)
    return 360.0 / 2.0.pow(safeZoom) * ACCESSIBLE_PAN_FRACTION
}

internal fun panCamera(
    camera: MapCameraPosition,
    direction: AccessiblePanDirection,
): MapCameraPosition {
    val step = panStepDegrees(camera.zoom)
    var latitude = camera.position.latitude
    var longitude = camera.position.longitude
    when (direction) {
        AccessiblePanDirection.UP -> latitude += step
        AccessiblePanDirection.DOWN -> latitude -= step
        AccessiblePanDirection.LEFT -> longitude -= step
        AccessiblePanDirection.RIGHT -> longitude += step
    }
    return camera.copy(
        position = GeoPoint(
            latitude = latitude.coerceIn(-ACCESSIBLE_MAX_LATITUDE, ACCESSIBLE_MAX_LATITUDE),
            longitude = normalizeLongitude(longitude),
        ),
    )
}
```

緯度は ±85 度でクランプし、経度は ±180 度へラップします。日付変更線をまたいでも `GeoPoint` に不正な経度が入らないようにするためです。

ボタン側は、見た目の記号（＋／−／矢印）と読み上げ名を分けます。

```kotlin
OutlinedButton(
    onClick = onZoomIn,
    modifier = Modifier
        .size(48.dp)
        .semantics {
            contentDescription = "地図を拡大"
            stateDescription = "現在のズーム ${formatAccessibleZoom(zoom)}"
        },
) {
    Text("＋")
}
```

44〜48dp のタップ領域を確保し、`contentDescription` には記号ではなく操作名を入れます。ズームボタンは現在値を `stateDescription` に載せることで、押した直後の値も読み上げ対象になります。

# 3. 高コントラストと色覚多様性

高コントラストモードでは、マーカーの塗り・輪郭・文字色・線幅・文字サイズをまとめて差し替えます。

```kotlin
internal fun accessibleCategoryColors(
    category: SpotCategory,
    highContrast: Boolean,
): AccessibleCategoryColors =
    if (highContrast) {
        when (category) {
            SpotCategory.CAFE -> AccessibleCategoryColors(
                fill = 0xFFE69F00.toInt(),
                label = 0xFF000000.toInt(),
                labelOutline = 0xFFFFFFFF.toInt(),
            )
            SpotCategory.PARK -> AccessibleCategoryColors(
                fill = 0xFF009E73.toInt(),
                label = 0xFF000000.toInt(),
                labelOutline = 0xFFFFFFFF.toInt(),
            )
            SpotCategory.MUSEUM -> AccessibleCategoryColors(
                fill = 0xFFCC79A7.toInt(),
                label = 0xFF000000.toInt(),
                labelOutline = 0xFFFFFFFF.toInt(),
            )
            SpotCategory.STATION -> AccessibleCategoryColors(
                fill = 0xFF0072B2.toInt(),
                label = 0xFFFFFFFF.toInt(),
                labelOutline = 0xFF000000.toInt(),
            )
        }
    } else {
        AccessibleCategoryColors(
            fill = category.color.toArgb(),
            label = 0xFFFFFFFF.toInt(),
            labelOutline = 0xFF000000.toInt(),
        )
    }
```

採用したのは、色覚多様性への配慮で知られる **Okabe-Ito 系**の 4 色です。カテゴリは色だけでなく、マーカー内の頭文字（珈・公・美・駅）とリストのカテゴリ表記でも区別できます。色が見分けにくい状況でも、文字と形が最後の砦になります。

高コントラスト時は輪郭を 2dp から 4dp へ太くし、マーカーの文字サイズも 12sp から 14sp へ上げます。

```kotlin
internal fun accessibleMapPalette(highContrast: Boolean): AccessibleMapPalette =
    if (highContrast) {
        AccessibleMapPalette(
            highContrast = true,
            panelBackground = 0xFFFFFFFF.toInt(),
            panelForeground = 0xFF000000.toInt(),
            mutedForeground = 0xFF000000.toInt(),
            selectedRowBackground = 0xFFFFD54F.toInt(),
            selectedRowForeground = 0xFF000000.toInt(),
            markerStroke = 0xFF000000.toInt(),
            markerStrokeWidthDp = 4f,
            markerLabelSizeSp = 14f,
        )
    } else {
        /* 標準パレット。輪郭 2dp / 12sp */
    }
```

# 4. WCAG 2.1 のコントラストをコードで測る

「高コントラストに見える」は主観なので、WCAG 2.1 の定義どおりに計算します。相対輝度は sRGB 各チャンネルを線形化してから、係数 0.2126 / 0.7152 / 0.0722 で合成します。

```kotlin
private fun linearizeChannel(channel: Int): Double {
    val srgb = (channel and 0xFF) / 255.0
    return if (srgb <= 0.04045) srgb / 12.92
    else ((srgb + 0.055) / 1.055).pow(2.4)
}

internal fun relativeLuminance(argb: Int): Double {
    val red = linearizeChannel((argb shr 16) and 0xFF)
    val green = linearizeChannel((argb shr 8) and 0xFF)
    val blue = linearizeChannel(argb and 0xFF)
    return 0.2126 * red + 0.7152 * green + 0.0722 * blue
}

internal fun contrastRatio(foreground: Int, background: Int): Double {
    val first = relativeLuminance(foreground)
    val second = relativeLuminance(background)
    val lighter = maxOf(first, second)
    val darker = minOf(first, second)
    return (lighter + 0.05) / (darker + 0.05)
}
```

判定は AAA（7:1）、AA（4.5:1）、AA 大文字（3:1）、未達の 4 段階です。

```kotlin
internal fun wcagContrastLevel(
    ratio: Double,
    largeText: Boolean = false,
): WcagContrastLevel = when {
    ratio >= 7.0 -> WcagContrastLevel.AAA
    ratio >= 4.5 -> WcagContrastLevel.AA
    largeText && ratio >= 3.0 -> WcagContrastLevel.AA_LARGE
    else -> WcagContrastLevel.FAIL
}
```

実測値は次のとおりです。

| 組み合わせ | コントラスト比 | 判定 |
|---|---:|---|
| 黒文字 / 白パネル | 21.00 | AAA |
| 補助文字 #555555 / 白 | 7.46 | AAA |
| 選択行の黒文字 / アンバー #FFD54F | 14.88 | AAA |
| カフェ: 黒文字 / #E69F00 | 9.32 | AAA |
| 公園: 黒文字 / #009E73 | 6.14 | AA |
| 美術館: 黒文字 / #CC79A7 | 6.86 | AA |
| 駅: 白文字 / #0072B2 | 5.19 | AA |
| 駅マーカー #0072B2 / 黒輪郭 | 4.05 | 非テキスト 3:1 を満たす |
| 参考: #777777 / 白 | 4.48 | 通常テキスト AA 未達 |

参考行のように、#777777 は「なんとなく読めそう」でも 4.5:1 に 0.02 足りません。ユニットテストではこの境界を明示的に固定しています。

```kotlin
@Test
fun midGrayIsBelowNormalTextAaThreshold() {
    val ratio = contrastRatio(0xFF777777.toInt(), white)
    assertEquals(4.478, ratio, 0.001)
    assertFalse(meetsWcagAa(ratio))
    assertTrue(meetsWcagAa(ratio, largeText = true))
}
```

# 5. MapLibre ↔ Open Mobile Maps の切り替え

プロバイダを切り替えても、カメラ位置は引き継ぎます。アクセシビリティ的には「表示エンジンが変わった」ことも読み上げる必要があるため、切替後にアナウンスを更新します。

```kotlin
LaunchedEffect(useOpenMobileMaps) {
    if (useOpenMobileMaps) {
        openMobileMapsState.moveCameraTo(mapLibreState.cameraPosition)
    } else {
        mapLibreState.moveCameraTo(openMobileMapsState.cameraPosition)
    }
    val provider = if (useOpenMobileMaps) "Open Mobile Maps" else "MapLibre"
    announcement = "$provider に切り替えました。カメラ位置は引き継いでいます。"
}
```

MapView は `if` で出し分けていますが、プロバイダごとに State を `remember` で保持しているため、切替時にカメラ・ズームが失われません。片方の State をもう片方へ `moveCameraTo` で写すだけです。

# 6. テストで固定したこと

新規テストは 21 ケースです。画面を起動せずに検証できるよう、WCAG 計算・ラベル生成・カメラ計算を `AccessibleMapLogic.kt` に分離しました。

- 相対輝度の 0 / 1 端点、黒白 21:1
- 同一色 1:1、コントラスト比の対称性
- #777777 が通常テキスト AA 未達、大文字 AA は通過
- AAA / AA / AA 大文字 / 未達の境界
- 高コントラスト 4 カテゴリのラベルが AA 以上
- マーカー塗りと黒輪郭が非テキスト 3:1 以上
- 高コントラスト時の線幅・文字サイズ・輪郭色の変化
- パネル文字・補助文字・選択行のコントラスト
- ズームの増減と 3.0〜20.0 クランプ
- 上下左右パンの符号、ズーム・方位・傾きの維持
- 高ズームほどパン量が小さい
- 緯度 ±85 度クランプ、経度の ±180 度ラップ
- ラベルの順番・件数・カテゴリ・評価・座標・選択状態
- カメラ説明の小数桁（座標 4 桁、ズーム 1 桁）

実行コマンドは次のとおりです。

```bash
ANDROID_HOME=/Users/saitoujou/Library/Android/sdk \
  ./gradlew :app:testDebugUnitTest :app:assembleDebug
```

結果は **BUILD SUCCESSFUL**、ユニットテストは既存分を含む **323 件すべて成功**（新規 21 件、失敗 0・スキップ 0）でした。

# 7. TalkBack での検証手順

実機での確認は、次の順に進める想定です。

1. **TalkBack を有効化**: 設定 → ユーザー補助 → TalkBack、または音量キー長押しのショートカット。
2. **画面を開く**: カタログ一覧から「Accessible Map」を開く（デモ ID: `accessible-map`）。
3. **上部バーをスワイプ**: 「アクセシブル地図」「OpenMobileMaps へ」「高コントラスト表示 オフ」「操作アナウンス」の順にフォーカスできるか。
4. **代替リストを下方向へスワイプ**: 各行が「1 / 12 件。カフェ・ド・ランブル。カテゴリ カフェ。評価 4.4。緯度…。未選択」と読むか。
5. **行をダブルタップ**: カメラが移動し、ライブリージョンが「…を選択しました。地図の中心 緯度…、ズーム…」と読むか。行の状態が「選択中」に変わるか。
6. **ズーム＋／−**: 記号ではなく「地図を拡大／縮小」と読むか。押下後の `stateDescription` が現在ズームを返すか。
7. **上下左右パン**: フォーカスを保ったままカメラが動き、アナウンスが更新されるか。
8. **高コントラスト ON**: マーカーの輪郭が太くなり、色が Okabe-Ito 系へ変わるか。スイッチの状態が「オン」と読まれるか。
9. **プロバイダ切替**: MapLibre ↔ Open Mobile Maps でカメラ位置が保たれ、切替が読み上げられるか。
10. **Accessibility Scanner**: 追加でタップ領域・ラベルの自動チェックを回す。

特に 4〜5 は、地図キャンバスではなくリスト側で完結するため、TalkBack のフォーカスが地図に吸われて迷子になる問題を避けられます。

# 8. 制約と今後

- 実機の TalkBack 読み上げ・ジェスチャーは未検証です。代表スクリーンショットはヘッドレスエミュレータで撮影済みで、高コントラスト表示と TalkBack のカットは実機撮影待ちです。
- Open Mobile Maps は OpenGL ES 3.2 対応の実機が必要で、エミュレータでは描画されない場合があります。
- 高コントラストモードはオーバーレイ（マーカー・パネル・吹き出し）が対象で、地図タイル自体の配色は切り替えていません。タイル側まで含めるなら、MapLibre のモノクロスタイル（MapTilerToner 系）との組み合わせが候補になります。
- 12 件の代替リストは固定データです。実運用では検索・カテゴリ絞り込みと組み合わせ、リストの件数変化もライブリージョンで通知する必要があります。

# まとめ

地図のアクセシビリティは「読み上げラベルを付ける」だけでは足りません。

- 地図キャンバスの外に **代替操作の一覧** を持つ
- 操作結果を **ライブリージョン** で返す
- **ピンチ・ドラッグなし** でズームとパンができる
- 色だけに依存せず、**太線・文字・高コントラスト配色** を併用する
- コントラストは感覚ではなく **WCAG 2.1 の式** で測り、テストで固定する

この 5 点を揃えると、視覚に頼らず地図の内容と現在位置を把握できる画面に近づきます。MapConductor の `MapCameraPosition` と `MapViewStateInterface` は純粋な値として扱えるため、カメラ計算を JVM テストへ切り出せるのも助かりました。

同じように「地図 + リスト + ボタン操作」を作る方の参考になれば幸いです。
