<!--
タイトル: 【Android】MapConductor BOM を安全にアップグレードする ― Version Catalog の読み方・壊れやすい依存・1.3.1 → 1.5.0 の検証記録
タグ: Android, Kotlin, JetpackCompose, Gradle, MapConductor, MapLibre
-->

# はじめに

MapConductor は `mapconductor-bom` を `platform()` で読み、各モジュールのバージョンを BOM に一任する構成のライブラリです。このリポジトリも `gradle/libs.versions.toml` の `mapconductorBom = "1.3.1"` だけを変える形で運用しています。

一見、アップグレードは 1 行の変更で終わります。実際、筆者の環境では **1.3.1 → 1.5.0 に上げても `assembleDebug` とユニットテスト 290 件はそのまま通りました**。ただし、その過程で **BOM の外側にある MapLibre や Google Play services が黙って上がる**ことがわかりました。BOM は「MapConductor のモジュールを揃える」だけで、ネイティブ SDK のバージョンまでは固定しません。

この記事は、次の 3 つを整理した記録です。

1. このリポジトリの BOM + Version Catalog 構成と、実際に解決される `com.mapconductor:*` の全アーティファクト
2. 1.4.0 / 1.5.0 の POM を差分で読み、アップグレード時に壊れやすいポイントを特定した結果
3. スクラッチコピーで 1.5.0 を実際にビルド・テストした結果と、その検証を自動化するスクリプト

<!-- スクリーンショット: 代表カットは screenshots/demo-three-providers.png（ヘッドレスエミュレータ）。Open Mobile Maps と未撮影カットは実機撮影待ち。 -->
![MapLibre / OMM / Google Maps の 3 プロバイダ起動確認（エミュレータ撮影）](screenshots/demo-three-providers.png)

> このスクリーンショットはヘッドレスエミュレータ（MapLibre）で撮影しました。Open Mobile Maps 版と未撮影カットは OpenGL ES 3.2 対応の実機で撮影してください。

- 検証スクリプト: `scripts/check_mapconductor_bom.sh`
- 対象: `gradle/libs.versions.toml` / `app/build.gradle.kts`
- リポジトリ: https://github.com/saitojo1106/mapconductor-prc

:::note info
この記事の数値は次の 2 種類に分けています。

- **実測**: このリポジトリでの `./gradlew` 実行結果、APK / `.so` のサイズ、Maven Central の POM 実物
- **未検証**: 実機での描画・操作の挙動（ビルドとユニットテストは通っても、地図の表示は別です）

実機スクリーンショットと、難読化を有効にしたリリースビルドでの確認は未取得です。記事では「ビルドで確定した事実」と「実機で確認すべきこと」を分けて書きます。
:::

# 先に結論

アップグレードで見るべきポイントは 5 つです。

| # | 確認すること | 今回の結果（1.3.1 → 1.5.0） |
|---|---|---|
| 1 | `mapconductorBom` 以外のバージョンを書かない | 守れていれば `com.mapconductor:*` は全部 1.5.0 に揃う |
| 2 | BOM が引き込む **外部 SDK** の変化を見る | MapLibre 13.4.1 → **13.7.1**、play-services-maps 20.0.0 → **20.1.0** |
| 3 | Kotlin / Compose / lifecycle の解決結果を見る | kotlin-stdlib 2.4.10 → **2.4.20**、lifecycle 2.10.0 → **2.11.0** |
| 4 | APK のネイティブライブラリとサイズを差分で見る | `libtile_png_jni.so` が新規、debug APK が **+2.63 MB** |
| 5 | ビルドだけでなく実機スモークを通す | 未実施（ビルド・ユニットテスト 290 件は成功） |

**「BOM を上げた = MapConductor だけ上がった」ではない**、というのが最大の学びです。とくに MapLibre は `for-maplibre` の POM が `android-sdk` を compile 依存で持ち、Gradle の競合解決で「より高い方」が選ばれます。Version Catalog に `maplibreSdk = "13.4.1"` と書いてあっても、それは上限ではありません。

# このリポジトリの BOM 構成

## Version Catalog 側

`gradle/libs.versions.toml` の抜粋です。

