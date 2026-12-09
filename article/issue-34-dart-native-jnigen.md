<!--
タイトル: 【Android】MapConductor を Dart Native（JNIgen / dart:ffi）から呼ぶ：MethodChannel の外側で座標計算を回す実験
タグ: Android, Kotlin, Flutter, Dart, MapConductor, jnigen
-->

# はじめに

Flutter から地図を出すとき、最初に選ぶのは `PlatformView` + `MethodChannel` です。画面を出すだけなら、これで足ります。ところが「Dart 側で持っている 1 万件の座標を MapConductor の `GeoRectBounds` に詰め直す」「ドラッグ中に距離を毎フレーム出し直す」といった**数値の往復**が増えた瞬間、`MethodChannel` の呼び出し回数がそのままボトルネックになります。

本記事は、その逃げ道として **JNIgen（`package:jnigen`）+ `dart:ffi`** を使い、MapConductor のモデルと座標ロジックを Dart から直接叩くための実験です。Android アプリ側に JNI-friendly なファサード `MapConductorJniFacade.kt` を追加し、`jnigen.yaml` と生成バインディングの呼び出し例、Compose UI との役割分担、Kotlin 側のハマりどころまでを 1 本にまとめます。

- ファサードは **String / Double / Int / Boolean / DoubleArray だけ**を境界に出す
- 座標は `[lat, lon, lat, lon, ...]` のフラット配列、構造化データは JSON 文字列
- 内部では `GeoPoint` / `GeoRectBounds` をそのまま使う
- ユニットテスト 23 件で境界の入出力を固定
- `jnigen.yaml` は 1.x で非推奨になっているため、Dart スクリプト版も併記

完成コード: https://github.com/saitojo1106/mapconductor-prc
ファサード: `app/src/main/java/com/example/mapconductorprc/bridge/MapConductorJniFacade.kt`
境界のテスト: `app/src/test/java/com/example/mapconductorprc/bridge/MapConductorJniFacadeTest.kt`

:::note info
この記事は「Android 側のファサードとテストまで」を実装済みで、`:app:testDebugUnitTest`（新規 23 件を含む）と `:app:assembleDebug` は成功しています。一方、**Flutter 側のサンプルアプリは本リポジトリに含めておらず、Dart から JNI を越えた実測値も未取得**です。記事中の「JVM 上の参考値」と「Dart 実機での未計測部分」は明記して分けています。
:::

# なぜ MethodChannel だけでは足りないのか

`MethodChannel` は非同期メッセージです。呼ぶたびに、

1. Dart → プラットフォームスレッドへのメッセージ投入
2. `StandardMessageCodec` で値のエンコード / デコード
3. Kotlin 側でオブジェクトを組み立て
4. 戻り値をまたエンコードして UI スレッドへ戻す

が走ります。1 回あたり数十µs 程度（端末・ペイロード次第）で、**これは「1 回が遅い」というより「回数に比例して効いてくる」コスト**です。

| ユースケース | 呼び出し頻度 | MethodChannel が向くか |
|---|---|---|
| 画面を開く、ルートを引く、設定を保存する | 数秒に 1 回 | 向く。Pigeon で型安全にするとよい |
| カメラの移動イベントを Dart に流す | 毎フレーム | イベントは EventChannel / FFI コールバック向き |
| 5,000 座標の bounds / 距離 / グリッド生成 | 操作のたび | **1 回にまとめれば FFI が向く** |
| マーカー 1 件ずつ位置を更新 | 数千回 | どちらも苦しい。設計を見直す |

ポイントは、**「往復回数を減らす」だけでなく「1 回の境界で配列ごと渡す」**ことです。`MethodChannel` でも `Float64List` は渡せますが、呼び出しのたびにメッセージ境界とスレッド切り替えが発生します。JNI 直呼びなら、Dart の `double` 配列を Java の `double[]` にして 1 メソッドで返せます。

# アプローチ比較

| 方式 | 仕組み | 強み | 弱み |
|---|---|---|---|
| PlatformView + MethodChannel | Android View を Flutter に埋め、チャネルで命令 | 実績が多く、UI をそのまま出せる | 呼び出し回数に弱い。値は毎回コーデックを通る |
| Pigeon | チャネルを型生成 | 型安全、コード補完 | 本質は MethodChannel。往復コストは同じ |
| **JNIgen + dart:ffi** | Kotlin/Java の public API を Dart バインディングに変換 | 同期呼び出し、配列をそのまま渡せる、生成コードが読める | JVM が前提。UI は出せない。境界設計が命 |
| 手書き JNI / C | C で JNI を書く | 最速、制御自由 | ビルドが地獄。保守が効かない |

