<!--
タイトル: 【Android】MapConductor で 3D 建物ビュー：チルト・ベアリングと連動する自作コンパス UI
タグ: Android, Kotlin, JetpackCompose, MapLibre, OpenMobileMaps, MapConductor
-->

# はじめに

MapConductor 1.3.1 で、地図の**チルト（傾き）**と**ベアリング（回転）**を操作し、現在のベアリングに合わせて針が回る**自作コンパス**を載せたデモ画面 `TiltCompassScreen.kt` を作りました。

- チルト 0〜60° / ベアリング 0〜360° のスライダー
- ベアリングに連動して回転する Compose 製コンパス（タップで北向き・チルト 0° へアニメーション復帰）
- 「2D 真上」「3D 俯瞰（東京駅・丸の内）」「90° 回転」プリセット
- MapLibre の **fill-extrusion（3D 建物）** 表示と、Open Mobile Maps のラスター表示の比較
- MapLibre ↔ Open Mobile Maps の切り替えとカメラ引き継ぎ

<!-- スクリーンショット: 代表カットは screenshots/demo-tilt-compass.png（ヘッドレスエミュレータ）。Open Mobile Maps と未撮影カットは実機撮影待ち。 -->
![画面全体（MapLibre、3D 俯瞰プリセット・エミュレータ撮影）](screenshots/demo-tilt-compass.png)

> このスクリーンショットはヘッドレスエミュレータ（MapLibre）で撮影しました。Open Mobile Maps 版と未撮影カットは OpenGL ES 3.2 対応の実機で撮影してください。

完成コード: https://github.com/saitojo1106/mapconductor-prc
画面本体: `app/src/main/java/com/example/mapconductorprc/demos/TiltCompassScreen.kt`
角度計算のテスト: `app/src/test/java/com/example/mapconductorprc/demos/TiltCompassTest.kt`

:::note info
このドラフトの時点で、ビルド（`:app:assembleDebug`）とユニットテスト（`:app:testDebugUnitTest`、本記事の追加分13件を含む）は成功しています。一方で実機のスクショと、Open Mobile Maps の擬似チルトの見え方は未取得です。「1.3.1 の AAR で確認できたこと」と「実機で確かめること」を分けて書いています。
:::

# 画面の構成

| 要素 | 内容 |
|---|---|
| 上部パネル | プロバイダ名、実測チルト / ベアリング / ズーム、チルト表現の種別、建物表示の種別、要求値→実測値 |
| コンパス | 96dp の円形ボタン。針は `-bearing` 回転。タップで `bearing = 0, tilt = 0` へ 700ms アニメーション |
| チルトスライダー | 0〜60°、5° 刻み（`steps = 11`） |
| ベアリングスライダー | 0〜360°、15° 刻み（`steps = 23`） |
| プリセット | 「2D 真上」「3D 俯瞰（東京駅・丸の内）」「90° 回転」 |
| プロバイダ切り替え | MapLibre ↔ Open Mobile Maps（カメラ位置・チルト・ベアリングを引き継ぎ） |
| 3D 建物 ON/OFF | MapLibre のみ。OpenFreeMap Liberty（fill-extrusion あり）と OsmBrightJa を切り替え |
| マーカー | 東京駅・丸ビル・KITTE。タップで吹き出し |

プリセットの定義は次のとおりです。

```kotlin
internal val TILT_PRESETS: List<TiltPreset> = listOf(
    TiltPreset(id = "top-down", label = "2D 真上", zoom = 15.5, tilt = 0.0, bearing = 0.0),
    TiltPreset(
        id = "marunouchi-3d",
        label = "3D 俯瞰（東京駅・丸の内）",
        zoom = 16.0,
        tilt = 55.0,
        bearing = 0.0,
    ),
)
```

「3D 俯瞰」は東京駅をターゲットに `tilt = 55°`、`bearing = 0°` を指定します。チルトを付けるとカメラはターゲットの南側（有楽町側）に下がり、丸の内のビル群を北向きに見上げる構図になります。

# 使った API（1.3.1 で確認したもの）

## `MapCameraPosition` と `moveCameraTo`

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