```toml
[versions]
agp = "9.4.1"
kotlin = "2.4.10"
composeBom = "2026.09.00"
mapconductorBom = "1.3.1"
maplibreSdk = "13.4.1"
openMobileMaps = "4.0.0"
playServicesMaps = "20.0.0"

[libraries]
mapconductor-bom = { group = "com.mapconductor", name = "mapconductor-bom", version.ref = "mapconductorBom" }
mapconductor-core = { group = "com.mapconductor", name = "core" }
mapconductor-compose = { group = "com.mapconductor", name = "compose" }
mapconductor-icons = { group = "com.mapconductor", name = "icons" }
mapconductor-maplibre = { group = "com.mapconductor", name = "for-maplibre" }
mapconductor-openmobilemaps = { group = "com.mapconductor", name = "for-openmobilemaps" }
mapconductor-googlemaps = { group = "com.mapconductor", name = "for-googlemaps" }
mapconductor-heatmap = { group = "com.mapconductor", name = "heatmap" }
mapconductor-geojson = { group = "com.mapconductor", name = "geojson" }
```

ポイントは、**`mapconductor-bom` 以外の MapConductor ライブラリに `version.ref` がない**ことです。バージョンは BOM の制約から供給されます。

## アプリ側

`app/build.gradle.kts` の依存はこうなっています（抜粋）。

```kotlin
dependencies {
    implementation(platform(libs.mapconductor.bom))
    implementation(libs.mapconductor.core)
    implementation(libs.mapconductor.compose)
    implementation(libs.mapconductor.icons)
    implementation(libs.mapconductor.geojson)
    implementation(libs.mapconductor.maplibre)

    implementation(libs.openmobilemaps.mapscore)
    implementation(libs.mapconductor.openmobilemaps)
    implementation(libs.mapconductor.googlemaps)
    implementation(libs.play.services.maps)
    implementation(libs.mapconductor.heatmap)
}
```

`platform(libs.mapconductor.bom)` が BOM を「依存の集まり」ではなく **制約（constraint）の集まり**として読み込みます。そのため `libs.mapconductor.core` のようにバージョンなしで書いても解決できます。

## BOM を使うメリット

- **モジュール間の不整合が起きにくい**。`core` と `compose` と `for-maplibre` を別々に上げて片方だけ古い、という事故を防げます。
- **アップグレードが 1 行で済む**。`mapconductorBom` を変えるだけで、利用中の全モジュールが同じバージョンになります。
- **Version Catalog と相性がよい**。依存の宣言（`libs.mapconductor.core`）とバージョン管理（BOM）を分離できます。

# BOM は実際に何を解決しているのか

## 1.3.1 の BOM に入っているモジュール

`com.mapconductor:mapconductor-bom:1.3.1` の POM を展開すると、`dependencyManagement` に **17 モジュール**が並びます。

```text
core, compose, for-arcgis, for-googlemaps, for-here, for-longdo,
for-mapbox, for-maplibre, for-mappls, for-maptiler,
for-openmobilemaps, for-tomtom, geojson, heatmap, icons, kml,
marker-clustering
```

このリポジトリが使っているのは、このうち 8 モジュールです。

- `core` / `compose` / `icons`
- `geojson` / `heatmap`
- `for-maplibre` / `for-openmobilemaps` / `for-googlemaps`

`kml` と `marker-clustering` は BOM にはありますが、このアプリでは依存していません。**BOM に入っている = APK に入る、ではありません**。BOM はあくまで「使ったときのバージョンを決める」だけです。

## 実際の解決結果

`./gradlew :app:dependencies --configuration debugRuntimeClasspath` の MapConductor 部分は次のとおりでした（1.3.1）。

```text
+--- com.mapconductor:mapconductor-bom:1.3.1
|    +--- com.mapconductor:core:1.3.1 (c)
|    +--- com.mapconductor:compose:1.3.1 (c)
|    +--- com.mapconductor:for-googlemaps:1.3.1 (c)
|    +--- com.mapconductor:for-maplibre:1.3.1 (c)
|    +--- com.mapconductor:for-openmobilemaps:1.3.1 (c)
|    +--- com.mapconductor:geojson:1.3.1 (c)
|    +--- com.mapconductor:heatmap:1.3.1 (c)
|    \--- com.mapconductor:icons:1.3.1 (c)
+--- com.mapconductor:core -> 1.3.1
+--- com.mapconductor:compose -> 1.3.1
+--- com.mapconductor:icons -> 1.3.1
+--- com.mapconductor:geojson -> 1.3.1
+--- com.mapconductor:for-maplibre -> 1.3.1
+--- com.mapconductor:for-openmobilemaps -> 1.3.1
+--- com.mapconductor:for-googlemaps -> 1.3.1
+--- com.mapconductor:heatmap -> 1.3.1
```