JNIgen が埋めるのは **「計算とモデルの呼び出し」** のレイヤです。地図の描画そのものは Compose / MapView の仕事で、Flutter に出すなら PlatformView が依然として必要です。ここを混同すると「JNIgen にすれば PlatformView が不要になる」という誤解になります。

# ファサード設計：境界に出す型を絞る

JNI 越しに扱いづらいものは、だいたい次の 3 つです。

- **オブジェクトグラフ**（`GeoPoint` を 1 万個 `List` で返す → 1 万個の JNI 参照 + finalizer）
- **nullable**（Kotlin の `String?` / `GeoPoint?` は Dart 側で `JObject?` になり、null 判定と解放が煩雑）
- **inline class / value class**（JNI シグネチャで型が消え、メソッド名にハッシュが付く）

そこでファサードでは、境界をプリミティブだけに固定しました。

| 境界の型 | Dart 側 | 用途 |
|---|---|---|
| `Double` / `Int` / `Boolean` | `double` / `int` / `bool` | スカラー |
| `String` | `String`（`JString` 経由） | JSON、ID |
| `DoubleArray` | `JDoubleArray` | 座標列、bounds |
| なし（`Unit`） | `void` | 副作用なしの計算 |

座標は `[lat, lon, lat, lon, ...]` のフラット配列です。`List<GeoPoint>` を返さない理由は単純で、**要素数分の JNI 参照を作らないため**です。Dart 側は `Float64List` とほぼ同じ感覚で扱えます。

## 公開 API

| メソッド | 戻り値 | 説明 |
|---|---|---|
| `coordinatesFromJson(json)` | `DoubleArray` | `[{latitude,longitude}]` / `[[lat,lon]]` を座標列へ |
| `coordinatesToJson(coordinates)` | `String` | 座標列を `[[lat,lon]]` へ戻す |
| `distanceMeters(lat1, lon1, lat2, lon2)` | `Double` | ハバーサイン距離。非有限値は `NaN` |
| `pathLengthMeters(coordinates)` | `Double` | 折れ線の総延長 |
| `boundsOf(coordinates)` | `DoubleArray` | `[south, west, north, east]`。空なら空配列 |
| `boundsCenter(coordinates)` | `DoubleArray` | `GeoRectBounds.center` 経由。空なら `[NaN, NaN]` |
| `containsPoint(s, w, n, e, lat, lon)` | `Boolean` | `GeoRectBounds.contains` をそのまま利用 |
| `gridCoordinates(s, w, n, e, rows, cols)` | `DoubleArray` | 行優先の格子座標。大量マーカー生成用 |
| `markersJson(coordinates, prefix)` | `String` | `MarkerState` 組み立て用の JSON 配列 |
| `summaryJson(coordinates)` | `String` | 件数・bounds・中心・延長のまとめ |

`object` + `@JvmStatic` にしているのは、JNIgen が **静的メソッドとしてバインディングを生成できる**ようにするためです。Kotlin の `object` はそのままだと `INSTANCE` 経由のインスタンスメソッドなので、`@JvmStatic` を付けて静的ブリッジを出します。

```kotlin
object MapConductorJniFacade {
    @JvmStatic
    fun distanceMeters(
        fromLatitude: Double,
        fromLongitude: Double,
        toLatitude: Double,
        toLongitude: Double,
    ): Double { /* ... */ }
}
```

## 実装で効いた 3 つの判断

### 1. nullable は境界に出さず、NaN に正規化する

`GeoRectBounds.center` は nullable です。そのまま返すと Dart 側は `GeoPoint?` を受け取ることになり、null チェックと参照解放が呼び出し側に漏れます。そこで中心が取れないときは `[NaN, NaN]` を返すようにしました。

```kotlin
val center = rect.center ?: return doubleArrayOf(Double.NaN, Double.NaN)
return doubleArrayOf(center.latitude, center.longitude)
```

「null を返さない」は JNI 境界の鉄則に近いです。**欠損は番兵値で表現する**と、Dart 側の分岐が 1 箇所で済みます。

### 2. 壊れた入力でも例外を投げない

`coordinatesFromJson` は、JSON が壊れていても空配列を返します。JNI 越しの例外は Dart 側で `JniError` になり、スタックトレースも読みにくいです。座標データは「無ければ描かない」で成立するので、**空 = データなし**に寄せた方が安全でした。

ただし、これは「黙って落とす」ことでもあります。件数をログに出す、`summaryJson` の `count` を見るなど、**呼び出し側が欠損に気づける経路**は別途用意してください。

