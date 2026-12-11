<!--
タイトル: 【Android】MapConductor × M5Stack で作る双方向ナビ・コンパニオン ― 地図タップでｽﾀｯｸﾁｬﾝが目的地を向く
タグ: Android, Kotlin, JetpackCompose, MapLibre, M5Stack, ESP32, MapConductor
-->

# はじめに

地図アプリで目的地をタップしたとき、スマホの画面だけではなく、机の上のロボットが首を動かして目的地の方向を指してくれたら――という小さな工作を、MapConductor と M5Stack で作りました。

この記事で扱うのは、次の 3 つです。

1. **Android 側**（`StackChanNavScreen.kt` / `StackChanNavLogic.kt`）
   - 地図タップで目的地ピンを打つ
   - 現在地→目的地のライン、方位角（Bearing）、距離、相対角を計算する
   - ｽﾀｯｸﾁｬﾝ用のサーボ角（Pan / Tilt）と案内セリフを生成する
   - 送信する JSON コマンドのプレビュー、仮想ｽﾀｯｸﾁｬﾝの向きインジケータ、モック送信＋ack 表示
   - MapLibre ↔ Open Mobile Maps の切り替えとカメラ引き継ぎ
2. **M5Stack 側**（`stackchan_nav_companion.ino`）
   - 改行区切り JSON を受信して 2 軸サーボを動かす参考スケッチ
   - ウォッチドッグ、滑らかな追従、ack 返信
3. **計算ロジックのユニットテスト**（`StackChanNavLogicTest.kt`、22 件）

<!-- スクリーンショット: 代表カットは screenshots/demo-stackchan-nav.png（ヘッドレスエミュレータ）。Open Mobile Maps と未撮影カットは実機撮影待ち。 -->
![画面全体（MapLibre、東京駅→東京タワーのナビ・エミュレータ撮影）](screenshots/demo-stackchan-nav.png)

> このスクリーンショットはヘッドレスエミュレータ（MapLibre）で撮影しました。Open Mobile Maps 版と未撮影カットは OpenGL ES 3.2 対応の実機で撮影してください。

[▶ 動作動画（MP4）](screenshots/demo-stackchan-nav.mp4)

> 📷 未撮影（実機撮影待ち）: Open Mobile Maps に切り替えた状態（カメラ引き継ぎ後） （予定ファイル: `screenshots/issue-42-stackchan-nav-omm.png`）

> 📷 未撮影（実機撮影待ち）: 送信ログと仮想ｽﾀｯｸﾁｬﾝの Pan 表示（右いっぱいクランプ） （予定ファイル: `screenshots/issue-42-stackchan-nav-clamp.png`）

完成コード: https://github.com/saitojo1106/mapconductor-prc
画面本体: `app/src/main/java/com/example/mapconductorprc/demos/StackChanNavScreen.kt`
計算ロジック: `app/src/main/java/com/example/mapconductorprc/demos/StackChanNavLogic.kt`
ユニットテスト: `app/src/test/java/com/example/mapconductorprc/demos/StackChanNavLogicTest.kt`
M5Stack スケッチ: `firmware/stackchan_nav_companion/stackchan_nav_companion.ino`

:::note info
このドラフトの時点で、`./gradlew :app:testDebugUnitTest :app:assembleDebug` は成功しています（新規 22 ケースを含む）。ただし実機スクショ、実際のサーボ挙動、Android ↔ M5Stack の物理接続（USB シリアル / BLE-UART）は未検証です。本記事では「計算と JSON はテストで固定済み」「サーボと通信は実機で確かめる」を分けて書きます。
:::

# 全体像

```
[Android: MapConductor]
  地図タップ
    → GeoPoint (lat, lon)
    → bearingDegrees()      … 現在地→目的地の方位角 0〜360°
    → haversineDistance()   … 距離 m
    → relativeAngle()       … 端末の向きに対する相対角 -180〜+180°
    → servoPanDegrees()     … ±90° にクランプ
    → servoTiltDegrees()    … 距離に応じて 10〜40°
    → navSpeech()           … 「目的地は南西、3.2km先です。右に18度…」
    → StackChanNavCommand.toJson(seq)
        │
        │  USB シリアル / BLE-UART（改行区切り JSON）
        ▼
[M5Stack: ESP32 + サーボ 2 軸]
    JSON パース → Pan / Tilt 目標値
    → 2.5°/20ms で追従
    → {"type":"ack","seq":7,"pan":18.0,"tilt":10.0}
        │
        ▼
[Android] RX ログ表示（双方向）
```