`(c)` は「依存ではなく制約」の意味です。`-> 1.3.1` は「宣言にはバージョンがないが、制約で 1.3.1 に解決された」ことを表します。

## BOM の外にある SDK は自分で見る

BOM が管理するのは `com.mapconductor:*` だけです。各アダプタが引き込む外部 SDK は、各モジュールの POM に書かれた通常の依存で、BOM の制約対象外です。

1.3.1 で解決されていた主な外部 SDK は次のとおりです。

| 依存 | 1.3.1 で解決された版 | 供給元 |
|---|---|---|
| `org.maplibre.gl:android-sdk` | 13.4.1 | `for-maplibre` の compile 依存（13.3.1）、カタログの直接指定（13.4.1）、`android-plugin-annotation-v9` 経由（11.3.0）の競合解決 |
| `io.openmobilemaps:mapscore` | 4.0.0 | `for-openmobilemaps` の compile 依存 |
| `com.google.android.gms:play-services-maps` | 20.0.0 | `for-googlemaps` の compile 依存 |
| `org.jetbrains.kotlin:kotlin-stdlib` | 2.4.10 | 各モジュールの compile 依存と Kotlin プラグイン |
| `androidx.compose.ui:ui` | 1.12.1 | アプリ側の `composeBom = "2026.09.00"` |
| `androidx.lifecycle:lifecycle-runtime-compose` | 2.10.0 | 各モジュールの runtime 依存とカタログ指定の競合解決 |
| `org.jetbrains.kotlinx:kotlinx-coroutines-android` | 1.10.2 | 各モジュールの runtime 依存 |
| `com.squareup.okhttp3:okhttp` | 5.3.2 | `for-maplibre` / `for-googlemaps` の runtime 依存 |

ここで注意したいのは、`maplibreSdk = "13.4.1"` と書いても **13.4.1 に固定されない**ことです。`dependencyInsight` を見ると、こう出ます。

```text
org.maplibre.gl:android-sdk:13.4.1
  - By conflict resolution: between versions 13.4.1, 13.3.1 and 11.3.0
```

Gradle のデフォルトは「競合したら高い方」です。カタログの値は下限として働き、上限にはなりません。

## リリースノートが無いときは POM を差分する

MapConductor の GitHub リポジトリは、2026-12-10 時点で **Releases が 0 件、タグも 1.2.0 のみ**でした。1.3.1 / 1.4.0 / 1.5.0 の changelog は公開されていません。Maven Central の最新は 1.5.0（POM の Last-Modified は 2026-12-07）です。

この状態で「何が変わったか」を追うには、Maven Central の POM を一次情報にします。BOM の POM を 2 バージョン取って差分すれば、モジュールの追加はすぐ分かります。

```bash
for v in 1.3.1 1.5.0; do
  curl -s "https://repo1.maven.org/maven2/com/mapconductor/mapconductor-bom/$v/mapconductor-bom-$v.pom" \
    | grep -E '<artifactId>' > "/tmp/bom-$v.txt"
done
diff -u /tmp/bom-1.3.1.txt /tmp/bom-1.5.0.txt
```

外部 SDK の変化は、アダプタの POM を差分すると分かります。

```bash
for v in 1.3.1 1.5.0; do
  curl -s "https://repo1.maven.org/maven2/com/mapconductor/for-maplibre/$v/for-maplibre-$v.pom" \
    > "/tmp/for-maplibre-$v.pom"
done
diff -u /tmp/for-maplibre-1.3.1.pom /tmp/for-maplibre-1.5.0.pom
```

実際この差分で、MapLibre 13.3.1 → 13.7.1、kotlin-stdlib 2.2.10 → 2.4.20 が見つかりました。**リリースノートが無いライブラリは、POM の差分が実質の changelog** です。

# アップグレード時に壊れやすいポイント

## 1. BOM の外側の SDK が一斉に上がる（1.4.0 が転換点）