### 3. JSON は手組みする

このリポジトリには `kotlinx.serialization` が入っていません。ファサードのために依存を増やすと、境界のためだけにビルド設定が太ります。出力する JSON は固定形（`id` / `title` / `latitude` / `longitude`）なので、`StringBuilder` で組み、タイトルのエスケープだけ自前で行いました。

```kotlin
private fun escapeJson(value: String): String = buildString(value.length) {
    for (character in value) {
        when (character) {
            '\\' -> append("\\\\")
            '"' -> append("\\\"")
            '\n' -> append("\\n")
            else -> append(character)
        }
    }
}
```

入力側は `Regex` で `latitude` / `longitude`（`lat` / `lng`）を拾っています。凝ったパーサを書くより、**受け付ける形を狭く明示する**方が事故が少ないです。

# テスト：境界の入出力を 23 件で固定する

`MapConductorJniFacadeTest.kt` は JVM テストです。Android API に触らないので、エミュレータなしで回ります。

| 観点 | テスト例 |
|---|---|
| 距離 | 東京駅—神田駅が約 1,228m（±15m）、対称性、同一点で 0 |
| 非有限値 | `NaN` / `Infinity` で `NaN` を返す |
| 折れ線 | 各区間の和と一致、1 点なら 0 |
| bounds | `[south, west, north, east]` の順、非有限値を除外、空なら空配列 |
| モデル一致 | `boundsCenter` が `GeoRectBounds(...).center` と一致 |
| 包含判定 | `containsPoint` が `GeoRectBounds.contains` と一致 |
| グリッド | 行優先、四隅を含む、0 指定は 1 に丸め |
| JSON | オブジェクト / 短縮キー / 配列ペア、壊れた入力で空 |
| マーカー | 件数、`id` 連番、タイトルのエスケープ、無効座標の除外 |

「MapConductor のモデルと一致するか」をテストに入れたのが地味に効きます。ファサードは自前で min/max を計算していますが、中心と包含判定は本家の `GeoRectBounds` に委譲しているため、**上流の挙動が変わったらテストが落ちる**ようになっています。

```
$ ANDROID_HOME=/Users/saitoujou/Library/Android/sdk \
    ./gradlew :app:testDebugUnitTest :app:assembleDebug
BUILD SUCCESSFUL
```

新規テストは 23 件、すべて成功しています。

# jnigen.yaml の設定例

ここからは Flutter 側の話です。jnigen は **JNIgen 1.0 以降、YAML 設定が非推奨**になっています。とはいえ既存記事やサンプルはまだ YAML が多いので、両方載せます。

## YAML 形式（〜0.x / 移行前の資産）

```yaml
# jnigen.yaml
output:
  dart:
    path: lib/src/generated/mapconductor_jni_bindings.dart
    structure: single_file

classes:
  - 'com.example.mapconductorprc.bridge.MapConductorJniFacade'

source_path:
  - 'android/app/src/main/java'

android_sdk_config:
  add_gradle_deps: true
  android_example: '.'

maven_downloads:
  jar_only_deps:
    - 'com.mapconductor:core:1.3.1'

preamble: |
  // Autogenerated by jnigen. Do not edit directly.
  // ignore_for_file: type=lint, unused_element, unused_field
```

`maven_downloads.jar_only_deps` に MapConductor core を入れるのがポイントです。`GeoPoint` / `GeoRectBounds` の型解決に必要で、これが無いと「シンボルが見つからない」で止まります。

## Dart スクリプト形式（jnigen 1.x の正式ルート）

```dart
// tool/jnigen.dart
import 'dart:io';
import 'package:jnigen/jnigen.dart';

Future<void> main() async {
  final packageRoot = Platform.script.resolve('../');

  final generator = JniGenerator(
    input: Input(
      classes: [
        'com.example.mapconductorprc.bridge.MapConductorJniFacade',
      ],
      sourcePath: [
        packageRoot.resolve('android/app/src/main/java/'),
      ],
      androidSdk: AndroidSdk(
        addGradleDeps: true,
        androidExample: packageRoot,
      ),
      mavenDownloads: MavenDownloads(
        jarOnlyDeps: [
          'com.mapconductor:core:1.3.1',
        ],
        jarDir: packageRoot.resolve('build/mvn_jar/'),
      ),
    ),
    output: Output(
      dart: DartOutput(
        path: packageRoot.resolve('lib/src/generated/mapconductor_jni_bindings.dart'),
        structure: OutputStructure.singleFile,
      ),
      preamble: '// Autogenerated by jnigen. Do not edit directly.\n'
          '// ignore_for_file: type=lint, unused_element, unused_field\n',
    ),
  );

  await generator.generate();
}
```