「双方向」は、Android → M5Stack のナビ指令だけでなく、M5Stack がクランプ後に受理した目標角度を ack で返し、Android 側に表示する形にしています（サーボは 2.5°/20ms で追従するため、受信直後の実角度ではなく指令値を返します）。

# 方位角・距離・相対角の計算

すべて `StackChanNavLogic.kt` の純粋関数です。Compose にも Android API にも依存しないので、JVM のユニットテストで固定できます。

## 方位角（Bearing）

```kotlin
internal fun bearingDegrees(from: GeoPoint, to: GeoPoint): Double {
    if (!from.isUsableForNavigation() || !to.isUsableForNavigation()) return 0.0

    val fromLat = Math.toRadians(from.latitude)
    val toLat = Math.toRadians(to.latitude)
    val deltaLon = Math.toRadians(to.longitude - from.longitude)

    val y = sin(deltaLon) * cos(toLat)
    val x = cos(fromLat) * sin(toLat) - sin(fromLat) * cos(toLat) * cos(deltaLon)
    if (y == 0.0 && x == 0.0) return 0.0

    return normalizeNavAngle(Math.toDegrees(atan2(y, x)))
}
```

東京駅（35.681236, 139.767125）→ 東京タワー（35.658581, 139.745433）は **217.884°（南西）**、距離は **3,191.5 m** になります。テストではこの値を 0.01° / 1 m の許容差で固定しています。

## 相対角（-180〜+180）

端末の向き（コンパス方位）を `heading` とすると、ｽﾀｯｸﾁｬﾝがどちらへ首を振るかは差分で決まります。

```kotlin
internal fun relativeAngle(targetBearing: Double, headingDegrees: Double): Double {
    if (!targetBearing.isFinite() || !headingDegrees.isFinite()) return 0.0
    return normalizeNavAngle(targetBearing - headingDegrees + 180.0) - 180.0
}
```

戻り値は **[-180, 180)** の半開区間です。真逆（180°）は -180（左いっぱい）に倒します。`350°` と `10°` のような北をまたぐケースも、`+180` してから 0〜360 に正規化することで連続的に扱えます。

## サーボ角

物理サーボの可動範囲を超える角度は指令できません。

```kotlin
internal const val PAN_LIMIT_DEGREES = 90.0
internal const val TILT_LIMIT_DEGREES = 45.0

internal fun servoPanDegrees(relativeDegrees: Double): Double {
    if (!relativeDegrees.isFinite()) return 0.0
    return relativeDegrees.coerceIn(-PAN_LIMIT_DEGREES, PAN_LIMIT_DEGREES)
}
```

目的地が真後ろ（相対角 ±180°）のときは、Pan は ±90° で止まります。画面では「±90° でクランプ」と明示し、セリフも「サーボは右いっぱいです」に切り替えます。

Tilt は距離から決めています。近いときは見下ろし（40°）、遠いときは水平に近づけます（10°）。

```kotlin
internal const val TILT_NEAR_DEGREES = 40.0
internal const val TILT_FAR_DEGREES = 10.0
internal const val TILT_NEAR_DISTANCE_METERS = 10.0
internal const val TILT_FAR_DISTANCE_METERS = 500.0

internal fun servoTiltDegrees(distanceMeters: Double): Double {
    if (!distanceMeters.isFinite()) return 0.0
    val distance = distanceMeters.coerceAtLeast(0.0)
    return when {
        distance <= TILT_NEAR_DISTANCE_METERS -> TILT_NEAR_DEGREES
        distance >= TILT_FAR_DISTANCE_METERS -> TILT_FAR_DEGREES
        else -> {
            val t = (distance - TILT_NEAR_DISTANCE_METERS) /
                (TILT_FAR_DISTANCE_METERS - TILT_NEAR_DISTANCE_METERS)
            (TILT_NEAR_DEGREES + (TILT_FAR_DEGREES - TILT_NEAR_DEGREES) * t)
                .coerceIn(TILT_FAR_DEGREES, TILT_NEAR_DEGREES)
        }
    }
}
```

255 m ならちょうど 25° になります。サーボの取り付け向きが違う場合は、この定数だけ差し替えれば済みます。

## 案内セリフ

8 方位（45° セクター）に丸めて、距離と旋回方向を日本語にします。

```kotlin
internal fun navSpeech(
    direction: CompassDirection,
    distanceMeters: Double,
    relativeDegrees: Double,
): String {
    if (!distanceMeters.isFinite() || distanceMeters < NAV_ARRIVAL_DISTANCE_METERS) {
        return "目的地はすぐそこです。${servoHint(relativeDegrees)}"
    }
    return "目的地は${direction.label}、${formatNavDistance(distanceMeters)}先です。" +
        servoHint(relativeDegrees)
}
```