1.4.0 と 1.5.0 の `for-maplibre` / `for-googlemaps` / `for-openmobilemaps` の POM を 1.3.1 と比べると、外部 SDK のラインがまとめて上がっています。

| 依存 | 1.3.1 | 1.4.0 / 1.5.0 |
|---|---|---|
| MapLibre `android-sdk` | 13.3.1 | **13.7.1** |
| `play-services-maps` | 20.0.0 | **20.1.0** |
| `kotlin-stdlib` | 2.2.10 | **2.4.20** |
| `kotlinx-coroutines-android` | 1.9.0 | **1.11.0** |
| `androidx.lifecycle` | 2.8.7 | **2.11.0** |
| `okhttp` | 5.3.2 | **5.5.1** |
| `io.openmobilemaps:mapscore` | 4.0.0 | 4.0.0（据え置き） |
| Compose BOM（POM の import） | 2025.02.00 | **2026.09.00** |

`kotlin-stdlib` の 2.2.10 は `for-maplibre` / `for-googlemaps` の POM の値です。`for-openmobilemaps` は 1.3.1 の時点で 2.4.10 を要求していました。アダプタごとに要求が違うので、**どれか 1 つの POM だけを見て判断しない**ようにします。

つまり 1.3.1 → 1.4.0 は、MapConductor 本体の更新というより **MapLibre 13.3 → 13.7 と Compose / lifecycle の更新をまとめて連れてくる**アップグレードです。1.5.0 はそこに新モジュールが加わります。

実際、このリポジトリで `mapconductorBom` だけを 1.5.0 に変えると、解決結果は次のように変わりました。

| 依存 | 1.3.1 | 1.5.0（実測） |
|---|---|---|
| `org.maplibre.gl:android-sdk` | 13.4.1 | **13.7.1** |
| `com.google.android.gms:play-services-maps` | 20.0.0 | **20.1.0** |
| `org.jetbrains.kotlin:kotlin-stdlib` | 2.4.10 | **2.4.20** |
| `androidx.lifecycle:lifecycle-runtime-compose` | 2.10.0 | **2.11.0** |
| `kotlinx-coroutines-android` | 1.10.2 | **1.11.0** |
| `okhttp` | 5.3.2 | **5.5.1** |
| `androidx.compose.ui:ui` | 1.12.1 | 1.12.1（アプリ側 BOM が維持） |
| `io.openmobilemaps:mapscore` | 4.0.0 | 4.0.0 |

`maplibreSdk = "13.4.1"` は残したままでも、13.7.1 が選ばれます。MapLibre を意図的に据え置きたいなら、通常のバージョン指定ではなく `strictly` で上限を切る必要があります。

```kotlin
implementation(libs.maplibre.android.sdk) {
    version {
        strictly("13.4.1")
    }
}
```

ただし、`for-maplibre` が 13.7.1 の API を前提にコンパイルされている可能性があるため、**据え置きより「MapLibre も一緒に上げて検証する」方が素直**です。今回の 1.5.0 は 13.7.1 でビルドが通りました。

## 2. ネイティブライブラリと APK サイズが変わる

MapLibre のバージョンが上がった 1.5.0 のビルドでは、debug APK の `lib/arm64-v8a/` が次のように変わりました。

| ファイル | 1.3.1 | 1.5.0 | 差分 |
|---|---:|---:|---:|
| `libmaplibre.so` | 12,742,752 B | 13,022,424 B | +279,672 B |
| `libmapscore.so` | 7,200,320 B | 7,200,320 B | 0 |
| `libtile_png_jni.so` | なし | 343,296 B | **+343,296 B** |
| `libc++_shared.so` | 1,292,904 B | 1,292,904 B | 0 |
| `libandroidx.graphics.path.so` | 10,096 B | 10,096 B | 0 |
| debug APK 全体 | 97,794,692 B | 100,427,187 B | **+2,632,495 B（約 +2.51 MiB）** |

ネイティブの差分は約 623 KB ですが、APK 全体では約 2.63 MB 増えています。dex やリソースの増加も含むため、**「.so だけ見てサイズを判断しない」**のがよいです。難読化を有効にすると結果が変わるので、`assembleRelease` でも測り直します。

## 3. BOM 内のモジュール整合性

BOM を使っていれば、`com.mapconductor:*` は基本的に同じバージョンに揃います。壊れるのは次のような場合です。