カメラ操作は前回の記事と同じく `MapViewStateInterface` の共通 API に寄せています。

```kotlin
fun moveCameraTo(cameraPosition: MapCameraPosition, durationMillis: Long? = 0)
```

`durationMillis` が `0L` または `null` なら瞬間移動、`> 0` なら `animateCamera` です。スライダーは追従性を優先して `0L`、プリセットとコンパス復帰はアニメーションさせています。

`cameraPosition` は Compose の `MutableState` 裏付けなので、コンポーザブル内で読むだけでカメラが動くたびに再コンポーズされます。本画面のコンパス・スライダー・数値表示はすべてこの値から描いています。

## 3D 建物はスタイル次第

MapConductor の `MapLibreDesign` プリセット（`OsmBrightJa` など）が参照する `tile.openstreetmap.jp` の osm-bright-ja には **`fill-extrusion` レイヤーがありません**。スタイル JSON を確認すると `fill-extrusion` は 0 件で、チルトしても建物は平らなポリゴンのままです。

そこで本画面では、公開スタイル JSON を渡せる `MapLibreDesign` のコンストラクタを使い、3D 建物を持つスタイルをカスタム登録しています。

```kotlin
private val MAPLIBRE_3D_DESIGN = MapLibreDesign(
    id = "openfreemap-liberty-3d",
    styleJsonURL = "https://tiles.openfreemap.org/styles/liberty",
    attributionRules = listOf(
        AttributionRule(attribution = "© OpenStreetMap contributors / OpenFreeMap"),
    ),
)
```

```kotlin
LaunchedEffect(use3dBuildings) {
    mapLibreState.mapDesignType =
        if (use3dBuildings) MAPLIBRE_3D_DESIGN else MapLibreDesign.OsmBrightJa
}
```

`mapDesignType` は実行中に差し替え可能です（ダークモードの記事で使ったのと同じ仕組み）。スタイルはネットワーク越しに取得するため、オフラインで確認したいときは「3D 建物 OFF」で OsmBrightJa に落とせます。なお、OpenFreeMap の利用条件・帰属表示は利用時に最新の情報を確認してください。

# コンパス UI の実装

## 針の角度は `-bearing`

MapLibre / Mapbox 系の `bearing` は「地図の上端が向いている方位」です。`bearing = 90°` なら東が上を向くので、北は画面の左を向きます。Compose の `rotate` は時計回りが正なので、針の回転角は `-bearing` を 0〜360 に正規化した値になります。

```kotlin
internal fun normalizeBearing(degrees: Double): Double {
    if (!degrees.isFinite()) return 0.0
    return degrees.mod(360.0)   // -90 → 270
}

internal fun compassNeedleRotation(bearing: Double): Float =
    normalizeBearing(-normalizeBearing(bearing)).toFloat()
```

`Double.mod` は除数の符号に合わせるため、負の角度でも 0〜360 に収まります（`%` だと `-90 % 360 = -90` になります）。`bearing = 90` → 針 270°、`bearing = 180` → 針 180° という対応をテストで固定しています。

## Canvas で針を描く

円・目盛り・針は `Canvas` で描き、針だけを `rotate` で回します。

```kotlin
rotate(degrees = needleRotation, pivot = center) {
    val northPath = Path().apply {
        moveTo(center.x, center.y - radius * 0.72f)
        lineTo(center.x + radius * 0.20f, center.y)
        lineTo(center.x, center.y + radius * 0.06f)
        lineTo(center.x - radius * 0.20f, center.y)
        close()
    }
    drawPath(path = northPath, color = northColor)   // 赤 = 北
}
```

タップ時は現在のカメラを `copy` して、ベアリングとチルトだけを戻します。位置とズームは保たれます。

```kotlin
val target = camera.copy(bearing = 0.0, tilt = 0.0)
activeState.moveCameraTo(target, durationMillis = 700L)
```

# スライダーとジェスチャの同期

スライダーの値をそのまま `cameraPosition` から導くと、`optimisticCameraUpdate = false`（両プロバイダの既定）のあいだに値が巻き戻って、ドラッグが引っかかって見えます。そこで**ドラッグ中はローカル State を正**にし、離したときとジェスチャ操作時にカメラ値へ同期**します。

