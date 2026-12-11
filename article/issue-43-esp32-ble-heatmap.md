<!--
タイトル: 【Android】ESP32 の BLE Notify × MapConductor でつくるリアルタイム環境ヒートマップ ― 温度・湿度・CO2 を 18 byte で運ぶ
タグ: Android, Kotlin, JetpackCompose, ESP32, BLE, MapLibre, MapConductor, ヒートマップ
-->

# はじめに

「センサーの値が地図の上でリアルタイムに色づいたら面白い」——今回はそれを、ESP32 と Android だけで組み立てました。ESP32 が BLE Notify で GPS＋温度・湿度・CO2 を送り、Android 側の MapConductor `HeatmapOverlay` が受け取った順に点を追加していくデモです。

作ったものは次の 4 つです。

- `Esp32SensorHeatmapLogic.kt` — BLE ペイロードのパーサ、センサー種別ごとの重み正規化、疑似ストリーム、カメラ引き継ぎ
- `Esp32SensorHeatmapScreen.kt` — リアルタイムにヒートマップ点が増える画面（MapLibre ↔ Open Mobile Maps 切替つき）
- `firmware/esp32_ble_env_sensor/esp32_ble_env_sensor.ino` — DHT22＋MH-Z19B＋GPS を BLE Notify する参考スケッチ
- `Esp32SensorHeatmapLogicTest.kt` — パーサ・正規化・ストリーム・カメラ補正の 42 ケース

実機の ESP32 が手元になくても試せるように、アプリ側には**同じ 18 byte フレームを生成して自分のパーサに通す疑似 BLE ストリーム**を同梱しました。受信経路だけが疑似で、パース以降は実機とまったく同じコードを通ります。

<!-- スクリーンショット: 代表カットは screenshots/demo-esp32-sensor-heatmap.png（ヘッドレスエミュレータ）。Open Mobile Maps と未撮影カットは実機撮影待ち。 -->
![温度ヒートマップが東京駅〜銀座に蓄積していく様子（MapLibre・エミュレータ撮影）](screenshots/demo-esp32-sensor-heatmap.png)

> このスクリーンショットはヘッドレスエミュレータ（MapLibre）で撮影しました。Open Mobile Maps 版と未撮影カットは OpenGL ES 3.2 対応の実機で撮影してください。

> 📷 未撮影（実機撮影待ち）: 同じ履歴を CO2 表示に切り替えた様子 （予定ファイル: `screenshots/issue-43-esp32-heatmap-co2.png`）

> 📷 未撮影（実機撮影待ち）: Open Mobile Maps へ切り替えてもカメラと点が引き継がれる様子 （予定ファイル: `screenshots/issue-43-esp32-heatmap-omm.png`）

完成コード: https://github.com/saitojo1106/mapconductor-prc
画面: `app/src/main/java/com/example/mapconductorprc/demos/Esp32SensorHeatmapScreen.kt`
ロジック: `app/src/main/java/com/example/mapconductorprc/demos/Esp32SensorHeatmapLogic.kt`
テスト: `app/src/test/java/com/example/mapconductorprc/demos/Esp32SensorHeatmapLogicTest.kt`
スケッチ: `firmware/esp32_ble_env_sensor/esp32_ble_env_sensor.ino`

:::note info
本画面は `CatalogScreen` に登録済みです（デモ ID: `esp32-sensor-heatmap`）。ビルドと JVM テスト（全 397 件、うち新規 42 件）は成功していますが、ESP32 実機・BLE の実受信・Open Mobile Maps の描画は未検証です。代表スクリーンショットはヘッドレスエミュレータで撮影済みで、実機カットは未撮影です。
:::

# 結論：今回の設計