- 一部のモジュールだけ `version.ref` を書いてしまい、BOM の制約と競合する
- BOM を上げたのに、新モジュール（1.5.0 の `pmtiles` / `vectorstyle`）をカタログに追加し忘れる
- `platform()` を書き忘れて、BOM が制約として効いていない

とくに 3 つ目は分かりにくいです。`implementation(libs.mapconductor.bom)` と書くと BOM 自体が通常の依存として入り、制約が効きません。必ず `platform(...)` で包みます。

### 1.5.0 で増えたモジュール

1.5.0 の BOM は 19 モジュールになり、次の 2 つが追加されました。

| モジュール | POM の説明 | このリポジトリでの利用 |
|---|---|---|
| `pmtiles` | PMTiles (v3) アーカイブのリーダーとラスターレイヤー | 未使用 |
| `vectorstyle` | MapLibre スタイルを全レンダラで同じように調整する宣言的 API | 未使用 |

使わない限り APK には入りません。ただし「BOM を上げたのにカタログに項目がない」状態は、次に使う人が迷うので、必要になった時点で `version.ref` なしで追加します。

## 4. AGP / Kotlin / Compose の互換性

このリポジトリのビルド条件は次のとおりです。

| 項目 | 値 |
|---|---|
| Gradle | 9.6.0 |
| AGP | 9.4.1 |
| Kotlin プラグイン | 2.4.10 |
| `compileSdk` / `targetSdk` | 37 / 37 |
| `minSdk` | 26 |
| Java | 17 |

1.5.0 のモジュールは Kotlin 2.4.20 の stdlib を要求しますが、コンパイラは 2.4.10 のままでもビルド・テストは通りました。ただし **stdlib がコンパイラより新しい状態**は望ましくないので、アップグレード時は Kotlin プラグインも同じ minor に上げるのを基本にします。

Compose はアプリ側の `composeBom = "2026.09.00"` が勝つため、1.5.0 の POM が import する 2026.09.00 と同じで変化なしでした。もしアプリ側が古い Compose BOM だと、MapConductor 側の要求と衝突して `ui` のバージョンが上がることがあります。**Compose BOM は 1 つだけ**を原則にし、アプリ側で管理します。

## 5. コンパイルが通っても実行時に壊れる可能性

ビルドとユニットテストは、地図の描画までは保証しません。とくに次の領域は実機確認が必要です。

- MapLibre のスタイル JSON / タイル URL の解釈
- ネイティブ `.so` のロード（ABI ごと）
- Google Maps の API キー設定と課金対象の描画
- OMM のラスタータイルとカメラ操作
- ヒートマップ・GeoJSON のレイヤー生成
- ダークモード切り替え時のスタイル再適用

「ビルドが通った」と「地図が出た」は別のゲートとして扱います。

# 実測: 1.3.1 → 1.5.0 をスクラッチコピーで試す

作業ブランチの `libs.versions.toml` は触らず、リポジトリを一時ディレクトリにコピーして `mapconductorBom` だけを 1.5.0 に変え、ビルドとテストを回しました。

```bash
TMP=/path/to/bom-upgrade-1.5.0
rsync -a --exclude build --exclude .gradle --exclude .git ./ "$TMP"/
sed -i '' 's/mapconductorBom = "1.3.1"/mapconductorBom = "1.5.0"/' "$TMP/gradle/libs.versions.toml"
cd "$TMP"
ANDROID_HOME="$HOME/Library/Android/sdk" ./gradlew :app:assembleDebug :app:testDebugUnitTest
```

結果は次のとおりです。

| 項目 | 1.3.1（作業ブランチ） | 1.5.0（スクラッチ） |
|---|---|---|
| `:app:assembleDebug` | 成功 | 成功 |
| `:app:testDebugUnitTest` | 290 件成功 | 290 件成功 |
| `:app:lintDebug` | 成功（24 findings） | 未実施 |
| `:app:assembleRelease` | 成功（93,160,546 B） | 未実施 |
| コンパイル警告 | 2 件（既存） | 同じ 2 件のみ |
| debug APK | 97,794,692 B | 100,427,187 B |

