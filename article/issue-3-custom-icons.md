<!--
タイトル: 【Android】MapConductor 1.3.1 のカスタムマーカーアイコンを試す（core 標準アイコンと icons モジュール）
タグ: Android, Kotlin, JetpackCompose, MapLibre, MapConductor
-->

# はじめに

前の記事では、MapConductor で「地図に載せるもの」をプロバイダ非依存に書いて、MapLibre と Open Mobile Maps を切り替えました。今回はその続きとして、マーカーの**見た目**を駅ごとに差し替えて比べてみます。

MapConductor 1.3.1 で使えるカスタムアイコンは大きく2系統あります。

- `core` モジュール標準のアイコン（`ColorDefaultIcon`、`DrawableDefaultIcon`、`ImageDefaultIcon`、`ImageIcon`）
- `icons` モジュール（`CircleIcon`、`FlagIcon`、`PinGlyphIcon`、`RoundInfoBubbleIcon`、`RightTailInfoBubbleIcon`）

本記事では、このうち実際に配置した6種類を東京駅周辺の6駅に割り当てるサンプル画面 `CustomIconsScreen.kt` を作り、タップ時の吹き出し（`InfoBubble`）のスタイル変更とあわせて、プロバイダ間での見え方の違いを確かめる観点まで整理します。

<!-- スクリーンショット: 代表カットは screenshots/demo-custom-icons.png（ヘッドレスエミュレータ）。Open Mobile Maps と未撮影カットは実機撮影待ち。 -->

# 結論：駅ごとに使ったアイコン

| 駅 | アイコン | モジュール | 描画の元 | アンカー（既定値） |
|---|---|---|---|---|
| 東京駅 | `ColorDefaultIcon`（ラベル付き） | `core` | 標準ピン＋Canvas | 下端中央寄り（`infoAnchor` は `(0.5, 0)`） |
| 神田駅 | `CircleIcon` | `icons` | Canvas の円・リング | **左中央 `(0, 0.5)`** |
| 秋葉原駅 | `FlagIcon` | `icons` | Canvas の旗と旗竿 | 旗竿の付け根 `(0.176, 0.91)` |
| 大手町駅 | `PinGlyphIcon`（自作グリフ） | `icons` | 標準ピン＋SVG path のグリフ | 下端中央寄り |
| 日本橋駅 | `RoundInfoBubbleIcon` | `icons` | 丸い吹き出し＋Drawable＋ラベル | `(0.5, 1.0)` |
| 有楽町駅 | `ImageIcon`（自作 vector drawable） | `core` | 自作ベクタ drawable | 下端中央 `(0.5, 1.0)`（指定） |

「Compose で描くアイコン」と言われますが、1.3.1 の実装を見ると最終的にはどれも Canvas / Paint で描いて `BitmapIcon` に変換し、プロバイダ側の描画レイヤーに渡す形です。画面上の Compose ノードとして追随するわけではなく、プロパティのハッシュをキーにした Bitmap キャッシュもライブラリ側にあります。だからこそ、アイコンは `remember` で一度だけ作って再利用するのが前提になります（後述）。

# 依存関係：`icons` は BOM 1.3.1 に含まれます

まず「使いたいモジュールが 1.3.1 の BOM に入っているか」を確認しました。`com.mapconductor:mapconductor-bom:1.3.1` の POM の `dependencyManagement` に `com.mapconductor:icons:1.3.1` が含まれていて、バージョンを個別に書かずに済みます。

```toml:gradle/libs.versions.toml
[libraries]
mapconductor-bom = { group = "com.mapconductor", name = "mapconductor-bom", version.ref = "mapconductorBom" }
mapconductor-core = { group = "com.mapconductor", name = "core" }
mapconductor-compose = { group = "com.mapconductor", name = "compose" }
mapconductor-icons = { group = "com.mapconductor", name = "icons" }
```

```kotlin:app/build.gradle.kts
dependencies {
    implementation(platform(libs.mapconductor.bom))
    implementation(libs.mapconductor.core)
    implementation(libs.mapconductor.compose)
    implementation(libs.mapconductor.icons)
    // 以降、プロバイダ側（for-maplibre / for-openmobilemaps）は既存のまま
}
```

解決後の確認コマンドでも、アイコンは BOM の制約（constraint）で 1.3.1 にそろっています。

```bash
./gradlew :app:dependencyInsight --dependency com.mapconductor:icons --configuration debugRuntimeClasspath
# com.mapconductor:icons:1.3.1 (by constraint)
```

# 全体の組み立て方

地図の出し方とプロバイダ切り替えは、前記事の `HelloMapScreen.kt` と同じ方式です。新しいのは「駅ごとにアイコンを差し替える」と「吹き出しの見た目」だけです。