| 項目 | 内容 |
|---|---|
| センサー | DHT22（温度・湿度）＋ MH-Z19B（CO2）＋ NEO-6M などの GPS |
| 転送 | BLE Notify。18 byte 固定長バイナリ or JSON（UTF-8） |
| なぜ 18 byte か | 既定 MTU 23 の Notify ペイロード上限 20 byte に収まり、MTU 交渉なしで届く |
| パーサ | 先頭バイトが `{` なら JSON、`0xE5` ならバイナリ。範囲外は理由つきで拒否 |
| 重み | 温度 0–40°C / 湿度 0–100% / CO2 400–2000ppm を 0–1 に正規化し、0.08–1.0 に写像 |
| 描画 | `HeatmapOverlay` に毎フレーム新しい `List<HeatmapPointState>` を渡す |
| 履歴 | 最新 240 点。古い点から落として描画負荷を固定 |
| プロバイダ | MapLibre ↔ Open Mobile Maps。切替時にズーム・チルト・方位を補正して引き継ぎ |
| テスト | パーサ 20 ケース前後＋正規化＋ストリーム＋カメラ補正で計 42 ケース |

# 全体構成

```text
[ESP32]
  DHT22 ──┐
  MH-Z19B ─┼─> 18 byte EnvPacket ── BLE Notify ──> [Android]
  GPS ────┘                                          │
                                          parseEsp32Payload()
                                                     │
                                          esp32HeatmapWeight()
                                                     │
                                     HeatmapPointState のリスト
                                                     │
                              HeatmapOverlay（MapLibre / OMM 共通）
```

ポイントは、**BLE まわりだけがプラットフォーム依存**で、パース以降は純粋な Kotlin に閉じていることです。だから疑似ストリームでも実機でも同じテスト済みコードを通り、地図プロバイダを切り替えても描画ロジックはそのまま使えます。

# BLE ペイロード設計

## 18 byte バイナリ

| offset | 型 | 内容 | スケール |
|---:|---|---|---|
| 0 | `uint8` | magic `0xE5` | — |
| 1 | `uint8` | version `0x01` | — |
| 2 | `uint8` | sequence | 0–255 でラップ |
| 3 | `int32` | latitude | × 1,000,000 |
| 7 | `int32` | longitude | × 1,000,000 |
| 11 | `int16` | temperature | × 100 |
| 13 | `uint16` | humidity | × 100 |
| 15 | `uint16` | CO2 ppm | そのまま |
| 17 | `uint8` | battery | 0–100 % |

固定小数点にしたのは、float の表現揺れを避けて受信側のテストを決定的にするためです。緯度経度は 1e-6 度（約 11cm）まで、温度・湿度は 0.01 単位まで保持できます。

ESP32 はリトルエンディアンなので、スケッチ側は `#pragma pack` した構造体をそのまま `memcpy` 感覚で送れます。Android 側は `ByteBuffer.order(LITTLE_ENDIAN)` で読みます。

```kotlin
internal const val ESP32_BLE_MAGIC = 0xE5
internal const val ESP32_BLE_VERSION = 1
internal const val ESP32_BLE_BINARY_SIZE = 18

private fun parseEsp32Binary(payload: ByteArray): Esp32PacketParseResult {
    if (payload.size < ESP32_BLE_BINARY_SIZE) {
        return Esp32PacketParseResult.Rejected("バイナリ長が不足しています")
    }
    if ((payload[0].toInt() and 0xFF) != ESP32_BLE_MAGIC) {
        return Esp32PacketParseResult.Rejected("magic が一致しません")
    }
    val buffer = ByteBuffer.wrap(payload).order(ByteOrder.LITTLE_ENDIAN)
    val sequence = buffer.get(2).toInt() and 0xFF
    val latitude = buffer.getInt(3) / 1_000_000.0
    val longitude = buffer.getInt(7) / 1_000_000.0
    val temperature = buffer.getShort(11) / 100.0
    val humidity = (buffer.getShort(13).toInt() and 0xFFFF) / 100.0
    val co2 = buffer.getShort(15).toInt() and 0xFFFF
    val battery = (buffer.get(17).toInt() and 0xFF).coerceAtMost(100)
    // …範囲検証して Parsed / Rejected を返す
}
```

`getShort` は符号付きなので、湿度と CO2 は `and 0xFFFF` で符号なしに直します。ここを忘れると 65.535% を超えたあたりから負の湿度になります。地味ですが、バイナリパーサで最初に踏む穴です。

## JSON も同じキーで受ける

デバッグ時は `nRF Connect` などで中身を目視したいことがあります。そこで JSON も受けられるようにしました。

```json
{"seq":12,"lat":35.681236,"lon":139.767125,"t":26.40,"h":58.20,"co2":820,"bat":87}
```