```bash
flutter pub add jni dev:jnigen
dart run tool/jnigen.dart
```

`flutter pub get` を先に済ませておかないと、`addGradleDeps` が Gradle のクラスパスを解決できずに失敗します。

# 生成されたバインディングを Dart から呼ぶ

生成される API は、おおむね次の形になります（`double[]` は `JDoubleArray`、`String` は `JString` を経由）。

```dart
import 'package:jni/jni.dart';
import 'src/generated/mapconductor_jni_bindings.dart';

void main() {
  final tokyo = MapConductorJniFacade.distanceMeters(
    35.6812, 139.7671, // 東京駅
    35.6918, 139.7709, // 神田駅
  );
  print(tokyo); // 1228.x

  // 座標列は 1 回の JNI 呼び出しでまとめて渡す
  final coordinates = JDoubleArray.of([
    35.6812, 139.7671,
    35.6918, 139.7709,
    35.6984, 139.7731,
  ]);

  final bounds = MapConductorJniFacade.boundsOf(coordinates).asDart();
  print(bounds); // [35.6812, 139.7671, 35.6984, 139.7731]

  final markers = MapConductorJniFacade.markersJson(coordinates, 'spot');
  print(markers);
  // [{"id":"marker-0","title":"spot 0","latitude":35.6812,"longitude":139.7671}, ...]

  coordinates.release(); // JNI グローバル参照を明示的に解放
}
```

大量に呼ぶときは `Arena` にまとめます。ループのたびに `JDoubleArray` を作ると、解放待ちの参照が積み上がります。

```dart
using((arena) {
  final coordinates = JDoubleArray.of(points)..releasedBy(arena);
  final bounds = MapConductorJniFacade.boundsOf(coordinates);
  // bounds も arena 終了時に解放される
  print(bounds.asDart());
});
```

Flutter の場合、JNI は Android の既存 VM に相乗りするので `Jni.spawn()` は不要です（デスクトップ / 単体 Dart では必要）。また、**生成バインディングの引数型は jnigen のバージョンで揺れます**。手元では生成ファイルの `static ... boundsOf(...)` のシグネチャを必ず確認してください。

# Compose UI との役割分担

JNIgen を入れたからといって、地図の描画まで Dart に移せるわけではありません。現実的な分担はこうです。

| レイヤ | 担当 | 実装 |
|---|---|---|
| Flutter | 画面遷移、一覧、検索条件、状態管理 | Dart |
| Dart ⇄ Android | 高頻度の数値計算、モデル変換 | **JNIgen / FFI** |
| Dart ⇄ Android | 低頻度のコマンド、イベント購読 | MethodChannel / Pigeon / EventChannel |
| Android | 地図描画、カメラ、ジェスチャー | Jetpack Compose + MapConductor（PlatformView で埋め込み） |
| Android | 座標・bounds・マーカー組み立て | `MapConductorJniFacade` |

「Flutter の画面に Compose の地図を出す」なら、結局 PlatformView は必要です。JNIgen が置き換えるのは**チャネルの内側の計算**であって、View の埋め込みではありません。

おすすめの分割は、**「1 フレームに 1 回、配列で渡す」**を単位にすることです。

- Dart: 表示範囲の判定、検索結果の絞り込み（Dart の `List` で完結）
- Kotlin: 絞り込んだ座標列の bounds / 距離 / 間引き / マーカー JSON 生成
- Compose: 受け取った `MarkerState` を描画

# ハマりどころ

## Kotlin inline class / value class は境界に出さない

`value class MarkerId(val value: String)` は JNI シグネチャでは `String` に消えます。さらに Kotlin コンパイラはメソッド名にハッシュを付けることがあり（`equals-impl0` など）、jnigen の生成対象として素直に扱えません。

**対策**: 境界では `String` / `Long` そのものを使い、value class は Kotlin 内部に閉じ込めます。

## デフォルト引数は Dart から使えない

Kotlin のデフォルト引数は `foo$default(...)` という合成メソッドになります。jnigen からは「引数が増えた別メソッド」に見え、`DefaultConstructorMarker` など JNI に向かない型も現れます。

**対策**: ファサードのメソッドはデフォルト引数を使わず、全引数を明示します。省略可能にしたいなら、オーバーロードを明示的に定義します。

## suspend / Coroutines は境界を越えない