```kotlin:CustomIconsScreen.kt（要点のみ）
private class StationSpec(
    val info: StationInfo,          // 駅名、使った API 名、メモ、吹き出しのアクセント色
    val position: GeoPoint,
    val icon: MarkerIconInterface,  // 駅ごとに違うアイコン
)

// アイコンは Bitmap 化してキャッシュされるので、remember で一度だけ作る
val markers = remember(defaultMarkerDrawable, stationPinDrawable) {
    val specs = listOf(StationSpec(/* 東京駅 … ColorDefaultIcon */), /* … */)
    specs.map { spec ->
        StationMarker(
            spec = spec,
            state = MarkerState(
                position = spec.position,
                id = spec.info.id,
                icon = spec.icon,
                onClick = { selectedMarker = it },
            ),
        )
    }
}

// 地図に載せるものはプロバイダに関係なく一度だけ書く（前記事と同じ）
val mapContent: @Composable MapViewScope.() -> Unit = {
    markers.forEach { station -> Marker(station.state) }
    selectedMarker?.let { marker -> /* InfoBubble（後述） */ }
}
```

プロバイダ切り替えとカメラ引き継ぎ（`LaunchedEffect` で `moveCameraTo()`）は `HelloMapScreen.kt` のコピーで、ここでも1行も変えていません。

# 駅ごとのアイコン

## 東京駅：`ColorDefaultIcon`（ラベル付き標準ピン）

標準のピンを、色・縁・ラベルだけ差し替える最も素直な方法です。`DefaultMarkerIcon` はこれの別名です。

```kotlin
icon = ColorDefaultIcon(
    fillColor = Color(0xFFE60012),
    strokeColor = Color.White,
    strokeWidth = 2.dp,
    scale = 1.15f,
    label = "東京",
    labelTextColor = Color.White,
    labelTextSize = 15.sp,
    labelStrokeColor = Color.Black,
),
```

ラベルが長いとピンからはみ出すので、`labelTextSize` を少し下げています（既定は 18sp）。

## 神田駅：`CircleIcon` / 秋葉原駅：`FlagIcon`（icons モジュール）

どちらも塗り色と縁の色・太さ、`iconSize` のようなパラメータで見た目を変えます。

```kotlin
// 神田駅
icon = CircleIcon(
    fillColor = Color(0xFF1976D2),
    strokeColor = Color.White,
    strokeWidth = 2.dp,
    iconSize = 36.dp,
)

// 秋葉原駅
icon = FlagIcon(
    fillColor = Color(0xFFFF8C00),
    strokeColor = Color.White,
    strokeWidth = 1.5.dp,
    iconSize = 40.dp,
),
```

ただし2つの落とし穴があります。

- `CircleIcon` のアンカーは `(0.0, 0.5)`（左中央）です。座標の真下に来るのではなく、**アイコンが座標の右側に寄って表示されます**。
- `FlagIcon` は旗竿の付け根 `(0.176, 0.91)` がアンカーなので、旗の左下あたりが座標に合います。

これはバグではなく仕様のようですが、スクショで見るまで気づきにくいので、プロバイダ比較の筆頭チェック項目です。

## 大手町駅：`PinGlyphIcon` に自作グリフを入れる

`PinGlyphIcon` は、標準ピンの中に単色のシンボル（グリフ）を描くためのアイコンです。グリフは `MapIconGlyph(id, pathData)` で渡せます。ライブラリには病院の十字（`CommonMapIcons.hospital`）が同梱されていますが、今回は電車のシルエットを自作してみました。

```kotlin
// 24x24 viewBox の単色シルエット。id は小文字英数字と . / _ のみ
private val TRAIN_GLYPH = MapIconGlyph(
    id = "demo.train",
    pathData = "M6 21 L6 7 L9 3 L15 3 L18 7 L18 21 L15 21 L15 18 L9 18 L9 21 Z",
)

icon = PinGlyphIcon(
    glyph = TRAIN_GLYPH,
    fillColor = Color(0xFF2E7D32),
    glyphColor = Color.White,
    strokeColor = Color.White,
    strokeWidth = 2.dp,
    scale = 1.1f,
),
```

`pathData` は SVG のパス記法がそのまま渡せます（内部で `PathParser` が変換）。まずは `M` / `L` / `Z` だけの多角形で始めるのが安全です。自作グリフは「意味だけを持ち、形・色・アンカーはコンテナ側が担当する」という分担になっているので、同じグリフを色違いで使い回せます。

## 日本橋駅：`RoundInfoBubbleIcon`（吹き出し型アイコン自体）

アイコン自体が丸い吹き出しになっていて、小さなアイコンとラベルが同梱された形です。第1引数に `Drawable` が必要なため、`LocalContext` で取得します。サンプルでは core が持つ既定マーカーの drawable を流用しました（ライブラリ自身の Preview でも同じ流用をしています）。