外部 JSON ライブラリは追加せず、固定スキーマ向けの小さな正規表現パーサにしています。`latitude` / `longitude` / `temperature` のような長いキーもエイリアスとして受けます。

```kotlin
private val ESP32_JSON_FIELD_REGEX =
    Regex("\"([A-Za-z][A-Za-z0-9_]*)\"\\s*:\\s*(-?\\d+(?:\\.\\d+)?(?:[eE][+-]?\\d+)?)")
```

汎用 JSON パーサではないので、ネストしたオブジェクトや文字列値は扱えません。あくまで「ファームウェアが吐くフラットな 1 オブジェクト」に限定した割り切りです。本番で複雑なペイロードを受けるなら、素直に kotlinx.serialization を入れるべきです。

## 失敗は握りつぶさず理由を返す

```kotlin
internal sealed interface Esp32PacketParseResult {
    data class Parsed(val packet: Esp32SensorPacket) : Esp32PacketParseResult
    data class Rejected(val reason: String) : Esp32PacketParseResult
}
```

画面には「受信エラー: CO2 が範囲外です（20000 ppm）」のように理由を出します。BLE は電波状況でフレームが壊れることがあるので、落ちずに次の Notify を待つ設計が重要です。デモ画面には**わざと壊れた 3 byte を流す「破損フレーム」ボタン**も置き、拒否経路をその場で確認できるようにしました。

# センサー種別ごとの重み正規化

温度・湿度・CO2 は単位もレンジも違うので、そのまま `weight` に入れると CO2 だけが桁違いに濃くなります。センサーごとに 0–1 へ正規化してから、ヒートマップの重みへ写像します。

| センサー | 生値レンジ | 正規化 |
|---|---|---|
| 温度 | 0–40°C | `(t - 0) / 40` |
| 湿度 | 0–100% | `h / 100` |
| CO2 | 400–2000ppm | `(co2 - 400) / 1600` |

```kotlin
internal fun esp32NormalizedValue(packet: Esp32SensorPacket, sensor: Esp32SensorType): Double {
    val value = sensor.valueOf(packet)
    val span = sensor.maxValue - sensor.minValue
    if (span <= 0.0) return 0.0
    return ((value - sensor.minValue) / span).coerceIn(0.0, 1.0)
}

internal const val ESP32_MIN_HEATMAP_WEIGHT = 0.08

internal fun esp32HeatmapWeight(packet: Esp32SensorPacket, sensor: Esp32SensorType): Double =
    ESP32_MIN_HEATMAP_WEIGHT +
        (1.0 - ESP32_MIN_HEATMAP_WEIGHT) * esp32NormalizedValue(packet, sensor)
```

下限を 0.08 にしているのは、MapConductor のヒートマップが**重み 0 以下の点を描画対象から除外する**ためです。「正常値だから点が消える」ではなく「正常値は薄く見える」にしたかったので、完全な 0 にはしませんでした。

なお湿度は「快適域が真ん中」という見せ方もできますが、今回は他のセンサーと揃えて「高いほど濃い」にしています。用途に応じて、快適域からの距離を重みにする拡張が考えられます。

グラデーションはセンサーごとに変えています。温度は青→緑→黄→赤、湿度は乾燥の琥珀→シアン→濃紺、CO2 は緑→黄→橙→赤です。同じ履歴でも、どの指標を見ているかが色で分かるようにするためです。

# リアルタイムに点を蓄積する UI

## 新しいリストを渡す

`HeatmapPoints` は `List<HeatmapPointState>` を受け取ります。既存の `HeatmapPointState.weight` を書き換えても既定では追随しないため、**更新のたびに新しいリストを作って渡し直す**のが確実です。

```kotlin
var samples by remember {
    mutableStateOf(Esp32SimulatedStream(seed = 43L).prefill(36))
}

val heatmapPoints = remember(samples, sensor) {
    samples.mapIndexed { index, packet ->
        HeatmapPointState(
            position = packet.position,
            weight = esp32HeatmapWeight(packet, sensor),
            id = "esp32-$index-${packet.sequence}",
            extra = index,
        )
    }
}

val mapContent: @Composable MapViewScope.() -> Unit = {
    HeatmapOverlay(state = heatmapState) {
        HeatmapPoints(heatmapPoints)
    }
}
```