`suspend fun` はコンパイル後 `Continuation` を引数に取り、戻り値が `Object` になります。jnigen はこれを Dart の `Future` に変換してくれません。`Flow` も同じです。

**対策**:

- 計算だけなら `@JvmStatic fun` の同期メソッドにする（今回のファサード）
- 非同期処理が必要なら、Kotlin 側で完了を待って値を返すのではなく、**MethodChannel / EventChannel で通知**する
- Dart 側の UI を止めたくない重い計算は `Isolate.run` に逃がす。`package:jni` はスレッドごとに JNI をアタッチするので、バックグラウンド Isolate からも呼べます（ただし呼び出し頻度と参照解放には注意）

## nullable とオブジェクト配列

`List<GeoPoint>` を返す API は、Dart 側で 1 要素ずつ `JObject` を扱うことになります。1 万件では現実的ではありません。

**対策**: 配列はプリミティブ配列、構造は JSON、という今回の形に寄せます。JSON は遅いですが、**ホットパスに置かなければ問題になりません**（後述の計測）。

## R8 / ProGuard でクラスが消える

JNI のクラス参照は実行時の文字列解決です。リリースビルドで難読化すると `ClassNotFoundException` になります。

**対策**: ファサードに `androidx.annotation.Keep` を付け、MapConductor 側は consumer rules を確認します。デバッグでは動いてリリースで落ちる、典型パターンです。

# 参考計測：JVM 上でファサードだけを回す

Dart から JNI を越えた実測はまだ取れていません。ここではファサード内部のロジックだけを JVM で回した参考値を載せます（Apple Silicon / JDK 17、ウォームアップ後の中央値。JMH ではなく簡易ループなので桁感を見る用途です）。

| 処理 | 中央値 | 補足 |
|---|---|---|
| `distanceMeters` 1 回 | 約 12–16 ns | ループ 100 万回、3 巡 |
| `boundsOf`（4 座標） | 約 19–48 ns | `DoubleArray` の確保を含む |
| `boundsOf`（10 万座標） | 約 57 µs（p95 142 µs） | 1 回の JNI 呼び出しでここまで処理 |
| `pathLengthMeters`（1,000 座標） | 約 8.9 µs | 999 区間のハバーサイン |
| `gridCoordinates` 100×100 | 約 6.6 µs | 10,000 点の生成 |
| `summaryJson`（1,000 座標） | 約 17 µs | 文字列生成込み |
| `markersJson`（10,000 座標） | 約 1.6 ms | 文字列生成が支配的 |
| `coordinatesFromJson`（10,000 座標） | 約 10 ms | 正規表現パースが支配的 |

読み取れることは 2 つです。

1. **数値の境界は安い**。10 万座標の bounds が 1 回 57µs なら、MethodChannel で 1 件ずつ往復するより桁違いに有利です。
2. **JSON は高い**。10,000 件で 1.6ms / 10ms かかるので、毎フレーム JSON を往復させる設計は避けるべきです。JSON は「起動時設定」「デバッグ表示」「低頻度の受け渡し」に限定し、ホットパスは `DoubleArray` にします。

Dart 側の JNI 呼び出し 1 回あたりのオーバーヘッド（`JDoubleArray` のコピーを含む）は未計測です。ここを埋めるのが次の課題で、`Stopwatch` で 1 万回ループした値と、MethodChannel 版の同処理を並べる予定です。

# まとめ

- `MethodChannel` は「低頻度・高レベル」、JNIgen / FFI は「高頻度・数値配列」に向きます。置き換えではなく**分担**です。
- JNI-friendly ファサードのコツは、境界に出す型を `String` / プリミティブ / `DoubleArray` に絞り、nullable とオブジェクトグラフを出さないこと。
- MapConductor の `GeoPoint` / `GeoRectBounds` は Kotlin 側に閉じ込め、境界では座標列と JSON に変換すると扱いやすいです。
- `@JvmStatic`、デフォルト引数なし、`suspend` なし、`@Keep`、参照解放（`Arena`）が実運用のチェックリストになります。
- jnigen 1.x では YAML が非推奨なので、新規は `tool/jnigen.dart` で始めましょう。

次は Flutter サンプルアプリを追加し、Dart からの実測（JNI 呼び出し回数 vs 所要時間、MethodChannel 版との比較）を取って、この記事の「参考計測」を実測表に差し替える予定です。

# 参考

- [dart-lang/native: jnigen](https://github.com/dart-lang/native/tree/main/pkgs/jnigen)
- [package:jni](https://pub.dev/packages/jni)
- [package:jnigen](https://pub.dev/packages/jnigen)
- [MapConductor](https://github.com/MapConductor)
