/*
 * stackchan_nav_companion.ino
 *
 * MapConductor（Android）から送られてくるナビ JSON を受け取り、
 * ﾊﾟﾝ / ﾁﾙﾄの 2 軸サーボを動かす M5Stack 側の参考スケッチ。
 *
 * プロトコル（1 行 1 JSON、改行区切り、115200bps）
 *   Android -> M5Stack
 *     {"type":"nav","seq":7,"bearing":217.9,"relative":17.9,"distance_m":3191.5,
 *      "servo":{"pan":17.9,"tilt":10.0},"speech":"目的地は南西、3.2km先です。..."}
 *   M5Stack -> Android
 *     {"type":"ack","seq":7,"pan":17.9,"tilt":10.0}  // 受理した目標角度（クランプ後）
 *
 * 受信行は固定長バッファに積み、1024 バイトを超えた行は行末まで読み捨てる。
 *
 * 必要ライブラリ
 *   - M5Unified（M5Stack Core / Core2 / CoreS3 など）
 *   - ArduinoJson 7.x（6.x の場合は handleLine() の JsonDocument を差し替え）
 *   - ESP32Servo
 *
 * 配線（サーボは M5Stack の 5V から直接取らず、外部 5V 電源を推奨）
 *   - Pan  : PAN_PIN  （下記。モデルに合わせて変更）
 *   - Tilt : TILT_PIN （下記。モデルに合わせて変更）
 *   - GND  : M5Stack GND と外部電源 GND を共通化する
 *
 * ピンの目安
 *   M5Stack Basic / Gray / Fire : PORT B = G26 / G36、PORT C = G16 / G17（G36 は入力専用）
 *   M5Stack Core2               : PORT B = G26 / G36、PORT C = G13 / G14
 *   M5Stack CoreS3              : PORT B = G8 / G9、PORT C = G17 / G18
 */

#include <M5Unified.h>
#include <ArduinoJson.h>
#include <ESP32Servo.h>
#include <cmath>