240 点 × 400ms 間隔なら、リストの再生成コストは無視できます。数千点を毎秒更新するなら、`HeatmapPointState` を使い回して `trackPointUpdates = true` を検討したほうがよいでしょう。

## 疑似 BLE ストリーム

実機がなくてもデモできるように、送信側も Kotlin で用意しました。

```kotlin
internal class Esp32SimulatedStream(seed: Long = 43L, startSequence: Int = 1) {
    private val random = Random(seed)
    private var index = 0
    private var sequence = startSequence and 0xFF

    fun next(): Esp32SensorPacket {
        val phase = index * 0.23
        // 東京駅→銀座→月島の経路を往復しながら、sin 波＋乱数でセンサー値を揺らす
        val packet = Esp32SensorPacket(
            sequence = sequence,
            position = esp32RoutePosition(index),
            temperatureCelsius = (24.0 + 6.0 * sin(phase) + noise()).coerceIn(0.0, 40.0),
            humidityPercent = (55.0 + 18.0 * sin(phase * 0.7 + 1.2) + noise()).coerceIn(0.0, 100.0),
            co2Ppm = (700.0 + 600.0 * ((sin(phase * 0.5) + 1.0) / 2.0)).roundToInt(),
            batteryPercent = (98 - index / 25).coerceAtLeast(20),
            format = Esp32PayloadFormat.BINARY,
            payloadSize = ESP32_BLE_BINARY_SIZE,
        )
        index += 1
        sequence = (sequence + 1) and 0xFF
        return packet
    }
}
```

画面の再生ループは、生成したパケットを**いったんエンコードしてパーサに通してから**履歴へ追加します。疑似データを直接 `samples` に入れないことで、実機と同じ検証経路を通せます。

```kotlin
LaunchedEffect(streaming, payloadFormat) {
    if (!streaming) return@LaunchedEffect
    while (true) {
        val packet = stream.next()
        val payload = when (payloadFormat) {
            Esp32PayloadFormat.BINARY -> encodeEsp32Binary(packet)
            Esp32PayloadFormat.JSON -> encodeEsp32Json(packet)
        }
        when (val result = parseEsp32Payload(payload)) {
            is Esp32PacketParseResult.Parsed -> {
                samples = appendEsp32Sample(samples, result.packet)
                parseError = null
            }
            is Esp32PacketParseResult.Rejected -> parseError = result.reason
        }
        delay(ESP32_STREAM_INTERVAL_MS)
    }
}
```

`appendEsp32Sample` は最新 240 点だけを残します。

```kotlin
internal fun appendEsp32Sample(
    history: List<Esp32SensorPacket>,
    packet: Esp32SensorPacket,
    limit: Int = ESP32_HISTORY_LIMIT,
): List<Esp32SensorPacket> {
    if (limit <= 0) return emptyList()
    val combined = history + packet
    return if (combined.size <= limit) combined else combined.takeLast(limit)
}
```

## 画面の操作系

- 温度 / 湿度 / CO2 の切替（同じ履歴を別の重みで描き直す）
- BLE 一時停止 / 疑似ストリーム再生
- バイナリ ⇔ JSON の受信モード切替
- 履歴クリア、破損フレーム注入
- MapLibre ↔ Open Mobile Maps 切替

受信フレームは 16 進（バイナリ）または JSON 文字列として画面下部に出しています。`E5 01 2A 04 40 ...` のように先頭 2 バイトが見えれば、magic と version が合っているかの一次確認になります。

# プロバイダ切替とカメラ引き継ぎ

MapLibre と Open Mobile Maps ではカメラの上限が違います。切替時に現在のカメラを読み、移動先の制約へ丸めてから `moveCameraTo` します。

```kotlin
internal enum class Esp32MapProvider(
    val label: String,
    val maxZoom: Double,
    val maxTilt: Double,
) {
    MAPLIBRE("MapLibre", maxZoom = 22.0, maxTilt = 60.0),
    OPEN_MOBILE_MAPS("Open Mobile Maps", maxZoom = 21.0, maxTilt = 0.0),
}
```

