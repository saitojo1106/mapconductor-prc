/*
 * ｽﾀｯｸﾁｬﾝ GPS おさんぽファームウェア（M5Stack Core2 / Arduino ESP32）
 *
 * GPS Unit（NMEA, UART 9600bps）から現在地と方位を読み、
 * 1 秒ごとに BLE（Nordic UART 風 Notify）と WebSocket の両方へ
 * 1 行 JSON を送信するリファレンス実装。
 *
 * パケット例:
 * {"lat":35.681200,"lng":139.767100,"heading":72.5,"mood":"happy","speech":"おさんぽ行こう！","battery":78}
 *
 * 必要なライブラリ（Arduino IDE のライブラリマネージャ）:
 *   - M5Unified            (M5Stack)
 *   - TinyGPSPlus          (Mikal Hart)
 *   - WebSockets           (Markus Sattler / Links2004)
 * BLE は ESP32 Arduino コア同梱の BLEDevice を使う。
 *
 * 配線（Core2 の Port C に GPS Unit を接続する例）:
 *   GPS Unit TX -> GPIO13 (Core2 Port C の RX)
 *   GPS Unit RX -> GPIO14 (Core2 Port C の TX)
 *   VCC 5V / GND は Port C から供給
 *   ※ M5Stack Basic/Gray は Port C が GPIO16/17。基板に合わせて変更する。
 */

#include <M5Unified.h>
#include <WiFi.h>
#include <WebSocketsClient.h>
#include <TinyGPSPlus.h>
#include <BLEDevice.h>
#include <BLEServer.h>
#include <BLEUtils.h>
#include <BLE2902.h>

// ---- 設定（コミット前に自分の環境へ。認証情報は公開しない）----------------
static const char *WIFI_SSID = "YOUR_WIFI_SSID";
static const char *WIFI_PASSWORD = "YOUR_WIFI_PASSWORD";
static const char *WS_HOST = "192.168.1.20";  // Android 側ブリッジ or PC
static const uint16_t WS_PORT = 8765;
static const char *WS_PATH = "/";

// ---- GPS / 送信間隔 -------------------------------------------------------
static const int GPS_RX_PIN = 13;
static const int GPS_TX_PIN = 14;
static const uint32_t GPS_BAUD = 9600;
static const uint32_t SEND_INTERVAL_MS = 1000;
static const uint32_t WIFI_RETRY_MS = 15000;
static const uint32_t WS_RETRY_MS = 5000;

// BLE は MTU を広げても 20 バイト単位に分割されることがあるため、
// 受信側は「Notify を連結してから JSON として解釈する」実装にする。
// ここでは MTU 交渉に失敗しても動くよう、あえて最小の 20 バイトで刻む。
static const size_t BLE_CHUNK_BYTES = 20;
static const uint32_t BLE_CHUNK_DELAY_MS = 6;

// Nordic UART Service 互換の UUID。Android 側は TX を Notify 購読する。
static const char *BLE_SERVICE_UUID = "6E400001-B5A3-F393-E0A9-E50E24DCCA9E";
static const char *BLE_TX_UUID = "6E400003-B5A3-F393-E0A9-E50E24DCCA9E";
static const char *BLE_RX_UUID = "6E400002-B5A3-F393-E0A9-E50E24DCCA9E";

TinyGPSPlus gps;
WebSocketsClient webSocket;

BLEServer *bleServer = nullptr;
BLECharacteristic *txCharacteristic = nullptr;
bool bleConnected = false;
bool wsConnected = false;
bool wsConfigured = false;

unsigned long lastSendAt = 0;
unsigned long lastWifiAttemptAt = 0;
unsigned long lastWsAttemptAt = 0;
unsigned long startedAt = 0;
unsigned long lastSpeechAt = 0;
uint32_t speechStep = 0;

// 最後に有効だった測位。GPS が一時的に切れても直前の地点を使う。
bool hasFix = false;
double lastLat = 0.0;
double lastLng = 0.0;
double lastHeading = 0.0;
double lastSpeedMps = 0.0;

char jsonPacket[420];

// ---- BLE -----------------------------------------------------------------
class BleServerCallbacks : public BLEServerCallbacks {
  void onConnect(BLEServer *server) override {
    bleConnected = true;
    Serial.println("[BLE] central connected");
  }