```kotlin
val defaultMarkerDrawable = remember(context) {
    ContextCompat.getDrawable(context, com.mapconductor.core.R.drawable.default_marker)
}

icon = if (defaultMarkerDrawable != null) {
    RoundInfoBubbleIcon(
        iconDrawable = defaultMarkerDrawable,
        label = "日本橋",
        fillColor = Color.White,
        iconSize = 32.dp,
    )
} else {
    ColorDefaultIcon(fillColor = Color(0xFF37474F), label = "日本橋") // 取得できない場合の代替
},
```

## 有楽町駅：`ImageIcon` に自作ベクタ drawable を渡す

`core` 側の `ImageIcon` は drawable 全体をそのままアイコンにします。今回は `res/drawable/ic_demo_station_pin.xml` に自作のベクタ（ピンの外形＋白いダイヤ）を置き、下端中央をアンカーにしました。

```xml:app/src/main/res/drawable/ic_demo_station_pin.xml
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="48dp"
    android:height="48dp"
    android:viewportWidth="24"
    android:viewportHeight="24">
    <path
        android:fillColor="#FFC107"
        android:pathData="M12,2C7.6,2 4,5.6 4,10c0,5.6 8,12 8,12s8,-6.4 8,-12c0,-4.4 -3.6,-8 -8,-8z" />
    <path
        android:fillColor="#FFFFFF"
        android:pathData="M12,6.5L15,10L12,13.5L9,10z" />
</vector>
```

```kotlin
icon = ImageIcon(
    stationPinDrawable,
    iconSize = 40.dp,
    anchor = Offset(0.5f, 1.0f),     // アイコン下端中央が座標に合う
    infoAnchor = Offset(0.5f, 0f),   // 吹き出しは上端から
),
```

## 使わなかった API（1.3.1 に存在は確認済みです）

同じ検証でソースを確認しましたが、画面が混むため配置しなかったものです。実務では用途に応じて選んでよいはずです。

- `DrawableDefaultIcon`（`core`）：標準ピンの中に drawable を敷きつめる版。上の `ImageIcon` と違い、ピンの輪郭は標準のまま中身だけ差し替えます。
- `ImageDefaultIcon`（`core`）：Drawable の代わりに Bitmap をピンの中に敷く版。
- `RightTailInfoBubbleIcon`（`icons`）：`RoundInfoBubbleIcon` の兄弟で、ラベルと補足文（snippet）を持つカード型。右寄りの尻尾が付きます。

# スタイル付き `InfoBubble`

タップ時の吹き出しは、標準の `InfoBubble` にパラメータと中身の Composable を渡す形です。今回は「選ばれた駅のアクセント色で枠を変える」ことにしました。

```kotlin
InfoBubble(
    marker = marker,
    bubbleColor = Color.White,
    borderColor = info?.accentColor ?: Color.Black, // 駅ごとのアクセント色
    borderWidth = 2.dp,
    contentPadding = 14.dp,
    cornerRadius = 12.dp,   // 既定 4.dp から丸みを増やす
    tailSize = 10.dp,       // 既定 8.dp から少し大きく
) {
    Column(modifier = Modifier.width(220.dp)) {
        Text(info.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        Text(info.iconApi, color = info.accentColor, fontWeight = FontWeight.Bold) // 使った API 名
        Text(info.note)
        Text(/* 緯度経度 */)
    }
}
```

吹き出しの中身は通常の Compose なので、駅名・API名・メモ・座標のような情報をそのまま並べられます。真下（座標）に付く接続位置はアイコンごとの `infoAnchor` に依存します。この検証では次の点がプロバイダ間でずれる可能性があります。

- `CircleIcon` は `infoAnchor` が中央 `(0.5, 0.5)` のため、吹き出しの尻尾の先が円の中心を指します。
- `FlagIcon` は `(0.5, 0)`（旗の上端側）のため、尻尾の向きが他の駅と変わります。
- `RoundInfoBubbleIcon` は `(0.5, 1.0)` と下端寄りなので、吹き出しとアイコンが重なりやすくなります。

# プロバイダ間で見比べるポイント

スクショを撮ったら、次の観点で MapLibre と Open Mobile Maps を比べます。

| 観点 | 見方 |
|---|---|
| アンカーの解釈 | `CircleIcon` の「右に寄る」表示や、`FlagIcon` の旗竿位置が、両プロバイダで同じか |
| ズームと滲み | Bitmap 化されたアイコンは、ズームしたときに密度の扱いの差で滲み方が変わるか |
| ラベルの可読性 | 東京駅ピンの「東京」ラベルと、日本橋駅ピルの文字がつぶれていないか |
| 吹き出しの接続 | アイコン種別ごとに尻尾の先がどこを指すか（`infoAnchor` の差） |
| 当たり判定 | アイコンの矩形で判定されるため、アンカーがずれたアイコンはタップ位置もずれるか |
| 吹き出しが画面端ではみ出さないか | 画面端の駅で吹き出しが寄せられるか、隠れるか |