```kotlin
val source = when (previousProvider) {
    Esp32MapProvider.MAPLIBRE -> mapLibreState.cameraPosition
    Esp32MapProvider.OPEN_MOBILE_MAPS -> openMobileMapsState.cameraPosition
}
val handoff = esp32CameraHandoff(
    from = previousProvider,
    to = target,
    camera = Esp32CameraSnapshot(
        latitude = source.position.latitude,
        longitude = source.position.longitude,
        zoom = source.zoom,
        tilt = source.tilt,
        bearing = source.bearing,
    ),
)
```

`esp32CameraHandoff` は緯度を Web Mercator の ±85° に、ズームとチルトを移動先の上限に丸め、方位を 0–360° に正規化します。補正が発生したら「ズームを 23.0 → 21.0 に補正」のように文言で返すので、画面に出せば挙動が説明できます。

ヒートマップ点はプロバイダ非依存の `HeatmapPointState` なので、切替後も同じ履歴がそのまま描かれます。これは `HeatmapOverlay` がローカルで PNG タイルを作り、各プロバイダにはラスターレイヤーとして渡しているためです（Issue #4 の記事で詳しく書きました）。

# ESP32 側の参考スケッチ

スケッチは `firmware/esp32_ble_env_sensor/esp32_ble_env_sensor.ino` に置きました。NimBLE-Arduino 2.x、Adafruit DHT、TinyGPS++ の 3 つに依存します。

## 配線例

| ESP32 | 接続先 | 備考 |
|---|---|---|
| GPIO27 | DHT22 DATA | 4.7k〜10k で 3.3V プルアップ |
| GPIO16 (Serial2 RX) | GPS TX | 9600bps |
| GPIO17 (Serial2 TX) | GPS RX | 省略可 |
| GPIO25 (Serial1 RX) | MH-Z19B TX | 9600bps |
| GPIO26 (Serial1 TX) | MH-Z19B RX | — |
| GPIO34 | バッテリー分圧中点 | 100k＋100k、ADC 入力専用 |

## 送信フレーム

```cpp
#pragma pack(push, 1)
struct EnvPacket {
  uint8_t magic;           // 0xE5
  uint8_t version;         // 0x01
  uint8_t sequence;
  int32_t latitudeE6;
  int32_t longitudeE6;
  int16_t temperatureX100;
  uint16_t humidityX100;
  uint16_t co2Ppm;
  uint8_t batteryPercent;
};
#pragma pack(pop)

static_assert(sizeof(EnvPacket) == 18, "EnvPacket must stay 18 bytes");
```

Notify は 1 秒間隔です。

```cpp
envCharacteristic->setValue(reinterpret_cast<const uint8_t *>(&packet), sizeof(packet));
envCharacteristic->notify();
```

MH-Z19B は 9 byte の読み取りコマンドを送り、チェックサムを検証してから CO2 を取り出します。DHT22 は 2 秒間隔、MH-Z19B は 5 秒間隔に間引いています。センサーによって推奨間隔が違うため、Notify の 1 秒とセンサー読み取りを分離するのがコツです。

GPS の Fix が取れない屋内でも試せるように、`USE_FALLBACK_FIX` を 1 にすると東京駅の座標で送信します。実運用では 0 にして Fix 待ちにしてください。

# テスト

パースと正規化は Android API に依存しないので、JVM テストで高速に回せます。42 ケースの内訳は次のとおりです。

| 対象 | ケース例 |
|---|---|
| バイナリパーサ | 往復、18 byte 固定、末尾拡張、短すぎ、magic 不一致、version 不一致、緯度・湿度・CO2 の範囲外、電池のクランプ |
| JSON パーサ | 往復、長いキー、seq/bat 省略時の既定値、CO2 欠落、数値なし、空・空白のみ |
| 正規化 | 温度・湿度・CO2 の 0/中間/1、下限重み、単調性、センサー選択 |
| 疑似ストリーム | 同シードの再現性、sequence の 255→0 ラップ、経路内に収まる、センサー範囲内、prefill |
| 履歴 | 上限で古い点が落ちる、0 以下は空、順序維持 |
| カメラ | 無損失、OMM のズーム・チルト補正、負の方位、非有限値、緯度 85° クランプ |

```bash
ANDROID_HOME=/Users/saitoujou/Library/Android/sdk \
  ./gradlew :app:testDebugUnitTest :app:assembleDebug
# BUILD SUCCESSFUL / 397 tests, 0 failures
```