  void onDisconnect(BLEServer *server) override {
    bleConnected = false;
    Serial.println("[BLE] central disconnected, advertising again");
    server->startAdvertising();
  }
};

void setupBle() {
  BLEDevice::init("StackChan-Walk");
  BLEDevice::setMTU(517);

  bleServer = BLEDevice::createServer();
  bleServer->setCallbacks(new BleServerCallbacks());

  BLEService *service = bleServer->createService(BLE_SERVICE_UUID);
  txCharacteristic = service->createCharacteristic(
      BLE_TX_UUID,
      BLECharacteristic::PROPERTY_NOTIFY | BLECharacteristic::PROPERTY_READ);
  txCharacteristic->addDescriptor(new BLE2902());

  // Android から指示を送りたくなったとき用（今は読み捨て）。
  BLECharacteristic *rxCharacteristic = service->createCharacteristic(
      BLE_RX_UUID,
      BLECharacteristic::PROPERTY_WRITE | BLECharacteristic::PROPERTY_WRITE_NR);
  (void)rxCharacteristic;

  service->start();

  BLEAdvertising *advertising = BLEDevice::getAdvertising();
  advertising->addServiceUUID(BLE_SERVICE_UUID);
  advertising->setScanResponse(true);
  advertising->setMinPreferred(0x06);
  advertising->setMaxPreferred(0x12);
  BLEDevice::startAdvertising();
  Serial.println("[BLE] advertising as StackChan-Walk");
}

// ---- WebSocket -----------------------------------------------------------
void onWebSocketEvent(WStype_t type, uint8_t *payload, size_t length) {
  switch (type) {
    case WStype_CONNECTED:
      wsConnected = true;
      Serial.printf("[WS] connected %s:%u%s\n", WS_HOST, WS_PORT, WS_PATH);
      break;
    case WStype_DISCONNECTED:
      wsConnected = false;
      Serial.println("[WS] disconnected");
      break;
    case WStype_TEXT:
      // 将来、Android から歩行の一時停止や表情指示を受け取るならここで処理する。
      Serial.printf("[WS] recv %u bytes\n", (unsigned)length);
      break;
    default:
      break;
  }
}

void connectWifi() {
  if (WiFi.status() == WL_CONNECTED) return;
  unsigned long now = millis();
  if (now - lastWifiAttemptAt < WIFI_RETRY_MS) return;
  lastWifiAttemptAt = now;

  Serial.printf("[WiFi] connecting to %s\n", WIFI_SSID);
  WiFi.mode(WIFI_STA);
  WiFi.begin(WIFI_SSID, WIFI_PASSWORD);
}

void ensureWebSocket() {
  if (WiFi.status() != WL_CONNECTED) return;
  if (wsConnected || wsConfigured) return;
  unsigned long now = millis();
  if (now - lastWsAttemptAt < WS_RETRY_MS) return;
  lastWsAttemptAt = now;

  // begin() は 1 回だけ呼ぶ。繰り返し呼ぶとクライアント状態が初期化され、
  // 再接続待ちの間にハンドシェイクをやり直してしまう。
  webSocket.begin(WS_HOST, WS_PORT, WS_PATH);
  webSocket.onEvent(onWebSocketEvent);
  webSocket.setReconnectInterval(WS_RETRY_MS);
  wsConfigured = true;
  Serial.println("[WS] connecting...");
}

// ---- GPS / 状態推定 -------------------------------------------------------
double toRadians(double degrees) { return degrees * PI / 180.0; }

double distanceMeters(double lat1, double lng1, double lat2, double lng2) {
  const double earthRadius = 6371000.0;
  double dLat = toRadians(lat2 - lat1);
  double dLng = toRadians(lng2 - lng1);
  double a = sin(dLat / 2) * sin(dLat / 2) +
             cos(toRadians(lat1)) * cos(toRadians(lat2)) *
                 sin(dLng / 2) * sin(dLng / 2);
  return earthRadius * 2.0 * atan2(sqrt(a), sqrt(1.0 - a));
}