namespace {

// ---- モデルに合わせて変更する -------------------------------------------------
// 既定値は M5Stack Basic / Gray 向け。Core2 の PORT C は G13/G14、CoreS3 は G17/G18。
// G36 は入力専用なのでサーボには使わないこと。サーボ電源は外部 5V を使い、GND を共通化する。
constexpr int PAN_PIN = 26;   // 例: Basic は PORT B の G26
constexpr int TILT_PIN = 17;  // 例: Basic は PORT C の G17。Core2 なら 14、CoreS3 なら 18
constexpr int PAN_SERVO_OFFSET = 90;   // 論理 0° をサーボ中央（90）に合わせる
constexpr int TILT_SERVO_OFFSET = 90;
constexpr int PAN_SERVO_DIRECTION = 1;  // 逆回転なら -1
constexpr int TILT_SERVO_DIRECTION = 1;
// ------------------------------------------------------------------------------

constexpr float PAN_MIN_DEGREES = -90.0f;
constexpr float PAN_MAX_DEGREES = 90.0f;
constexpr float TILT_MIN_DEGREES = 0.0f;
constexpr float TILT_MAX_DEGREES = 45.0f;

constexpr float MAX_STEP_DEGREES = 2.5f;    // 1 制御周期あたりの最大移動量
constexpr uint32_t CONTROL_INTERVAL_MS = 20;
constexpr uint32_t LINK_TIMEOUT_MS = 5000;  // 無通信でセンタリング
constexpr size_t MAX_LINE_LENGTH = 1024;

Servo panServo;
Servo tiltServo;

float targetPan = 0.0f;
float targetTilt = 0.0f;
float currentPan = 0.0f;
float currentTilt = 0.0f;

int lastSeq = -1;
uint32_t lastCommandMs = 0;
uint32_t lastControlMs = 0;
uint32_t lastRenderMs = 0;
bool linkAlive = false;

// String 連結を避けるため、受信行は固定長バッファへ積む。
char rxLine[MAX_LINE_LENGTH + 1];
size_t rxLength = 0;
bool discardingLine = false;
M5Canvas canvas(&M5.Display);

float clampf(float value, float low, float high) {
  if (!std::isfinite(value)) return 0.0f;
  if (value < low) return low;
  if (value > high) return high;
  return value;
}

float stepToward(float current, float target, float maxStep) {
  const float delta = target - current;
  if (std::fabs(delta) <= maxStep) return target;
  return current + (delta > 0 ? maxStep : -maxStep);
}

void writeServos() {
  const int panValue = PAN_SERVO_OFFSET +
      PAN_SERVO_DIRECTION * static_cast<int>(std::lround(currentPan));
  const int tiltValue = TILT_SERVO_OFFSET +
      TILT_SERVO_DIRECTION * static_cast<int>(std::lround(currentTilt));
  panServo.write(constrain(panValue, 0, 180));
  tiltServo.write(constrain(tiltValue, 0, 180));
}

void sendAck(int seq) {
  JsonDocument ack;
  ack["type"] = "ack";
  ack["seq"] = seq;
  // サーボは 1 周期 2.5° で追従するため、受信直後の実角度を返すとコマンドと
  // 一致しない。ここではクランプ後に受理した目標角度を返す。
  ack["pan"] = std::round(targetPan * 10.0f) / 10.0f;
  ack["tilt"] = std::round(targetTilt * 10.0f) / 10.0f;
  serializeJson(ack, Serial);
  Serial.println();
}

void sendError(const char* code) {
  JsonDocument error;
  error["type"] = "error";
  error["code"] = code;
  serializeJson(error, Serial);
  Serial.println();
}

void handleLine(const char *line) {
  if (line == nullptr || line[0] == '\0') return;

  // ArduinoJson 6.x の場合は次を StaticJsonDocument<1024> doc; に置き換える。
  JsonDocument doc;
  const DeserializationError error = deserializeJson(doc, line);
  if (error) {
    sendError("invalid_json");
    return;
  }

  const char *type = doc["type"] | "";
  if (strcmp(type, "nav") != 0) {
    sendError("unknown_type");
    return;
  }

  const JsonVariantConst servo = doc["servo"];
  if (servo.isNull()) {
    sendError("missing_servo");
    return;
  }
  const float pan = servo["pan"] | 0.0f;
  const float tilt = servo["tilt"] | 0.0f;

  targetPan = clampf(pan, PAN_MIN_DEGREES, PAN_MAX_DEGREES);
  targetTilt = clampf(tilt, TILT_MIN_DEGREES, TILT_MAX_DEGREES);
  lastCommandMs = millis();
  lastSeq = doc["seq"] | -1;
  linkAlive = true;

  // 音声読み上げを追加する場合はここで doc["speech"] を TTS へ渡す。
  // 例: speakJapanese(doc["speech"] | "");

  sendAck(lastSeq);
}

void pollSerial() {
  while (Serial.available() > 0) {
    const int value = Serial.read();
    if (value < 0) break;
    const char ch = static_cast<char>(value);
    if (ch == '\n') {
      rxLine[rxLength] = '\0';
      if (!discardingLine && rxLength > 0) {
        handleLine(rxLine);
      }
      rxLength = 0;
      discardingLine = false;
    } else if (ch != '\r') {
      if (discardingLine) continue;
      if (rxLength < MAX_LINE_LENGTH) {
        rxLine[rxLength++] = ch;
      } else {
        // 行末まで読み捨てる。1 バイトごとにエラーを返すとシリアルが詰まる。
        discardingLine = true;
        rxLength = 0;
        sendError("line_too_long");
      }
    }
  }
}

void render() {
  const bool timedOut = (millis() - lastCommandMs) > LINK_TIMEOUT_MS;
  if (timedOut) linkAlive = false;

  canvas.fillSprite(TFT_BLACK);
  canvas.setTextColor(TFT_WHITE, TFT_BLACK);
  canvas.setTextFont(2);
  canvas.setCursor(8, 8);
  canvas.println("Stack-chan Nav Companion");

  canvas.setTextFont(1);
  canvas.setCursor(8, 36);
  canvas.printf("link  : %s\n", linkAlive ? "LIVE" : "WAITING");
  canvas.printf("seq   : %d\n", lastSeq);
  canvas.printf("pan   : %6.1f / %6.1f\n", currentPan, targetPan);
  canvas.printf("tilt  : %6.1f / %6.1f\n", currentTilt, targetTilt);
  canvas.printf("limit : pan %+d..%+d, tilt %d..%d\n",
                static_cast<int>(PAN_MIN_DEGREES), static_cast<int>(PAN_MAX_DEGREES),
                static_cast<int>(TILT_MIN_DEGREES), static_cast<int>(TILT_MAX_DEGREES));

  // 日本語セリフは既定フォントでは表示できないため、受信内容は USB シリアルへ流す。
  canvas.setCursor(8, 120);
  canvas.printf("rx buffer: %u / %u\n",
                static_cast<unsigned>(rxLength),
                static_cast<unsigned>(MAX_LINE_LENGTH));

  canvas.pushSprite(0, 0);
}

void controlServos() {
  const uint32_t now = millis();
  if (now - lastControlMs < CONTROL_INTERVAL_MS) return;
  lastControlMs = now;

  if (now - lastCommandMs > LINK_TIMEOUT_MS) {
    targetPan = 0.0f;
    targetTilt = 0.0f;
    linkAlive = false;
  }

  currentPan = stepToward(currentPan, targetPan, MAX_STEP_DEGREES);
  currentTilt = stepToward(currentTilt, targetTilt, MAX_STEP_DEGREES);
  writeServos();
}

}  // namespace

void setup() {
  auto cfg = M5.config();
  M5.begin(cfg);
  Serial.begin(115200);
  delay(300);
  Serial.println("{\"type\":\"hello\",\"firmware\":\"stackchan_nav_companion\"}");

  M5.Display.setRotation(1);
  canvas.createSprite(M5.Display.width(), M5.Display.height());
  canvas.setTextWrap(true);

  ESP32PWM::allocateTimer(0);
  ESP32PWM::allocateTimer(1);
  panServo.setPeriodHertz(50);
  tiltServo.setPeriodHertz(50);
  panServo.attach(PAN_PIN, 500, 2400);
  tiltServo.attach(TILT_PIN, 500, 2400);

  // 起動時は正面・水平で待機する。
  currentPan = targetPan = 0.0f;
  currentTilt = targetTilt = 0.0f;
  writeServos();
}

void loop() {
  M5.update();
  pollSerial();
  controlServos();

  if (millis() - lastRenderMs >= 200) {
    lastRenderMs = millis();
    render();
  }
  delay(2);
}