実際の出力例:

```
目的地は南西、3.2km先です。右に18度向けてください。
目的地は西、500m先です。サーボは右いっぱいです。
目的地はすぐそこです。まっすぐ向いています。
```

# JSON コマンド

`StackChanNavCommand.toJson(seq)` は副作用のない純粋関数です。送信処理（モック / BLE / Wi-Fi）と分離しておくと、テストで文字列をそのまま固定できます。

```json
{
  "type": "nav",
  "seq": 7,
  "destination": { "name": "東京タワー", "lat": 35.658581, "lon": 139.745433 },
  "bearing": 217.9,
  "relative": 17.9,
  "distance_m": 3191.5,
  "servo": { "pan": 17.9, "tilt": 10.0 },
  "speech": "目的地は南西、3.2km先です。右に18度向けてください。",
  "heading": 200.0
}
```

実際のアプリでは 1 行に圧縮して送ります（改行区切りにしないとパースしづらいため）。M5Stack 側の ack はこうです。

```json
{"type":"ack","seq":7,"pan":17.9,"tilt":10.0}
```

Android 側は `parseStackChanAck()` で `seq` / `pan` / `tilt` を読み戻し、TX / RX のログとして画面に出します。

```kotlin
private val ACK_SEQ = Regex("\"seq\"\\s*:\\s*(-?\\d+)")
private val ACK_PAN = Regex("\"pan\"\\s*:\\s*(-?\\d+(?:\\.\\d+)?)")
private val ACK_TILT = Regex("\"tilt\"\\s*:\\s*(-?\\d+(?:\\.\\d+)?)")
```

Android の `org.json` はユニットテストではスタブになるため、ack のような小さな固定形式は正規表現で読むほうがテストしやすいです（OSRM の記事で使った `JsonReader` と同じ考え方です）。

# 画面の構成

| 要素 | 内容 |
|---|---|
| 地図 | MapLibre OsmBrightJa / Open Mobile Maps（OpenStreetMap Japan）。タップで目的地を更新 |
| 現在地マーカー | デモ用に東京駅へ固定（緑「自」） |
| 目的地マーカー | タップ地点（赤「至」）。初期値は東京タワー |
| ナビライン | 現在地→目的地。白の縁取り＋青の本線 |
| 上部パネル | プロバイダ名、タップ操作のヒント、現在地座標 |
| 数値パネル | 方位 / 8 方位ラベル / 相対角 / 距離 / Pan / Tilt / 目的地座標 |
| 方位スライダー | 端末の向きを 0〜360°（15° 刻み）でシミュレート |
| 仮想ｽﾀｯｸﾁｬﾝ | 真上から見たヘッドを Pan で回転。Tilt は首の傾きで表現 |
| セリフ | 生成した案内文を表示 |
| JSON プレビュー | 次に送る JSON（seq 付き）を等幅フォントで表示 |
| 送信（モック） | seq を進めて TX ログを追加し、ack を疑似生成して RX ログに表示 |
| プロバイダ切り替え | MapLibre ↔ Open Mobile Maps。カメラ位置を引き継ぎ |
| 両方表示 | `fitBounds` で現在地と目的地が入るようにズーム |

地図タップは `MapLibreMapView` / `OpenMobileMapsMapView` の `onMapClick` に同じハンドラを渡しています。

```kotlin
onMapClick = { point ->
    destination = point
    destinationName = "タップ地点"
}
```

目的地が変わったら `fitBounds` で両地点を画面に収めます。

```kotlin
val bounds = GeoRectBounds()
bounds.extend(SIMULATED_CURRENT)
bounds.extend(destination)
activeState.fitBounds(bounds, padding = FIT_BOUNDS_PADDING_PX)
```

## 仮想ｽﾀｯｸﾁｬﾝ

サーボが動く前に、Android 上で「どちらを向くか」を確認できるインジケータを Canvas で描きました。

- 胴体は固定
- ヘッド（円）は Pan 角ぶん `rotate`。0° で画面上（北）を向く
- 顔のパーツ（目 2 つ＋鼻先の三角）をヘッドと一緒に回す
- Tilt は首の付け根の横オフセットで表現
- 上部に ±90° の可動範囲目盛り

```kotlin
rotate(degrees = panDegrees.toFloat(), pivot = headCenter) {
    drawCircle(color = headColor, radius = headRadius, center = headCenter)
    // 目・鼻先も一緒に回る
}
```

