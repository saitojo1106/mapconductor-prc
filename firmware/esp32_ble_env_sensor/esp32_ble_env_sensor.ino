/**
 * ESP32 BLE 環境センサー × MapConductor ヒートマップ用の参考スケッチ
 *
 * 構成:
 *   - DHT22           : 温度・湿度
 *   - MH-Z19B (UART)  : CO2 濃度
 *   - NEO-6M 等 (UART): GPS（TinyGPS++）
 *   - BLE Notify      : MapConductor デモ画面と同じ 18 byte バイナリ、または JSON
 *
 * ペイロード（バイナリ / リトルエンディアン / 18 byte）
 *   offset 0  : uint8   magic       = 0xE5
 *   offset 1  : uint8   version     = 0x01
 *   offset 2  : uint8   sequence    = 0..255 でラップ
 *   offset 3  : int32   latitude    × 1e6
 *   offset 7  : int32   longitude   × 1e6
 *   offset 11 : int16   temperature × 100
 *   offset 13 : uint16  humidity    × 100
 *   offset 15 : uint16  CO2 ppm
 *   offset 17 : uint8   battery     = 0..100 %
 *
 * 18 byte は BLE 既定 MTU 23 の Notify ペイロード上限 20 byte に収まるため、
 * MTU ネゴシエーションなしでも受信できます。
 *
 * 配線例（ESP32 DevKit / 3.3V ロジック）
 *   DHT22 DATA        -> GPIO27（4.7k〜10k で 3.3V プルアップ）
 *   GPS TX            -> GPIO16（Serial2 RX）
 *   GPS RX            -> GPIO17（Serial2 TX、省略可）
 *   MH-Z19B TX        -> GPIO25（Serial1 RX）
 *   MH-Z19B RX        -> GPIO26（Serial1 TX）
 *   バッテリー分圧中点 -> GPIO34（100k + 100k、ADC 入力専用ピン）
 *
 * 依存ライブラリ（Arduino IDE のライブラリマネージャから導入）
 *   - NimBLE-Arduino 2.x
 *   - DHT sensor library (Adafruit) + Adafruit Unified Sensor
 *   - TinyGPSPlus (Mikal Hart)
 */

#include <NimBLEDevice.h>
#include <DHT.h>
#include <TinyGPSPlus.h>

// JSON で送りたい場合は 1 にする。デモ画面側の「JSON に切替」と同じキー名。
#define USE_JSON_PAYLOAD 0

// GPS の Fix が取れない屋内デモ用のフォールバック座標（東京駅）。
#define USE_FALLBACK_FIX 1
static const double FALLBACK_LATITUDE = 35.681236;
static const double FALLBACK_LONGITUDE = 139.767125;

#define BLE_DEVICE_NAME "ESP32-ENV-43"
#define ENV_SERVICE_UUID "4fafc201-1fb5-459e-8fcc-c5c9c331914b"
#define ENV_CHARACTERISTIC_UUID "beb5483e-36e1-4688-b7f5-ea07361b26a8"

#define DHT_PIN 27
#define DHT_TYPE DHT22

#define GPS_BAUD 9600
#define CO2_BAUD 9600

#define BATTERY_ADC_PIN 34
#define BATTERY_DIVIDER_RATIO 2.0f
#define BATTERY_FULL_VOLTAGE 4.2f
#define BATTERY_EMPTY_VOLTAGE 3.3f

#define NOTIFY_INTERVAL_MS 1000