警告は既存の 2 件（`FlutterMapBridge.kt` の不要キャスト、`PolylineAdvancedScreen.kt` の常に左辺を返す Elvis）だけで、1.5.0 由来の新しい警告は出ませんでした。1.5.0 のスクラッチでは debug のビルドとユニットテストまでを確認し、lint / release は回していません。

この結果から言えるのは **「このアプリが使っている 8 モジュールの範囲では、1.5.0 はソース互換でビルドが通る」** までです。実機の描画、Google Maps のキー設定、リリースビルドは別途確認が必要です。

# アップグレード手順

## 1. ブランチを切る

```bash
git switch -c chore/bump-mapconductor-bom
```

## 2. カタログの BOM バージョンだけを変える

```diff
 [versions]
-mapconductorBom = "1.3.1"
+mapconductorBom = "1.5.0"
```

各モジュールの `version.ref` は足しません。

## 3. 解決結果を検査する

```bash
./scripts/check_mapconductor_bom.sh
```

このスクリプトは、`gradle/libs.versions.toml` の `mapconductorBom` を読み、`debugRuntimeClasspath` から解決された全 `com.mapconductor:*` が同じバージョンかを検査します。あわせて、BOM の外側で選ばれた主要 SDK のバージョンも表示します。

出力例（1.3.1）:

```text
== MapConductor BOM upgrade check ==
BOM version (version catalog): 1.3.1

Resolved com.mapconductor artifacts:
  OK  compose                1.3.1
  OK  core                   1.3.1
  OK  for-googlemaps         1.3.1
  OK  for-maplibre           1.3.1
  OK  for-openmobilemaps     1.3.1
  OK  geojson                1.3.1
  OK  heatmap                1.3.1
  OK  icons                  1.3.1
  OK  mapconductor-bom       1.3.1

Third-party SDKs dragged in by the BOM (not constrained by it):
  org.maplibre.gl:android-sdk                   13.4.1
  io.openmobilemaps:mapscore                    4.0.0
  com.google.android.gms:play-services-maps     20.0.0
  org.jetbrains.kotlin:kotlin-stdlib            2.4.10
  androidx.compose.ui:ui                        1.12.1

OK: すべての com.mapconductor:* が BOM の 1.3.1 に揃っています。
```

1.5.0 のスクラッチコピーでは、MapLibre が 13.7.1、play-services-maps が 20.1.0、kotlin-stdlib が 2.4.20 に変わることを同じ出力で確認できました。

## 4. 差分をレビューする

```bash
./gradlew :app:dependencies --configuration debugRuntimeClasspath > /tmp/deps-before.txt
# BOM を変更した後
./gradlew :app:dependencies --configuration debugRuntimeClasspath > /tmp/deps-after.txt
diff -u /tmp/deps-before.txt /tmp/deps-after.txt
```

`com.mapconductor:*` 以外の差分が出たら、それが「BOM が連れてきた変更」です。意図したものか、PR の説明に書きます。

## 5. ビルド・テスト・実機確認

```bash
ANDROID_HOME="$HOME/Library/Android/sdk" ./gradlew :app:assembleDebug
ANDROID_HOME="$HOME/Library/Android/sdk" ./gradlew :app:testDebugUnitTest
```

実機またはエミュレータを接続している場合は、instrumented test も回します。

```bash
./gradlew :app:connectedDebugAndroidTest
```

# アップグレード検証チェックリスト

## 自動で確認できること

| チェック | コマンド | 合格条件 |
|---|---|---|
| BOM バージョンの読み取り | `./scripts/check_mapconductor_bom.sh` | 全 `com.mapconductor:*` が同じ |
| MapConductor の解決一覧 | `./gradlew :app:dependencies --configuration debugRuntimeClasspath \| grep com.mapconductor` | 8 モジュールが BOM 版で揃う |
| MapLibre の実解決版 | `./gradlew :app:dependencyInsight --configuration debugRuntimeClasspath --dependency org.maplibre.gl:android-sdk` | 意図した版（今回は 13.7.1） |
| mapscore の実解決版 | `./gradlew :app:dependencyInsight --configuration debugRuntimeClasspath --dependency io.openmobilemaps:mapscore` | `4.0.0` |
| API 互換（コンパイル） | `./gradlew :app:assembleDebug` | `BUILD SUCCESSFUL` |
| ユニットテスト | `./gradlew :app:testDebugUnitTest` | 290 件成功、失敗 0 |
| Lint | `./gradlew :app:lintDebug` | 新規の error がない |
| リリースビルド | `./gradlew :app:assembleRelease` | `BUILD SUCCESSFUL` |
| APK のネイティブ差分 | `unzip -l app/build/outputs/apk/debug/app-debug.apk \| grep lib/` | 想定外の `.so` がない |
| instrumented test | `./gradlew :app:connectedDebugAndroidTest` | 端末接続時のみ |