実際のサーボ角度と画面のインジケータが同じ `command.panDegrees` を見ているので、「JSON は右 18°なのに絵は左」のようなズレが起きません。

## プロバイダ切り替え

これまでのデモと同じく、切り替え時に相手のカメラ位置を引き継ぎます。

```kotlin
LaunchedEffect(useOpenMobileMaps) {
    if (useOpenMobileMaps) {
        openMobileMapsState.moveCameraTo(mapLibreState.cameraPosition)
    } else {
        mapLibreState.moveCameraTo(openMobileMapsState.cameraPosition)
    }
}
```

ナビライン・マーカー・`onMapClick` はプロバイダ非依存の `MapViewScope` 側に置いているため、切り替えても同じ状態がそのまま出ます。

# M5Stack 側スケッチ

`firmware/stackchan_nav_companion/stackchan_nav_companion.ino` は、USB シリアル（115200bps）で改行区切り JSON を受ける参考実装です。M5Unified / ArduinoJson 7.x / ESP32Servo を使います。

受信部の要点だけ抜き出すと次のとおりです。

```cpp
void handleLine(const char *line) {
  JsonDocument doc;
  if (deserializeJson(doc, line)) { sendError("invalid_json"); return; }
  if (strcmp(doc["type"] | "", "nav") != 0) { sendError("unknown_type"); return; }

  const JsonVariantConst servo = doc["servo"];
  if (servo.isNull()) { sendError("missing_servo"); return; }
  const float pan  = servo["pan"]  | 0.0f;
  const float tilt = servo["tilt"] | 0.0f;

  targetPan  = clampf(pan,  PAN_MIN_DEGREES,  PAN_MAX_DEGREES);   // ±90
  targetTilt = clampf(tilt, TILT_MIN_DEGREES, TILT_MAX_DEGREES);  // 0..45
  lastCommandMs = millis();
  lastSeq = doc["seq"] | -1;

  sendAck(lastSeq);
}
```

受信バッファは `String` 連結ではなく固定長の `char rxLine[]` に積み、`MAX_LINE_LENGTH` を超えた行は行末まで読み捨てて `line_too_long` を 1 回だけ返します。1 バイトごとにエラーを返すとシリアルが詰まるためです。

サーボは 20ms ごとに最大 2.5° ずつ目標へ近づけます。いきなり `write()` するとギアに負荷がかかるのと、首が飛ぶように見えるためです。

```cpp
float stepToward(float current, float target, float maxStep) {
  const float delta = target - current;
  if (std::fabs(delta) <= maxStep) return target;
  return current + (delta > 0 ? maxStep : -maxStep);
}
```

5 秒間コマンドが来なければ正面・水平へ戻します。スマホを閉じたままロボットが固まらないようにするためのウォッチドッグです。

```cpp
if (now - lastCommandMs > LINK_TIMEOUT_MS) {
  targetPan = 0.0f;
  targetTilt = 0.0f;
  linkAlive = false;
}
```

配線はモデルによって Port のピンが違うので、スケッチ冒頭の `PAN_PIN` / `TILT_PIN` を変えてください。サーボは M5Stack の 5V から直接取らず、外部 5V 電源と GND を共通化するのが安全です。

| モデル | Port B | Port C | 備考 |
|---|---|---|---|
| M5Stack Basic / Gray / Fire | G26 / G36 | G16 / G17 | G36 は入力専用 |
| M5Stack Core2 | G26 / G36 | G13 / G14 | |
| M5Stack CoreS3 | G8 / G9 | G17 / G18 | |

日本語セリフは既定フォントでは LCD に出せないため、スケッチでは数値だけを表示し、`doc["speech"]` は TTS（AquesTalk など）へ渡すフックをコメントで残しています。

# テスト

`StackChanNavLogicTest.kt` に 22 件追加しました。主なものを挙げます。

- **方位角**: 北 0° / 東 90° / 南 180° / 西 270°、東京駅→東京タワー 217.884°、全象限で 0〜360°、NaN → 0
- **距離**: 東京駅→東京タワー 3,191.5 m、往復で一致、同一点 0 m、緯度 1° ≈ 111.2 km、NaN → 0
- **相対角**: 350→10 が +20、10→350 が -20、180 は -180、725→355 が +10、NaN → 0
- **Pan**: ±90° クランプ、±90.1° は範囲外、NaN → 0
- **Tilt**: 0 m / 10 m → 40°、255 m → 25°、500 m 以上 → 10°、NaN → 0
- **8 方位**: 22° は北、23° は北東、315° は北西、-10° は北
- **距離表記**: 0 m / 120 m / 999 m / 1.0 km / 3.2 km / 12.0 km
- **セリフ**: 右折・左折・まっすぐ・サーボ限界・到着
- **JSON**: 固定入力に対する完全一致、`"` と `\` のエスケープ、ack のパース

```sh
ANDROID_HOME=/Users/saitoujou/Library/Android/sdk \
  ./gradlew :app:testDebugUnitTest :app:assembleDebug