:::note info
Open Mobile Maps のスクショは、前記事のとおり OpenGL ES 3.2 対応端末（実機）で撮る必要があります。Mac のエミュレータでは地図もアイコンも真っ白になりますが、マーカーのタップと吹き出しは動いてしまうので、スクショの確認は実機で行ってください。
:::

# スクショ

<!-- スクリーンショット: 代表カットは screenshots/demo-custom-icons.png（ヘッドレスエミュレータ）。Open Mobile Maps と未撮影カットは実機撮影待ち。 -->
![カスタムアイコン一覧（MapLibre・エミュレータ撮影）](screenshots/demo-custom-icons.png)

> このスクリーンショットはヘッドレスエミュレータ（MapLibre）で撮影しました。Open Mobile Maps 版と未撮影カットは OpenGL ES 3.2 対応の実機で撮影してください。

> 📷 未撮影（実機撮影待ち）: カスタムアイコン一覧（Open Mobile Maps） （予定ファイル: `screenshots/issue3-custom-icons-openmobilemaps.png`）

> 📷 未撮影（実機撮影待ち）: 東京駅をタップした吹き出し（MapLibre） （予定ファイル: `screenshots/issue3-custom-icons-info-bubble-maplibre.png`）

> 📷 未撮影（実機撮影待ち）: 秋葉原駅をタップした吹き出し（Open Mobile Maps） （予定ファイル: `screenshots/issue3-custom-icons-info-bubble-openmobilemaps.png`）

# ハマりどころ・注意

- **`icons` モジュールのアイコンも最終的には Bitmap です。** `CircleIcon` / `FlagIcon` などは Canvas で描いて `BitmapIcon` に変換し、プロパティのハッシュでキャッシュします。同じ見た目のアイコンは同一インスタンスを再利用し、`remember` で一度だけ作るのが安全です（毎回作り直すとキャッシュが効かず、再描画も増えます）。
- **`CircleIcon` のアンカーは左中央です。** 「座標の右に寄る」表示になる点は、図形の位置ずれに見えるので注意してください。
- **`RoundInfoBubbleIcon` / `RightTailInfoBubbleIcon` には `Drawable` の実体が必要です。** `ContextCompat.getDrawable()` で取得し、`remember` のキーにしています。取得できない場合の代替（`ColorDefaultIcon`）もサンプルに入れてあります。
- **地域別グリフパックは BOM 1.3.1 には入っていません。** GitHub には `android-icons-jp` / `android-icons-us` / `android-icons-weather` というリポジトリもありますが、2026年12月時点で Maven Central の `com.mapconductor` アーティファクト一覧には `icons` しかなく、BOM からは引けませんでした。日本語圏向けの記号を使いたい場合は自作グリフ（`MapIconGlyph`）が現実解です。
- **この画面は `CatalogScreen` に登録済みです**（デモ ID: `custom-icons`）。カタログ一覧から開けます。

# 動作確認

```bash
./gradlew :app:assembleDebug
# BUILD SUCCESSFUL
```

- 追加した依存：`com.mapconductor:icons`（BOM 1.3.1 の制約で解決、バージョン直書きなし）
- 追加したファイル：`CustomIconsScreen.kt`、`res/drawable/ic_demo_station_pin.xml`、本記事ドラフト
- 編集していないファイル：`MainActivity.kt`、`HelloMapScreen.kt`

# まとめ

- 1.3.1 では、`core` の標準アイコン系と `icons` モジュールの描画系アイコンを、同じ `MarkerState(icon = ...)` の差し替えだけで切り替えられました。プロバイダを替えても、アイコンの定義はそのままです。
- 差が付くのは「見た目」だけではなく、アンカーと `infoAnchor` によって**座標との位置関係と吹き出しの接続位置**まで変わる点です。ここはプロバイダをまたいで実機スクショで確かめる価値があります。
- 自作グリフ（`MapIconGlyph`）と自作 drawable（`ImageIcon`）が使えるので、ライブラリ同梱の形に寄せなくても、アプリ独自の駅アイコンを作れます。

# 参考リンク

- [MapConductor: Marker Icons](https://docs-android.mapconductor.com/core/marker-icons)
- [MapConductor: Icons (Experimental)](https://docs-android.mapconductor.com/experimental/icons/)
- [MapConductor: Marker](https://docs-android.mapconductor.com/components/marker)
- [MapConductor: InfoBubble](https://docs-android.mapconductor.com/components/infobubble)
- [MapConductor/android-icons](https://github.com/MapConductor/android-icons)
- [com.mapconductor:icons:1.3.1（Maven Central）](https://central.sonatype.com/artifact/com.mapconductor/icons/1.3.1)