#pragma pack(push, 1)
struct EnvPacket {
  uint8_t magic;
  uint8_t version;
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

static const uint8_t PACKET_MAGIC = 0xE5;
static const uint8_t PACKET_VERSION = 0x01;

DHT dht(DHT_PIN, DHT_TYPE);
TinyGPSPlus gps;
NimBLECharacteristic *envCharacteristic = nullptr;

uint8_t sequence = 0;
float lastTemperature = NAN;
float lastHumidity = NAN;
uint16_t lastCo2 = 0;
unsigned long lastDhtReadMs = 0;
unsigned long lastNotifyMs = 0;

// MH-Z19B に読み取りコマンドを送り、9 byte 応答から CO2 を取り出す。
// 応答が揃わない・チェックサム不一致の場合は false を返し、直前値を保持する。
bool readCo2Ppm(uint16_t &ppm) {
  static const uint8_t command[9] = {0xFF, 0x01, 0x86, 0x00, 0x00, 0x00, 0x00, 0x00, 0x79};
  while (Serial1.available() > 0) {
    Serial1.read();
  }
  Serial1.write(command, sizeof(command));
  Serial1.flush();

  uint8_t response[9] = {0};
  unsigned long startedAt = millis();
  size_t received = 0;
  while (received < sizeof(response) && millis() - startedAt < 500) {
    if (Serial1.available() > 0) {
      response[received++] = static_cast<uint8_t>(Serial1.read());
    }
  }
  if (received < sizeof(response) || response[0] != 0xFF || response[1] != 0x86) {
    return false;
  }

  uint8_t checksum = 0;
  for (size_t i = 1; i < 8; i++) {
    checksum += response[i];
  }
  checksum = static_cast<uint8_t>(0xFF - checksum + 1);
  if (checksum != response[8]) {
    return false;
  }

  ppm = static_cast<uint16_t>(response[2]) * 256 + response[3];
  return true;
}

uint8_t readBatteryPercent() {
  uint32_t millivolts = analogReadMilliVolts(BATTERY_ADC_PIN);
  float voltage = (millivolts / 1000.0f) * BATTERY_DIVIDER_RATIO;
  float ratio = (voltage - BATTERY_EMPTY_VOLTAGE) / (BATTERY_FULL_VOLTAGE - BATTERY_EMPTY_VOLTAGE);
  ratio = constrain(ratio, 0.0f, 1.0f);
  return static_cast<uint8_t>(ratio * 100.0f);
}

void readGpsIfAvailable() {
  while (Serial2.available() > 0) {
    gps.encode(Serial2.read());
  }
}

void notifyBinary(const EnvPacket &packet) {
  envCharacteristic->setValue(reinterpret_cast<const uint8_t *>(&packet), sizeof(packet));
  envCharacteristic->notify();
}

void notifyJson(const EnvPacket &packet, double latitude, double longitude) {
  char buffer[160];
  int length = snprintf(
      buffer,
      sizeof(buffer),
      "{\"seq\":%u,\"lat\":%.6f,\"lon\":%.6f,\"t\":%.2f,\"h\":%.2f,\"co2\":%u,\"bat\":%u}",
      static_cast<unsigned>(packet.sequence),
      latitude,
      longitude,
      packet.temperatureX100 / 100.0,
      packet.humidityX100 / 100.0,
      static_cast<unsigned>(packet.co2Ppm),
      static_cast<unsigned>(packet.batteryPercent));
  // snprintf の戻り値は「書きたい長さ」。バッファを超えたら切り詰められているので送らない。
  if (length <= 0 || static_cast<size_t>(length) >= sizeof(buffer)) {
    Serial.println("JSON payload overflow, skip notify");
    return;
  }
  envCharacteristic->setValue(
      reinterpret_cast<const uint8_t *>(buffer),
      static_cast<size_t>(length));
  envCharacteristic->notify();
}

void setup() {
  Serial.begin(115200);
  // MH-Z19B の応答待ち（最大 500ms）の間に GPS が 9600bps で約 480 バイト届く。
  // 既定の 256 バイトだと取りこぼすため、RX バッファを広げてから begin する。
  Serial2.setRxBufferSize(1024);
  Serial1.begin(CO2_BAUD, SERIAL_8N1, 25, 26);
  Serial2.begin(GPS_BAUD, SERIAL_8N1, 16, 17);
  dht.begin();

  // ADC は 11dB 減衰で 0〜3.3V を測る。
  pinMode(BATTERY_ADC_PIN, INPUT);
  analogSetPinAttenuation(BATTERY_ADC_PIN, ADC_11db);

  NimBLEDevice::init(BLE_DEVICE_NAME);
  NimBLEDevice::setPower(ESP_PWR_LVL_P9);

  NimBLEServer *server = NimBLEDevice::createServer();
  NimBLEService *service = server->createService(ENV_SERVICE_UUID);
  envCharacteristic = service->createCharacteristic(
      ENV_CHARACTERISTIC_UUID,
      NIMBLE_PROPERTY::NOTIFY | NIMBLE_PROPERTY::READ);
  service->start();

  NimBLEAdvertising *advertising = NimBLEDevice::getAdvertising();
  advertising->addServiceUUID(ENV_SERVICE_UUID);
  advertising->setName(BLE_DEVICE_NAME);
  advertising->start();

  Serial.printf("BLE advertising as %s\n", BLE_DEVICE_NAME);
}

void loop() {
  readGpsIfAvailable();

  unsigned long now = millis();

  // DHT22 は 2 秒間隔以上で読む。読めなかった場合は直前値を維持する。
  if (now - lastDhtReadMs >= 2000) {
    lastDhtReadMs = now;
    float humidity = dht.readHumidity();
    float temperature = dht.readTemperature();
    if (!isnan(humidity)) {
      lastHumidity = humidity;
    }
    if (!isnan(temperature)) {
      lastTemperature = temperature;
    }
  }

  // MH-Z19B は 5 秒間隔で読む（連続要求を避ける）。
  static unsigned long lastCo2ReadMs = 0;
  if (now - lastCo2ReadMs >= 5000) {
    lastCo2ReadMs = now;
    uint16_t ppm = 0;
    if (readCo2Ppm(ppm)) {
      lastCo2 = ppm;
    }
  }

  if (now - lastNotifyMs < NOTIFY_INTERVAL_MS) {
    return;
  }
  lastNotifyMs = now;

  if (isnan(lastTemperature) || isnan(lastHumidity)) {
    Serial.println("DHT22 read failed, skip notify");
    return;
  }

  bool gpsFix = gps.location.isValid() && gps.location.age() < 5000;
#if USE_FALLBACK_FIX
  if (!gpsFix) {
    Serial.println("GPS fix unavailable, using fallback coordinates");
  }
  const double latitude = gpsFix ? gps.location.lat() : FALLBACK_LATITUDE;
  const double longitude = gpsFix ? gps.location.lng() : FALLBACK_LONGITUDE;
#else
  if (!gpsFix) {
    Serial.println("Waiting for GPS fix");
    return;
  }
  const double latitude = gps.location.lat();
  const double longitude = gps.location.lng();
#endif

  EnvPacket packet = {};
  packet.magic = PACKET_MAGIC;
  packet.version = PACKET_VERSION;
  packet.sequence = sequence++;
  packet.latitudeE6 = static_cast<int32_t>(llround(latitude * 1000000.0));
  packet.longitudeE6 = static_cast<int32_t>(llround(longitude * 1000000.0));
  packet.temperatureX100 = static_cast<int16_t>(lround(lastTemperature * 100.0));
  packet.humidityX100 = static_cast<uint16_t>(lround(lastHumidity * 100.0));
  packet.co2Ppm = lastCo2;
  packet.batteryPercent = readBatteryPercent();

#if USE_JSON_PAYLOAD
  notifyJson(packet, latitude, longitude);
#else
  notifyBinary(packet);
#endif

  Serial.printf(
      "notify #%u lat=%.6f lon=%.6f t=%.2f h=%.2f co2=%u bat=%u%%\n",
      static_cast<unsigned>(packet.sequence),
      latitude,
      longitude,
      lastTemperature,
      lastHumidity,
      static_cast<unsigned>(packet.co2Ppm),
      static_cast<unsigned>(packet.batteryPercent));
}