`--full` を付けると、バージョン検査に加えて `assembleDebug` と `testDebugUnitTest` まで実行します。

```bash
./scripts/check_mapconductor_bom.sh --full
```

## 実機で確認すること

| 項目 | 見るポイント |
|---|---|
| MapLibre 起動 | スタイル JSON が読め、タイルが表示される |
| OMM 起動 | ラスタータイルが表示され、カメラ操作ができる |
| Google Maps 起動 | キー設定時に地図が表示される（未設定時はガイドへフォールバック） |
| マーカー / 吹き出し | タップで InfoBubble が出る |
| 図形 | 円・線・多角形・GeoJSON が描画される |
| ヒートマップ | レイヤーが生成され、ズームで崩れない |
| ダークモード | スタイルが再適用される |
| 画面回転 | 状態が復元される |
| クラッシュ | `UnsatisfiedLinkError` が出ない |

# 検証スクリプトの中身

`scripts/check_mapconductor_bom.sh` は、Gradle の依存レポートをテキストで解析する小さなスクリプトです。

```bash
BOM_VERSION=$(sed -nE 's/^mapconductorBom *= *"([^"]+)".*/\1/p' gradle/libs.versions.toml)
TREE=$(./gradlew -q :app:dependencies --configuration debugRuntimeClasspath)
RESOLVED=$(printf '%s\n' "$TREE" \
  | sed -nE 's/.*com\.mapconductor:([a-z0-9-]+):([0-9][^ ]*).*/\1 \2/p' \
  | sort -u)
```

やっていることは 3 つだけです。

1. カタログから `mapconductorBom` を読む
2. `debugRuntimeClasspath` の解決結果から `com.mapconductor:*` を抽出する
3. BOM のバージョンと一致しないものがあれば終了コード 1 で落とす

BOM の外側の SDK は「表示するだけ」で合否判定はしません。MapLibre の上げ幅はプロジェクトごとに許容範囲が違うため、ここは人間が差分を見る領域です。

# まとめ

- MapConductor の BOM は `com.mapconductor:*` のバージョンを揃える仕組みで、Version Catalog とは `platform()` を介してつなぐ。
- アップグレードで本当に変わるのは BOM の中だけではない。1.3.1 → 1.4.0 で MapLibre 13.3 → 13.7、play-services-maps 20.0 → 20.1、lifecycle / coroutines / okhttp も上がる。
- カタログの `maplibreSdk = "13.4.1"` は上限ではない。Gradle の競合解決で 13.7.1 が選ばれる。
- 1.5.0 はこのアプリの利用範囲ではビルド・ユニットテスト 290 件とも成功したが、APK は約 2.63 MB 増え、`libtile_png_jni.so` が追加された。実機確認は別途必要。
- アップグレードは「1 行変える → スクリプトで整合性を見る → 依存差分をレビュー → ビルド・テスト → 実機スモーク」の順で回す。

次の作業は、実機での 3 プロバイダ起動確認と、1.5.0 での `assembleRelease`・難読化有効時のサイズ確認です。そこで問題が出なければ、このリポジトリも 1.5.0 に上げられます。

# 参考

- [MapConductor (GitHub)](https://github.com/MapConductor)
- [mapconductor-bom 1.3.1 POM (Maven Central)](https://repo1.maven.org/maven2/com/mapconductor/mapconductor-bom/1.3.1/mapconductor-bom-1.3.1.pom)
- [mapconductor-bom 1.5.0 POM (Maven Central)](https://repo1.maven.org/maven2/com/mapconductor/mapconductor-bom/1.5.0/mapconductor-bom-1.5.0.pom)
- [Gradle: Platform による依存バージョンの制御](https://docs.gradle.org/current/userguide/platforms.html)
- [Gradle: 依存の競合解決](https://docs.gradle.org/current/userguide/dependency_constraints.html)