```

実行結果は **BUILD SUCCESSFUL** です。

# ハマりどころ

- **Kotlin の `Double.mod` は負値でも 0〜360 に収まる。** `%` だと `-90 % 360 = -90` になります。方位の正規化は `mod(360.0)` を使っています。
- **相対角の 180° はどちらに倒すかを決める必要がある。** ここでは半開区間 `[-180, 180)` にして、真後ろは左いっぱい（-180）に統一しました。
- **サーボ角は画面側でもクランプする。** ライブラリやファームウェアだけに任せると、JSON プレビューと実際の角度が食い違います。Android 側で `panDegrees` を確定してから表示・送信しています。
- **距離→Tilt の向きは機体依存。** 見下ろしを正にするか負にするかはサーボの取り付け次第です。`TILT_SERVO_DIRECTION` を -1 にすれば反転できます。
- **JSON は 1 行で送る。** 改行区切りにしているので、pretty print したまま送ると M5Stack 側で行が分割されます。
- **`org.json` は JVM テストでスタブ。** ack のパースを `org.json` に頼らず正規表現にしたのは、ユニットテストで同じコードを検証するためです。
- **この画面は `CatalogScreen` に登録済みです**（デモ ID: `stackchan-nav`）。カタログ一覧から開けます。

# 実機で確かめること（未計測）

| 項目 | 確認内容 |
|---|---|
| サーボの実角度 | Pan ±90° / Tilt 0〜45° が指示どおり動くか。個体差のキャリブレーション |
| 追従速度 | 20ms / 2.5° でカクつかないか。重いサーボなら最大ステップを下げる |
| 通信 | USB シリアルで安定するか。BLE-UART ブリッジにしたときの遅延と取りこぼし |
| 電源 | サーボ 2 個を同時に動かしたときの電圧降下。M5Stack がリセットしないか |
| ウォッチドッグ | アプリを閉じて 5 秒後に正面へ戻るか |
| ack | Android 側の RX ログに、クランプ後の目標角度が返るか |

# スクショ差し込みリスト

- [x] `screenshots/demo-stackchan-nav.png` — 東京駅→東京タワーのナビ（MapLibre）（エミュレータ撮影済み）
- [ ] `screenshots/issue-42-stackchan-nav-omm.png` — 同一カメラの Open Mobile Maps
- [ ] `screenshots/issue-42-stackchan-nav-clamp.png` — 相対角 120° で Pan が +90° にクランプされた状態
- [ ] `screenshots/issue-42-stackchan-nav-sent.png` — 送信（モック）後の TX / RX ログ
- [ ] `screenshots/issue-42-stackchan-nav-m5stack.jpg` — M5Stack とサーボ 2 軸の実機

# まとめ

- 地図タップ → 方位角 → 相対角 → サーボ角、という変換をすべて純粋関数にすると、現地に行かなくてもテストで挙動を固定できます。
- Pan は ±90°、Tilt は距離に応じて 10〜40° にクランプし、届かない角度はセリフでも明示すると、ロボットが「壊れた」ように見えません。
- JSON に `seq` と `heading` を含め、M5Stack が ack を返す形にすると、双方向の状態確認ができます。
- 仮想ｽﾀｯｸﾁｬﾝのインジケータを JSON と同じ値から描くと、デバッグ中に「画面とサーボの向きが違う」問題を切り分けやすくなります。
- MapConductor の `MapViewScope` にナビ要素を置けば、MapLibre / Open Mobile Maps を切り替えても同じナビ画面が動きます。

次は BLE-UART ブリッジと、M5Stack 側の音声読み上げ（AquesTalk）を足して、机の上で本当にしゃべるｽﾀｯｸﾁｬﾝにしたいところです。

# 参考

- [MapConductor](https://github.com/MapConductor)
- [M5Stack](https://m5stack.com/)
- [M5Unified](https://github.com/m5stack/M5Unified)
- [ArduinoJson](https://arduinojson.org/)
- [ESP32Servo](https://github.com/madhephaestus/ESP32Servo)
- [OpenStreetMap](https://www.openstreetmap.org/)