# ハマりどころ

- **`getShort` の符号**：湿度・CO2 は `and 0xFFFF` を忘れると負値になります。テストで 65.535% 超のケースを入れておくと安心です。
- **重み 0 の点は描かない**：ヒートマップ実装が 0 以下を除外します。正常値を「消す」のではなく「薄く見せる」なら下限を 0.05〜0.1 に。
- **点の更新はリスト差し替え**：`HeatmapPointState.weight` を書き換えるだけでは既定で追随しません。新しいリストを渡すか `trackPointUpdates = true` にします。
- **BLE の MTU**：18 byte は既定 MTU 23 の Notify 上限 20 byte に収まるので交渉不要です。JSON は 100 byte 前後になるため、MTU を 247 などへ広げるか、分割を前提にしてください。
- **実機 BLE 受信は未実装**：このデモは疑似ストリームのみです。実機の中央側（`BluetoothLeScanner` / `BluetoothGatt`）を足す場合は、Android 12 以降の `BLUETOOTH_SCAN` / `BLUETOOTH_CONNECT` と位置情報の権限、スキャンフィルタ、Notify の有効化（CCC ディスクリプタ）が必要です。
- **MH-Z19B の精度**：初回は 3 分程度のプリヒートが必要で、基準値合わせ（キャリブレーション）をしないと屋外相当の 400ppm からずれます。デモ値はそのまま信じないでください。
- **Open Mobile Maps は実機必須**：OpenGL ES 3.2 非対応のエミュレータでは地図が描画されません。
- **GPS のフォールバック**：屋内デモ用に東京駅固定座標を送るモードを入れています。本番では Fix が取れるまで送らない設定にしてください。

# 実機での確認 TODO

- [ ] ESP32 実機から 18 byte Notify を受信してヒートマップに反映
- [ ] JSON ペイロード（MTU 拡張あり）で受信
- [ ] MapLibre と Open Mobile Maps で同じ履歴の見え方を比較
- [ ] 240 点到達時の描画フレームレートとタイル再生成の追従
- [ ] 画面回転・バックグラウンド移行時のストリーム停止と復帰

# スクリーンショット差し込みリスト

- [ ] `screenshots/issue-43-esp32-heatmap-temperature.png` — 温度ヒートマップ（MapLibre）
- [ ] `screenshots/issue-43-esp32-heatmap-co2.png` — CO2 に切り替えた同一履歴
- [ ] `screenshots/issue-43-esp32-heatmap-json.png` — JSON 受信モードとフレーム表示
- [ ] `screenshots/issue-43-esp32-heatmap-omm.png` — Open Mobile Maps へ切替後
- [ ] `screenshots/issue-43-esp32-heatmap-device.jpg` — ESP32＋センサーの配線

# まとめ

- BLE Notify のペイロードは **18 byte 固定長**にすると、MTU 交渉なしで届き、パースもテストも決定的になります。JSON はデバッグ用の併用が現実的です。
- センサー値は単位ごとに 0–1 へ正規化してから重みへ写像すると、温度・湿度・CO2 を同じヒートマップで比較できます。重みの下限を切らないのがコツです。
- リアルタイム更新は**新しい点リストを渡し直す**のが最短ルートです。履歴上限を決めて描画負荷を固定しましょう。
- パース以降を純粋 Kotlin に閉じると、疑似ストリーム・実機・プロバイダ切替のすべてで同じコードを使い回せます。

次は実際に複数台の ESP32 を配置して、フロアごとの CO2 マップを作ってみたいところです。

# 参考リンク

- [MapConductor](https://mapconductor.com/)
- [MapConductor/android-heatmap](https://github.com/MapConductor/android-heatmap)
- [NimBLE-Arduino](https://github.com/h2zero/NimBLE-Arduino)
- [TinyGPSPlus](https://github.com/mikalhart/TinyGPSPlus)
- [MH-Z19B データシート（Winsen）](https://www.winsen-sensor.com/d/files/infrared-gas-sensor/mh-z19b-co2-ver1_0.pdf)
- [Android: Bluetooth Low Energy](https://developer.android.com/develop/connectivity/bluetooth/ble/ble-overview)