```kotlin
LaunchedEffect(useOpenMobileMaps, camera.tilt, camera.bearing) {
    if (!isSliding) {
        tiltSlider = camera.tilt.toFloat()
        bearingSlider = camera.bearing.toFloat()
    }
}
```

```kotlin
Slider(
    value = tiltSlider,
    onValueChange = { value ->
        isSliding = true
        tiltSlider = value
        applyCamera(tilt = value.toDouble(), bearing = bearingSlider.toDouble(), zoom = camera.zoom, animate = false)
    },
    onValueChangeFinished = {
        isSliding = false
    },
    valueRange = 0f..MAX_TILT_DEGREES.toFloat(),
    steps = 11,
)
```

離したあとは次のカメライベントで `LaunchedEffect` が実測値へ同期します。

`normalizeTilt` は 0〜60° に `coerceIn` するので、スライダー以外の経路（将来の `tilt < 0` の指定など）でも画面側の上限を守れます。ベアリングは `normalizeBearing` で 0〜360 に正規化してからプロバイダへ渡します。

「90° 回転」は現在値を基準に時計回りへ回します。

```kotlin
bearing = rotateBearingBy(camera.bearing, 90.0)
```

# MapLibre と Open Mobile Maps の 3D / チルト挙動差

1.3.1 の AAR を確認した範囲では、同じ `MapCameraPosition(tilt = ...)` でも表現方法が違います。

| 項目 | MapLibre | Open Mobile Maps |
|---|---|---|
| チルトの表現 | ネイティブカメラの `pitch` | ビューを X 軸まわりに回す擬似表現（`OpenMobileMapsTiltEmulation`） |
| 建物 | スタイルに `fill-extrusion` があれば立体表示 | ラスタータイルなので立体化なし |
| 正のチルトの扱い | `tilt` をそのまま pitch に変換 | 中心・ズームは動かさず、見た目だけ傾ける |
| 負のチルト | Google Maps 系の「カメラ位置」解釈でターゲットを前進 | 同じ定数（距離スケール `1.83`、最大チルト `60°` でのズームオフセット `-0.9`）で同じ解釈 |
| 読み戻し | ネイティブの pitch を論理カメラへ変換 | 内部の `logicalTilt` をそのまま返す |

Open Mobile Maps の `readLogicalCamera()` は内部の `logicalTilt` を使って `restoreLogicalCamera` を通すため、**要求したチルトは数値としてはそのまま読み戻ります**。差が出るのは見た目です。画面では「要求値 → 実測値」と「チルト: 疑似（ビューを X 軸回転）」のラベルを出して、数値が一致していても絵が違うことを確認できるようにしました。

<!-- TODO: 同じカメラ（tilt 55 / bearing 0）で両プロバイダを撮影し、見え方の差を確定させる -->
> 📷 未撮影（実機撮影待ち）: Open Mobile Maps（同一カメラ、ラスター + 擬似チルト） （予定ファイル: `screenshots/issue-21-tilt-compass-openmobilemaps.png`）

正のチルトでは Open Mobile Maps の中心座標・ズームは変わらないので、カメラを引き継いだときに「位置は同じなのに画角が違う」ように見えます。これは仕様差として受け入れるのがよさそうです。

なお、Open Mobile Maps は OpenGL ES 3.2 対応の実機が必要です。エミュレータでは真っ白になるため、比較スクショは実機で撮る前提にしています。

# テスト

角度計算とプリセットの不変条件を JUnit4 で固定しました（13件）。

- `normalizeBearing`：0 / 360 / 450 / 725、負値（-90 → 270、-450 → 270）、NaN・Infinity → 0
- `normalizeTilt`：負値 → 0、60 超 → 60、NaN → 0
- `compassNeedleRotation`：0 → 0、90 → 270、180 → 180、270 → 90、-90 → 90、405 → 315、全周で 0〜360 に収まる
- `rotateBearingBy`：350 + 90 → 80、270 + 90 → 0、負値のラップ
- プリセット：2件の id、2D が tilt/bearing 0、3D が tilt 55 / bearing 0、チルトとベアリングが正規化済み