double bearingDegrees(double lat1, double lng1, double lat2, double lng2) {
  double y = sin(toRadians(lng2 - lng1)) * cos(toRadians(lat2));
  double x = cos(toRadians(lat1)) * sin(toRadians(lat2)) -
             sin(toRadians(lat1)) * cos(toRadians(lat2)) * cos(toRadians(lng2 - lng1));
  double bearing = atan2(y, x) * 180.0 / PI;
  return fmod(bearing + 360.0, 360.0);
}

void updateFromGps() {
  while (Serial2.available() > 0) {
    gps.encode(Serial2.read());
  }
  if (!gps.location.isValid() || !gps.location.isUpdated()) return;

  double lat = gps.location.lat();
  double lng = gps.location.lng();
  double speed = gps.speed.isValid() ? gps.speed.mps() : 0.0;

  // 停止中は course が 0 や不定になるため、前回位置との差分から方位を出す。
  double heading = lastHeading;
  if (hasFix && distanceMeters(lastLat, lastLng, lat, lng) > 1.0) {
    heading = bearingDegrees(lastLat, lastLng, lat, lng);
  } else if (gps.course.isValid() && speed > 0.4) {
    heading = gps.course.deg();
  }

  lastLat = lat;
  lastLng = lng;
  lastHeading = heading;
  lastSpeedMps = speed;
  hasFix = true;
}

int readBatteryPercent() {
  int level = static_cast<int>(M5.Power.getBatteryLevel());
  if (level < 0) return 0;
  if (level > 100) return 100;
  return level;
}

const char *chooseMood(int batteryPercent) {
  unsigned long walkingSeconds = (millis() - startedAt) / 1000;
  if (batteryPercent <= 12) return "sleepy";
  if (lastSpeedMps > 1.25) return "excited";
  if (walkingSeconds > 20UL * 60UL) return "tired";
  if (lastSpeedMps < 0.15) return "calm";
  return "happy";
}

const char *chooseSpeech(const char *mood, uint32_t step) {
  static const char *happy[] = {"おさんぽ、たのしいね！", "いい風だね〜", "きょうも元気にいこう！"};
  static const char *excited[] = {"わあ、はやい！", "いっしょに走ろう！", "ここ、すき！"};
  static const char *calm[] = {"のんびり歩こうね", "空がきれいだね", "いっしょだと、うれしいな"};
  static const char *sleepy[] = {"ねむくなってきちゃった…", "ふわぁ…", "おうち帰ったらねようね"};
  static const char *tired[] = {"ちょっと休憩しようか", "つかれたよぉ…", "ベンチ、さがそ？"};

  const char **lines = happy;
  size_t count = sizeof(happy) / sizeof(happy[0]);
  if (strcmp(mood, "excited") == 0) {
    lines = excited;
  } else if (strcmp(mood, "calm") == 0) {
    lines = calm;
  } else if (strcmp(mood, "sleepy") == 0) {
    lines = sleepy;
  } else if (strcmp(mood, "tired") == 0) {
    lines = tired;
  }
  return lines[step % count];
}

// JSON 文字列内へ埋め込むため、引用符・バックスラッシュ・制御文字だけを壊さずエスケープする。
void escapeJson(const char *source, char *destination, size_t destinationSize) {
  size_t out = 0;
  for (size_t i = 0; source[i] != '\0' && out + 1 < destinationSize; i++) {
    char c = source[i];
    if (c == '"' || c == '\\') {
      if (out + 2 >= destinationSize) break;
      destination[out++] = '\\';
      destination[out++] = c;
    } else if (static_cast<unsigned char>(c) < 0x20) {
      destination[out++] = ' ';
    } else {
      destination[out++] = c;
    }
  }
  destination[out] = '\0';
}

