# ｽﾀｯｸﾁｬﾝ GPS おさんぽファームウェア

M5Stack Core2 + GPS Unit から現在地・方位・機嫌・セリフを 1 秒ごとに送る Arduino スケッチです。Android 側の `StackChanWalkScreen.kt` と同じ JSON 形式を使います。

## 配線

| GPS Unit | M5Stack Core2 | 備考 |
|---|---|---|
| TX | GPIO13（Port C RX） | `GPS_RX_PIN` |
| RX | GPIO14（Port C TX） | `GPS_TX_PIN` |
| 5V | Port C 5V | |
| GND | Port C GND | |

M5Stack Basic / Gray の Port C は GPIO16/17 です。スケッチ冒頭の `GPS_RX_PIN` / `GPS_TX_PIN` を基板に合わせて変更してください。GPS Unit の UART は 9600bps 固定です。

> Port C の 5V は本体の USB 給電に依存します。GPS の起動電流で電圧が落ちる場合は、外部 5V 電源を使い GND を共通化してください。UART のロジックレベルは 3.3V 前提です。

## ライブラリ

Arduino IDE のライブラリマネージャから次を入れます。

- `M5Unified`（M5Stack）
- `TinyGPSPlus`（Mikal Hart）
- `WebSockets`（Markus Sattler / Links2004）

BLE は ESP32 Arduino コア同梱の `BLEDevice` を使います。

## 設定

スケッチ冒頭の以下を自分の環境に合わせます。**認証情報をコミットしないでください。**

```cpp
static const char *WIFI_SSID = "YOUR_WIFI_SSID";
static const char *WIFI_PASSWORD = "YOUR_WIFI_PASSWORD";
static const char *WS_HOST = "192.168.1.20";
static const uint16_t WS_PORT = 8765;
static const char *WS_PATH = "/";
```

Wi-Fi が未設定・圏外でも BLE だけで動きます。GPS の Fix が取れるまではパケットを送りません（`Waiting for GPS...` 表示）。

## 送信パケット

```json
{"lat":35.681200,"lng":139.767100,"heading":72.5,"mood":"happy","speech":"おさんぽ行こう！","battery":78}
```

| キー | 型 | 内容 |
|---|---|---|
| `lat` | number | 緯度（-90〜90） |
| `lng` | number | 経度（-180〜180） |
| `heading` | number | 進行方位 0〜360（0=北、時計回り） |
| `mood` | string | `happy` / `excited` / `calm` / `sleepy` / `tired` |
| `speech` | string | セリフ（60文字を超えるとアプリ側で切り詰め） |
| `battery` | number | 電池残量 0〜100 |

## BLE

Nordic UART Service 互換です。

| 用途 | UUID |
|---|---|
| Service | `6E400001-B5A3-F393-E0A9-E50E24DCCA9E` |
| TX（Notify） | `6E400003-B5A3-F393-E0A9-E50E24DCCA9E` |
| RX（Write） | `6E400002-B5A3-F393-E0A9-E50E24DCCA9E` |

デバイス名は `StackChan-Walk`。`BLEDevice::setMTU(517)` を呼んでいますが、環境によっては Notify が 20 バイト単位に分割されます。しかも 20 バイト境界は UTF-8 の途中に落ちる可能性があるため、**受信側は文字列ではなくバイト列で連結し、パケット全体が揃ってから UTF-8 デコード**してください。ファームウェア側でも文字境界に合わせて分割していますが、受信側は二重に防御しておくのが安全です。

```kotlin
// Android 側の受け取りイメージ
private val receiveBuffer = ByteArrayOutputStream()

fun onNotify(bytes: ByteArray) {
    receiveBuffer.write(bytes)
    val buffered = receiveBuffer.toByteArray()
    // JSON の終端 '}' は ASCII なので、バイト列のまま探してよい。
    val end = buffered.indexOf('}'.code.toByte())
    if (end < 0) return
    val packet = buffered.copyOfRange(0, end + 1).toString(Charsets.UTF_8)
    val rest = buffered.copyOfRange(end + 1, buffered.size)
    receiveBuffer.reset()
    receiveBuffer.write(rest)
    val result = parseStackChanPacket(packet)
    // result を StackChanWalkState.receive(...) へ渡す
}
```

`String(bytes, Charsets.UTF_8)` を Notify ごとに呼ぶと、日本語が分割された瞬間に U+FFFD（置換文字）へ化けて JSON パースが失敗します。

## WebSocket

`ws://<WS_HOST>:<WS_PORT><WS_PATH>` へテキストフレームで 1 秒ごとに送ります。PC で動作確認するなら `websocat` が手軽です。

```bash
websocat -s 8765
```

Android 実機から PC の WebSocket へ繋ぐ場合は、同じ LAN に置くか `adb reverse tcp:8765 tcp:8765` を使ってください。

## 動作の目安

- 起動直後: BLE アドバタイズ開始、Wi-Fi 接続試行、GPS 待ち
- Fix 後: 1 秒ごとに BLE Notify と WebSocket 送信
- 停止中: `course` が不定になるため、前回位置との差分から方位を計算
- 電池 12% 以下: `mood` を `sleepy` に固定
- 1.25m/s 以上: `excited`、20 分経過: `tired`、ほぼ停止: `calm`

このスケッチはリファレンスです。ビルドは Arduino IDE / arduino-cli で M5Stack Core2 ボードを選んで行ってください。