```sh
ANDROID_HOME=/Users/saitoujou/Library/Android/sdk \
  ./gradlew :app:testDebugUnitTest :app:assembleDebug
```

# ハマりどころ

- **`EARTH_RADIUS_METERS` の重複でビルドが落ちることがありました。** 並行開発した複数ブランチをマージした直後、`private const val EARTH_RADIUS_METERS` と `distanceMetersBetween` が同じパッケージ内で重複し、`Conflicting declarations` になります。Kotlin のトップレベル宣言は `private` でもパッケージ単位で衝突するため、作業前に `git pull`（または `origin/main` のマージ）で最新の解消コミットを取り込んでください。
- **`bearing` を負値のまま渡さない。** 表示もプロバイダへの受け渡しも想定外の値になります。`normalizeBearing` を通します。
- **チルトの上限は画面側でも 0〜60° に抑える。** ライブラリ側にも最大 60° の定数があります。
- **3D 建物スタイルはネットワーク依存。** スタイル JSON とタイルが取れないと地図が空になります。デモでは「3D 建物 OFF」で `OsmBrightJa` に戻せるようにしています。
- **カタログ登録は別コミット。** この画面は `CatalogScreen.kt` を触らない制約で実装しているため、一覧への追加はカタログ側の変更で行います。

# スクショ差し込みリスト

- [x] `screenshots/demo-tilt-compass.png` — 3D 俯瞰プリセット（MapLibre、建物が立っている）（エミュレータ撮影済み）
- [ ] `screenshots/issue-21-tilt-compass-openmobilemaps.png` — 同一カメラの Open Mobile Maps（ラスター + 擬似チルト）
- [ ] `screenshots/issue-21-tilt-compass-compass-reset.png` — コンパスタップ後の北向き・チルト 0°
- [ ] `screenshots/issue-21-tilt-compass-bearing-90.png` — 90° 回転後の針と地図
- [ ] `screenshots/issue-21-tilt-compass-3d-off.png` — 3D 建物 OFF（OsmBrightJa）との比較

# 実機での記録表（未計測）

| 操作 | プロバイダ | 要求 tilt / bearing | 実測 tilt / bearing | 見え方のメモ |
|---|---|---|---|---|
| 2D 真上 | MapLibre | 0 / 0 | TODO | 建物は平面 |
| 3D 俯瞰 | MapLibre | 55 / 0 | TODO | fill-extrusion で立体 |
| 3D 俯瞰 | Open Mobile Maps | 55 / 0 | TODO | ラスター、擬似チルト |
| 90° 回転 | MapLibre | 55 / 90 | TODO | 針が 270° を指す |
| コンパスタップ | 両方 | 0 / 0 | TODO | 700ms で復帰 |
| スライダー操作 | 両方 | 任意 | TODO | ドラッグ中に値が巻き戻らないか |

# まとめ

- コンパスの針は `-bearing` を 0〜360 に正規化して `rotate` するだけで、地図の回転に自然に追従します。
- スライダーは「ドラッグ中はローカル State、離したらカメラ値へ同期」にすると、`optimisticCameraUpdate = false` のプロバイダでも操作感が破綻しません。
- MapLibre の 3D 建物はスタイルの `fill-extrusion` 次第です。`OsmBrightJa` には無いため、カスタムスタイルを渡すか、3D を諦めるかの選択になります。
- Open Mobile Maps のチルトは擬似表現ですが、論理カメラとしては要求値がそのまま読み戻るため、プロバイダ切り替え時のカメラ引き継ぎは成立します。

# 参考

- [MapConductor](https://github.com/MapConductor)
- [MapConductor: android-for-openmobilemaps（OpenMobileMapsTiltEmulation.kt, tag 1.3.1）](https://github.com/MapConductor/android-for-openmobilemaps/blob/1.3.1/src/main/java/com/mapconductor/openmobilemaps/OpenMobileMapsTiltEmulation.kt)
- [OpenFreeMap](https://openfreemap.org/)
- [MapLibre Style Spec: fill-extrusion](https://maplibre.org/maplibre-style-spec/layers/#fill-extrusion)