void buildPacket(const char *mood, int battery) {
  if (millis() - lastSpeechAt > 8000) {
    lastSpeechAt = millis();
    speechStep++;
  }
  const char *speech = chooseSpeech(mood, speechStep);

  char escapedSpeech[220];
  escapeJson(speech, escapedSpeech, sizeof(escapedSpeech));

  int written = snprintf(
      jsonPacket,
      sizeof(jsonPacket),
      "{\"lat\":%.6f,\"lng\":%.6f,\"heading\":%.1f,\"mood\":\"%s\",\"speech\":\"%s\",\"battery\":%d}",
      lastLat,
      lastLng,
      fmod(lastHeading + 360.0, 360.0),
      mood,
      escapedSpeech,
      battery);
  if (written < 0 || static_cast<size_t>(written) >= sizeof(jsonPacket)) {
    // 途中で切れた JSON は受信側で必ずパース失敗になる。送らずに捨てる。
    jsonPacket[0] = '\0';
    Serial.println("[JSON] packet overflow, skipped");
  }
}

// Notify の分割位置が UTF-8 の途中に落ちると、受信側が Notify 単位で
// String 化したときに日本語が壊れる。境界を文字の先頭まで戻す。
size_t nextChunkSize(const char *text, size_t length, size_t offset) {
  size_t chunk = length - offset;
  if (chunk > BLE_CHUNK_BYTES) chunk = BLE_CHUNK_BYTES;
  while (chunk > 1 &&
         (static_cast<unsigned char>(text[offset + chunk]) & 0xC0) == 0x80) {
    chunk--;
  }
  return chunk;
}

void sendOverBle() {
  if (!bleConnected || txCharacteristic == nullptr) return;
  size_t length = strlen(jsonPacket);
  if (length == 0) return;
  for (size_t offset = 0; offset < length;) {
    size_t chunk = nextChunkSize(jsonPacket, length, offset);
    txCharacteristic->setValue(
        reinterpret_cast<uint8_t *>(jsonPacket + offset), chunk);
    txCharacteristic->notify();
    offset += chunk;
    delay(BLE_CHUNK_DELAY_MS);
  }
}

void drawStatus(const char *mood, int battery) {
  M5.Display.fillScreen(TFT_BLACK);
  M5.Display.setCursor(0, 0);
  M5.Display.setTextColor(TFT_WHITE, TFT_BLACK);
  M5.Display.setTextSize(2);
  M5.Display.printf("StackChan walk\n");
  M5.Display.setTextSize(1);
  M5.Display.printf("mood  : %s\n", mood);
  M5.Display.printf("batt  : %d%%\n", battery);
  M5.Display.printf("sats  : %d\n", gps.satellites.value());
  M5.Display.printf("speed : %.2f m/s\n", lastSpeedMps);
  M5.Display.printf("BLE   : %s\n", bleConnected ? "connected" : "advertising");
  M5.Display.printf("WS    : %s\n", wsConnected ? "connected" : "waiting");
  M5.Display.printf("fix   : %.6f, %.6f\n", lastLat, lastLng);
}

void setup() {
  auto config = M5.config();
  M5.begin(config);
  M5.Display.setTextSize(2);
  M5.Display.println("StackChan walk boot...");

  Serial.begin(115200);
  // Core2 の Port C は GPIO13=RX / GPIO14=TX。Basic は 16/17 に変更する。
  Serial2.begin(GPS_BAUD, SERIAL_8N1, GPS_RX_PIN, GPS_TX_PIN);

  startedAt = millis();
  lastSpeechAt = millis();
  // 初回ループで待たずに接続を試す。
  lastWifiAttemptAt = millis() - WIFI_RETRY_MS;
  lastWsAttemptAt = millis() - WS_RETRY_MS;

  setupBle();
  connectWifi();
}

void loop() {
  M5.update();
  updateFromGps();
  connectWifi();
  ensureWebSocket();
  webSocket.loop();

  if (millis() - lastSendAt >= SEND_INTERVAL_MS) {
    lastSendAt = millis();
    if (!hasFix) {
      M5.Display.setCursor(0, 0);
      M5.Display.setTextColor(TFT_YELLOW, TFT_BLACK);
      M5.Display.setTextSize(2);
      M5.Display.println("Waiting for GPS...");
      delay(100);
      return;
    }

    const int battery = readBatteryPercent();
    const char *mood = chooseMood(battery);
    buildPacket(mood, battery);
    if (jsonPacket[0] != '\0') {
      sendOverBle();
      if (wsConnected) {
        webSocket.sendTXT(jsonPacket);
      }
      Serial.println(jsonPacket);
    }
    drawStatus(mood, battery);
  }

  delay(5);
}
