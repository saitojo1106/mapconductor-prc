# 実機 & ヘッドレスエミュレータ検証・スクショ/録画撮影手順書

Qiita 記事（`article/` 配下 全 40 本）の TODO プレースホルダを、実機・エミュレータの実写で埋めるための手順書です。
対象アプリは `com.example.mapconductorprc`（MapConductor デモカタログ）です。

- 対象リポジトリ: `mapconductor-prc`
- 想定ホスト: macOS（Apple Silicon / Intel どちらでも可）
- 撮影の出力先: リポジトリ直下 `screenshots/`
- 関連実装: `scripts/capture_emulator.sh` / `app/src/androidTest/java/com/example/mapconductorprc/CatalogSmokeUiTest.kt`

---

## 0. 前提と環境変数

Android SDK の場所は環境によって違うため、最初に一度だけ通してください。

```bash
export ANDROID_HOME="${ANDROID_HOME:-$HOME/Library/Android/sdk}"
export PATH="$ANDROID_HOME/platform-tools:$ANDROID_HOME/emulator:$ANDROID_HOME/cmdline-tools/latest/bin:$PATH"

adb version
emulator -version | head -1
ffmpeg -version | head -1
```

`command not found: adb` / `emulator` になる場合は、上記の `PATH` が通っていません。
`$ANDROID_HOME/emulator/emulator` をフルパスで呼んでも動きますが、`scripts/capture_emulator.sh` は `adb` を `PATH` から探すため、`platform-tools` だけは必ず通してください。

| 項目 | このリポジトリでの値 |
|---|---|
| applicationId | `com.example.mapconductorprc` |
| 起動 Activity | `com.example.mapconductorprc/.MainActivity` |
| minSdk / targetSdk | 26 / 37 |
| デバッグ APK | `app/build/outputs/apk/debug/app-debug.apk` |
| UI テスト APK | `app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk` |
| カタログ画面のタイトル | `MapConductor デモカタログ` |
| デモ画面の戻るボタン | `← 戻る` |
| プロバイダ切替ボタン | `Open Mobile Maps に切り替え` / `MapLibre に切り替え`（押すと文言が反転） |
| スクショ出力（スクリプト） | `screenshots/<name>.png` |
| 録画出力（スクリプト） | `screenshots/<name>.mp4` |
| UI テストのスクショ出力（端末側） | `/sdcard/Android/data/com.example.mapconductorprc/files/ui-screenshots/` |

> `screenshots/` は `.gitignore` の対象外です。撮った PNG / GIF はそのままコミットされ、記事から参照されます。

---

## 1. クイックスタート（APK ビルド & インストール）

```bash
# 1) ビルド（ユニットテストも同時に回す）
ANDROID_HOME="$ANDROID_HOME" ./gradlew :app:testDebugUnitTest :app:assembleDebug

# 2) 接続確認（1 台だけなら serial 省略可）
adb devices -l

# 3) インストール（既存を置き換え）
adb install -r app/build/outputs/apk/debug/app-debug.apk

# 4) 起動
adb shell am start -n com.example.mapconductorprc/.MainActivity
```

再撮影のたびに状態を揃えたいときは、強制停止 → 起動でまっさらな状態に戻します。

```bash
adb shell am force-stop com.example.mapconductorprc
adb shell am start -n com.example.mapconductorprc/.MainActivity
```

アプリのデータ（ベースライン画像・選択状態）まで消してよい場合だけ `pm clear` を使います。
`ui-screenshots-baseline/` も消えるため、スクショ回帰のベースラインが再作成されます。

```bash
# 注意: ui-screenshots / ui-screenshots-baseline も消える
adb shell pm clear com.example.mapconductorprc
```

### 1.1 画面の操作と撮影の流れ

カタログは `LazyColumn` なので、目的のデモが画面外なら下へスクロールします。
画面名は `CatalogScreen.kt` の `title` と**完全一致**で指定します（全角括弧・`&` を含むため部分一致は効きません）。

```bash
# 下方向へスクロール（座標は端末サイズに合わせて調整）
adb shell input swipe 540 2000 540 600 300

# 目的のカードをタップ（座標タップは端末依存。慣れないうちは手動タップ推奨）
# 撮影は「画面を整えたあと」に実行する
./scripts/capture_emulator.sh screenshot issue-9-three-routes-maplibre
```

地図タイルは非同期に読み込まれるため、遷移直後は撮らずに 2〜3 秒待ちます。
`CatalogSmokeUiTest` も同じ理由で `MAP_SETTLE_MS = 3_000L` の固定待ちを入れています。

```bash
sleep 3
./scripts/capture_emulator.sh screenshot issue-4-heatmap-default-maplibre
```

---

## 2. Android 実機の接続

### 2.1 USB デバッグ

1. 端末の「設定 > 端末情報 > ビルド番号」を 7 回タップして開発者オプションを有効化
2. 「設定 > システム > 開発者向けオプション > USB デバッグ」を ON
3. USB ケーブルで接続し、端末に出る「USB デバッグを許可しますか？」を **許可**（「常に許可」にチェック）
4. ホスト側で確認

```bash
adb devices -l
# 例: 3A21FDH200XXXX  device usb:... product:... model:Pixel_8a device:akita
```

`unauthorized` のままなら、端末側のダイアログを承認し直すか、いったんケーブルを抜き差しします。
`offline` のままなら `adb kill-server && adb start-server` を試します。

複数台つながっている場合は、すべてのコマンドに `-s` を付けます。
`scripts/capture_emulator.sh` は `ADB_SERIAL` で切り替えます。

```bash
adb -s 3A21FDH200XXXX shell getprop ro.product.model
ADB_SERIAL=3A21FDH200XXXX ./scripts/capture_emulator.sh screenshot issue-21-tilt-compass-openmobilemaps
```

### 2.2 ワイヤレスデバッグ（Android 11 以降）

同じ Wi-Fi にいることを確認してから、端末の
「開発者向けオプション > ワイヤレスデバッグ」を開きます。

```bash
# 1) 「ペア設定コードを使用してペア設定」に表示される IP:ポート と 6 桁コードでペアリング
adb pair 192.168.1.23:37123 123456

# 2) ワイヤレスデバッグ画面の「IP アドレスとポート」で接続
adb connect 192.168.1.23:5555

# 3) 確認
adb devices -l
```

- ペアリングのポートと接続のポートは**別物**です（例: pair は 37123、接続は 5555）。
- カフェ・社内ゲスト Wi-Fi など、端末間通信が遮断されたネットワークでは接続できません。自宅 Wi-Fi かテザリングを使ってください。
- 端末を再起動すると接続は切れます。再度 `adb connect` します。
- mDNS で見つかる場合は `adb mdns services` で一覧できます。

### 2.3 位置情報モック（現在地デモ #17 用）

`CurrentLocationScreen` は `FusedLocationProviderClient` を優先し、失敗時に `LocationManager` へフォールバックします。
そのため、位置の出どころは「エミュレータのモック」「実機のモックアプリ」「アプリ内の疑似現在地」の 3 通りです。

**エミュレータ（最も簡単）**

```bash
# 引数は「経度 緯度」の順。東京駅なら 139.7671 35.6812
adb emu geo fix 139.7671 35.6812

# 少しずつ動かす例（追従の確認用）
for lon in 139.7671 139.7680 139.7690; do
  adb emu geo fix "$lon" 35.6812
  sleep 3
done
```

GUI で操作する場合は、エミュレータの「… > Location」から緯度・経度を入力するか、GPX/KML を読み込んで再生します。
この設定画面自体を記事用に撮る場合は #17 の TODO に合わせて
`screenshots/issue-17-current-location-emulator-location.png` として保存します。

**実機**

1. 開発者向けオプションの「モックロケーション アプリを選択」でモックアプリを指定
2. そのアプリで座標を設定
3. アプリ側で位置情報を許可し、現在地が更新されることを確認

実機にモックアプリを入れたくない場合は、`CurrentLocationScreen` の **「疑似現在地で試す」** を使ってください。
東京駅周辺を半径約 35m で周回するため、追従 ON/OFF・精度円・プロバイダ切替の確認はこれだけで完結します。
記事には「実機の実測」と「疑似現在地」のどちらで撮ったかを明記すると誤解が減ります。

### 2.4 撮影前に整える端末設定

スクショの揺れ（アニメーション・時計・通知）を減らすための設定です。撮影後に戻すのを忘れずに。

```bash
# アニメーション無効化（0 = OFF）
adb shell settings put global window_animation_scale 0
adb shell settings put global transition_animation_scale 0
adb shell settings put global animator_duration_scale 0

# 縦向き固定（自動回転 OFF / 0 = 0度）
adb shell settings put system accelerometer_rotation 0
adb shell settings put system user_rotation 0

# 画面点灯・ロック解除
adb shell input keyevent KEYCODE_WAKEUP
adb shell wm dismiss-keyguard
```

ステータスバーを「100% 充電・12:00・通知なし」に固定すると、記事用スクショが揃います（デモモード）。

```bash
adb shell settings put global sysui_demo_allowed 1
adb shell am broadcast -a com.android.systemui.demo -e command enter
adb shell am broadcast -a com.android.systemui.demo -e command clock -e hhmm 1200
adb shell am broadcast -a com.android.systemui.demo -e command battery -e level 100 -e plugged false
adb shell am broadcast -a com.android.systemui.demo -e command network -e wifi show -e level 4
adb shell am broadcast -a com.android.systemui.demo -e command notifications -e visible false

# 終了
adb shell am broadcast -a com.android.systemui.demo -e command exit
```

元に戻すときは以下を実行します。

```bash
adb shell settings put global window_animation_scale 1
adb shell settings put global transition_animation_scale 1
adb shell settings put global animator_duration_scale 1
adb shell settings put system accelerometer_rotation 1
```

---

## 3. ヘッドレス仮想エミュレータ

CI や「画面を開かずに撮る」用途では、ウィンドウなし（`-no-window`）で AVD を起動します。
以下は AVD 名を `mapconductor_api35` とする例です（既存の `Pixel_8` などでも読み替えて可）。

### 3.1 システムイメージと AVD の作成

```bash
# 必要パッケージの確認
sdkmanager --list | grep -E "system-images;android-(35|36);google_apis"

# Apple Silicon は arm64-v8a、Intel Mac は x86_64
sdkmanager "platform-tools" "platforms;android-35" \
  "system-images;android-35;google_apis;arm64-v8a"

# AVD 作成（カスタムハードウェアプロファイルは作らない）
echo no | avdmanager create avd \
  -n mapconductor_api35 \
  -k "system-images;android-35;google_apis;arm64-v8a" \
  -d pixel_8

# 一覧確認
emulator -list-avds
```

**`google_apis` を選ぶ理由**: Google Maps SDK（#31）は Google Play services を必要とします。
`default`（AOSP）イメージでは Google Maps が表示できません。`google_apis_playstore` でも動きますが、
Play Store の初期セットアップが挟まるぶん `google_apis` のほうが撮影向きです。

画面サイズ・密度を固定すると、記事間でスクショの見た目が揃います。
`~/.android/avd/mapconductor_api35.avd/config.ini` に以下を追記します。

```ini
hw.lcd.width=1080
hw.lcd.height=2400
hw.lcd.density=420
hw.keyboard=yes
```

> 既存 AVD の解像度が小さい場合（例: `wm size` が `320x640`）は、`adb shell wm size 1080x2400` と
> `adb shell wm density 420` で一時的に上書きできます。戻すときは `wm size reset` / `wm density reset`。
> ただし解像度を変えるとスクショ回帰のベースラインは一致しなくなるので、AVD 単位で固定してください。

### 3.2 バックグラウンド起動

```bash
LOG="$HOME/Library/Logs/mapconductor-emulator.log"
mkdir -p "$(dirname "$LOG")"

nohup emulator -avd mapconductor_api35 \
  -no-window -no-audio -no-boot-anim -no-snapshot \
  -gpu swiftshader_indirect \
  > "$LOG" 2>&1 &

echo $! > /tmp/mapconductor-emulator.pid
```

- `-no-window`: ウィンドウを出さない（ヘッドレス）
- `-no-audio`: 音声デバイス不要
- `-no-boot-anim`: 起動アニメーションを省略して少し速くする
- `-no-snapshot`: スナップショットの保存・復元をしない（毎回きれいな状態）
- `-gpu swiftshader_indirect`: ホスト GPU に依存しないソフトウェア描画。CI でも安定

起動完了を待ちます（`sys.boot_completed` が `1` になるまで）。

```bash
SERIAL=emulator-5554

adb -s "$SERIAL" wait-for-device
for i in $(seq 1 90); do
  booted="$(adb -s "$SERIAL" shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')"
  [ "$booted" = "1" ] && break
  sleep 2
done
[ "$booted" = "1" ] || { echo "emulator boot timeout"; tail -50 "$LOG"; exit 1; }

adb -s "$SERIAL" shell input keyevent KEYCODE_WAKEUP
adb -s "$SERIAL" shell wm dismiss-keyguard
adb -s "$SERIAL" shell getprop ro.build.version.sdk
```

### 3.3 GLES バージョンの確認（Open Mobile Maps の可否判定）

```bash
adb -s "$SERIAL" shell dumpsys SurfaceFlinger | grep -m1 "GLES:"
```

- `OpenGL ES 3.2` 以上 → Open Mobile Maps（OMM）を描画できる見込み
- `OpenGL ES 3.1` など → OMM は地図・図形が真っ白になる（詳細は「5. プロバイダ別の注意点」）

### 3.4 ヘッドレスでの自動スクショ

`capture_emulator.sh` は `ADB_SERIAL` を見るため、ヘッドレスでもそのまま使えます。

```bash
export ADB_SERIAL=emulator-5554

adb shell am force-stop com.example.mapconductorprc
adb shell am start -n com.example.mapconductorprc/.MainActivity
sleep 3

./scripts/capture_emulator.sh screenshot issue-28-catalog-list
```

「決まった画面を毎回同じ手順で撮る」なら、後述の UiAutomator テスト（`CatalogSmokeUiTest`）で
カタログ一覧・Hello Map・プロバイダ切替までを自動撮影できます。

### 3.5 停止

```bash
adb -s "$SERIAL" emu kill

# PID で止める場合
kill "$(cat /tmp/mapconductor-emulator.pid)" 2>/dev/null || true
```

複数起動すると `emulator-5554`, `emulator-5556` … とポートが増えます。
`adb devices` で対象を確認し、必ず `-s` / `ADB_SERIAL` を指定してください。

### 3.6 起動しないときのチェック

| 症状 | 確認すること |
|---|---|
| `emulator: command not found` | `PATH` に `$ANDROID_HOME/emulator` を追加 |
| `PANIC: Missing emulator engine program for 'arm64'` | Intel Mac で arm64 イメージを指定している。`x86_64` のイメージで AVD を作り直す |
| 起動途中で止まる | `-no-snapshot-load` を付けてコールドブート。`$LOG` の末尾を確認 |
| `adb devices` に出ない | `adb kill-server && adb start-server`、`$ANDROID_HOME/platform-tools` の adb か確認 |
| スクショが真っ黒 | 画面スリープ。`input keyevent KEYCODE_WAKEUP` と `wm dismiss-keyguard` |

---

## 4. `scripts/capture_emulator.sh` のコマンド集

### 4.1 できること

| コマンド | 動作 | 出力 |
|---|---|---|
| `screenshot [name]`（`shot` / `snap` も可） | `adb exec-out screencap -p` | `screenshots/<name>.png` |
| `record [name] [seconds]`（`video` も可） | `adb shell screenrecord` → `adb pull` | `screenshots/<name>.mp4` |
| `help` | 使い方を表示 | — |

- `name` を省略すると `YYYYmmdd-HHMMSS` になります。
- `name` の末尾の `.png` / `.mp4` は自動で除かれます（`foo.png` → `foo.png`）。
- 出力先は**リポジトリ直下の `screenshots/`**（なければ自動作成）。カレントディレクトリには依存しません。
- 複数デバイス接続時は `ADB_SERIAL` で対象を固定します。

### 4.2 スクリーンショット

```bash
# 基本
./scripts/capture_emulator.sh screenshot issue-10-polygon-holes-maplibre

# 拡張子付きでも OK（.png は除かれる）
./scripts/capture_emulator.sh screenshot issue-10-polygon-holes-maplibre.png

# 名前省略（日時スタンプ）
./scripts/capture_emulator.sh screenshot

# 実機を指定
ADB_SERIAL=3A21FDH200XXXX ./scripts/capture_emulator.sh screenshot issue-2-bulk-1000-maplibre
```

保存されたか確認します。

```bash
ls -lh screenshots/issue-10-polygon-holes-maplibre.png
sips -g pixelWidth -g pixelHeight screenshots/issue-10-polygon-holes-maplibre.png
```

### 4.3 画面録画（MP4）

```bash
# 10 秒（既定）
./scripts/capture_emulator.sh record issue-8-track-maplibre

# 15 秒
./scripts/capture_emulator.sh record issue-14-animated-marker-maplibre 15
```

`screenrecord` の制約:

- 1 回の録画は最長 180 秒（`--time-limit` の上限）
- 音声は録れない（映像のみ）
- セキュアウィンドウ（`FLAG_SECURE`）は録画できない。地図アプリは該当しません
- 録画中に画面サイズを変えると失敗することがある

`capture_emulator.sh` は `--time-limit` しか指定しません。
容量を抑えたい・解像度を落としたい場合は手動で録画してから `screenshots/` に置きます。

```bash
adb shell screenrecord --size 720x1600 --bit-rate 6000000 --time-limit 15 \
  /sdcard/issue-8-track.mp4
adb pull /sdcard/issue-8-track.mp4 screenshots/issue-8-track-maplibre.mp4
adb shell rm -f /sdcard/issue-8-track.mp4
```

### 4.4 MP4 → GIF（ffmpeg）

Qiita では MP4 を直接貼れないため、GIF に変換します。
パレット生成を挟むと、色数落ちとディザの品質が大きく変わります。

```bash
ffmpeg -y -i screenshots/issue-8-track-maplibre.mp4 \
  -vf "fps=15,scale=720:-1:flags=lanczos,split[s0][s1];[s0]palettegen=max_colors=192[p];[s1][p]paletteuse=dither=sierra2_4a" \
  -loop 0 screenshots/issue-8-track-maplibre.gif
```

- 冒頭の待ち時間を切る: `-ss 1.5`（`-i` の前）と `-t 6`（`-i` の後）
- もっと軽くする: `fps=10`、`scale=540:-1`、`max_colors=128`
- ループさせない: `-loop 1`（1 回再生で停止）

```bash
# 例: 先頭 1.5 秒を飛ばして 6 秒だけ、軽量版
ffmpeg -y -ss 1.5 -t 6 -i screenshots/issue-8-track-maplibre.mp4 \
  -vf "fps=10,scale=540:-1:flags=lanczos,split[s0][s1];[s0]palettegen=max_colors=128[p];[s1][p]paletteuse=dither=bayer" \
  -loop 0 screenshots/issue-8-track-maplibre.gif
```

サイズ確認と、記事に貼る前の上限目安:

```bash
ls -lh screenshots/issue-8-track-maplibre.gif
# 目安: 1 本 2〜5MB 程度。10MB を超えるなら fps / 解像度 / 秒数を下げる
```

### 4.5 命名規則

`article/` 側が参照しているファイル名に合わせるのが原則です。

| 種類 | 規則 | 例 |
|---|---|---|
| 手動撮影 | `issue-<番号>-<内容>-<provider>.png` | `issue-9-three-routes-openmobilemaps.png` |
| 一部の記事 | ハイフンなしの `issue<番号>-...` | `issue3-custom-icons-maplibre.png` |
| #1 のチュートリアル | `step<番号>-<内容>.png` | `step4-camera-handoff.png` |
| 録画 | 同名の `.mp4` / `.gif` | `issue-14-animated-marker-maplibre.gif` |

既存の参照名は記事側の `![...](screenshots/...)` を検索すれば一覧できます。

```bash
grep -rho '](screenshots/[^)]*)' article | sed 's/](//;s/)$//' | sort -u
```

### 4.6 UiAutomator テストによる自動撮影

`CatalogSmokeUiTest` は 3 つのテストで以下を撮ります。

| テスト | caseId | provider | 内容 |
|---|---|---|---|
| `launchesCatalogAndSavesScreenshot` | `catalog-list` | `none` | カタログ一覧 |
| `opensHelloMapDemoAndSwitchesProvider` | `hello-map` | `maplibre` → `openmobilemaps` | Hello Map とプロバイダ切替後 |
| `backFromDemoReturnsToCatalog` | `hello-map-detail` | `maplibre` | デモ画面から戻る前 |

ファイル名は `{caseId}-{provider}-{UTC yyyyMMdd-HHmmss}.png`、同名の `.json` に
端末モデル・SDK・密度・解像度・gitRevision・画素差分判定が入ります。

```bash
ANDROID_HOME="$ANDROID_HOME" ./gradlew :app:connectedDebugAndroidTest \
  -Pandroid.testInstrumentationRunnerArguments.class=com.example.mapconductorprc.CatalogSmokeUiTest \
  -Pandroid.testInstrumentationRunnerArguments.gitRevision="$(git rev-parse --short HEAD)"

adb pull /sdcard/Android/data/com.example.mapconductorprc/files/ui-screenshots ./artifacts/ui-screenshots
```

`connectedDebugAndroidTest` ではなく adb だけで回す場合:

```bash
./gradlew :app:assembleDebug :app:assembleDebugAndroidTest
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk

adb shell am instrument -w \
  -e class com.example.mapconductorprc.CatalogSmokeUiTest \
  -e gitRevision "$(git rev-parse --short HEAD)" \
  com.example.mapconductorprc.test/androidx.test.runner.AndroidJUnitRunner

adb pull /sdcard/Android/data/com.example.mapconductorprc/files/ui-screenshots ./artifacts/ui-screenshots
```

> このテストは OMM への切替も行うため、GLES 3.2 非対応のエミュレータでは
> `hello-map-openmobilemaps-*.png` が真っ白になります。記事用の OMM 画像は実機で撮り、
> エミュレータの白い画像は「再現スクショ」として #29 / #40 で使う、という住み分けが安全です。

---

## 5. プロバイダ別の注意点

| プロバイダ | エミュレータ | 実機 | 主な制約 |
|---|---|---|---|
| MapLibre | ○ | ○ | タイル取得にネットワーク必須 |
| Open Mobile Maps (OMM) | △（GLES 3.2 が必要） | ◎ 推奨 | GLES 3.2 非対応だと地図・図形が真っ白 |
| Google Maps | ○（`google_apis` イメージ + キー） | ○ | API キー必須・課金対象。キー未設定時はフォールバック |

### 5.1 MapLibre

エミュレータ・実機のどちらでも撮れます。追加設定はありません。
タイルが読めていないと灰色のままになるので、撮影前に 2〜3 秒待ち、必要なら地図を一度パンして読み込みを促します。

```bash
adb logcat -d | grep -iE "maplibre|tile" | tail -30
```

### 5.2 Open Mobile Maps（OMM）

**エミュレータでは原則撮らない**のが安全です。Mac の ANGLE は OpenGL ES 3.1 までしか名乗らず、
OMM のシェーダー（`#version 320 es`）が動きません。

症状:

- 地図も図形も真っ白
- ただし**マーカーのタップと吹き出しは動く**（当たり判定は描画と別経路のため）
- Logcat に `unsupported shader version` が出る

見分け方:

```bash
adb shell dumpsys SurfaceFlinger | grep -m1 "GLES:"
# OpenGL ES 3.1 ... → OMM は描画できない
# OpenGL ES 3.2 ... → 描画できる見込み

adb logcat -d | grep -i "unsupported shader version" | tail
```

最終手段として、ANGLE の非準拠機能を有効化すると描画できます（**エミュレータ再起動で元に戻る**）。

```bash
emulator -avd Pixel_8 -gpu swiftshader_indirect -feature GuestAngle

# アプリを起動する前に実行する
adb shell setprop debug.angle.feature_overrides_enabled exposeNonConformantExtensionsAndVersions
adb shell setprop debug.angle.feature_overrides_disabled 'supportsBlend*'
```

ただしこの状態では **MapLibre の描画が崩れます**。1 回の起動で両プロバイダを正しく撮ることはできないため、
記事用の OMM スクショは GLES 3.2 対応実機（例: Pixel 8a / Mali-G715）で撮ってください。
`issue-2`, `issue-3`, `issue-4`, `issue-6`, `issue-7`, `issue-9`, `issue-21` など、
`-openmobilemaps` が付くファイルは実機撮影が基本です。

### 5.3 Google Maps（#31）

API キーは**ソースに書かず**、Gradle プロパティ → 環境変数 → `local.properties` の順で注入されます。
未設定なら空文字のままビルドでき、アプリは Google Maps を表示せず MapLibre にフォールバックします。

**方法 A: `local.properties`（ローカル開発向け・git 管理外）**

```properties
GOOGLE_MAPS_API_KEY=AIza...
```

**方法 B: 環境変数**

```bash
export GOOGLE_MAPS_API_KEY="AIza..."
./gradlew :app:assembleDebug
```

**方法 C: Gradle プロパティ（CI 向け）**

```bash
./gradlew :app:assembleDebug -PGOOGLE_MAPS_API_KEY="AIza..."
```

キーを変えたら**必ず再ビルド → 再インストール**します。Manifest の `meta-data` は APK に埋め込まれるため、
アプリだけ再起動しても反映されません。

```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb shell am force-stop com.example.mapconductorprc
adb shell am start -n com.example.mapconductorprc/.MainActivity
```

APK にキーが入ったかの確認:

```bash
apkanalyzer manifest print app/build/outputs/apk/debug/app-debug.apk \
  | grep -A1 "com.google.android.geo.API_KEY"
```

アプリ内での確認:

- カタログから **`Three Providers (3プロバイダ切替)`** を開く
- 上部に `Google キー: <状態>` が表示される
- キー未設定なら `Google Maps は API キー未設定のため表示しません` と出て、MapLibre のまま操作できる（安全フォールバック）

Google Cloud Console 側の設定:

1. 「Maps SDK for Android」を有効化
2. API キーを発行し、**パッケージ名 `com.example.mapconductorprc` と署名 SHA-1** で制限
3. debug 用と release 用でキーを分ける
4. 予算アラートを設定（無料枠超過に気づくため）

> エミュレータで Google Maps を出すには `google_apis`（または `google_apis_playstore`）イメージが必要です。
> `default` イメージでは Play services が無く、地図が表示されません。

---

## 6. Qiita 記事（#1〜#40）スクショ差し替えチェックリスト

### 6.1 共通チェック（全記事）

撮影前:

- [ ] 対象 AVD / 実機を固定した（解像度・密度・GLES を記録）
- [ ] `adb shell wm size` / `wm density` が意図した値
- [ ] アニメーション OFF、縦向き固定、ステータスバーをデモモードにした
- [ ] アプリを強制停止 → 起動し、まっさらな状態から操作した
- [ ] OMM の画像は GLES 3.2 実機で撮った（エミュレータの白画面を混ぜていない）

撮影後:

- [ ] ファイル名が記事の `![](screenshots/...)` と**完全一致**している
- [ ] `sips -g pixelWidth -g pixelHeight` で解像度を確認した
- [ ] 画像が真っ白・真っ黒・途中アニメーションでないことを目視確認した
- [ ] 記事内の `<!-- TODO: ... -->` を削除し、キャプションの `TODO` 文言を実描写に直した
- [ ] `grep -n "TODO" article/issue-XX-*.md` が 0 件（または撮影対象外の TODO のみ）
- [ ] Qiita 用に URL を絶対 URL へ置換した（下記）

```bash
# 残 TODO の確認
grep -n "TODO" article/issue-9-polyline-advanced.md

# 画像の実在確認（記事が参照するファイルが screenshots/ にあるか）
grep -rho '](screenshots/[^)]*)' article | sed 's/](//;s/)$//' | sort -u |
  while read -r f; do [ -f "$f" ] || echo "MISSING: $f"; done
```

**Qiita へ貼るときの URL**

Qiita ではリポジトリ相対パス（`screenshots/xxx.png`）は解決されません。
#1（`qiita-draft.md`）と同じく、`main` 上の raw URL に置き換えます。

```text
https://raw.githubusercontent.com/saitojo1106/mapconductor-prc/main/screenshots/<file>.png
```

- ブランチにしかない画像は 404 になるため、**マージ後に** URL を確定するか、Qiita へ直接アップロードする
- GitHub の raw URL はキャッシュされることがある。差し替え直後は `?v=2` を付けると確実

### 6.2 記事別チェックリスト

「画面名」はカタログのカードに表示される文字列（`CatalogScreen.kt` の `title`）です。
「環境」は `エミュ` = エミュレータ可、`実機` = GLES 3.2 実機推奨、`—` = スクショ対象外。

| # | 記事 | カタログの画面名 | 撮影するファイル | 環境 |
|---|---|---|---|---|
| 1 | `qiita-draft.md` | Hello Map / Info Bubble | `step1-attribution.png`, `step1-hello-map.png`, `step2-info-bubble.png`, `step3-shapes.png`, `step4-maplibre.png`, `step4-openmobilemaps.png`, `step4-openmobilemaps-emulator.png`, `step4-camera-handoff.png` | エミュ + 実機 |
| 2 | `issue-2-bulk-markers.md` | `Bulk Markers (大量マーカー)` | `issue-2-bulk-1000-maplibre.png`, `issue-2-bulk-1000-openmobilemaps.png`, `issue-2-bulk-screen-maplibre.png`, `issue-2-bulk-tap-maplibre.png` | エミュ + 実機 |
| 3 | `issue-3-custom-icons.md` | `Custom Icons (カスタムマーカーアイコン)` | `issue3-custom-icons-maplibre.png`, `issue3-custom-icons-openmobilemaps.png`, `issue3-custom-icons-info-bubble-maplibre.png`, `issue3-custom-icons-info-bubble-openmobilemaps.png` | エミュ + 実機 |
| 4 | `issue-4-heatmap.md` | `Heatmap (ヒートマップ)` | `issue-4-heatmap-default-maplibre.png`, `issue-4-heatmap-default-openmobilemaps.png`, `issue-4-heatmap-radius50-traffic-maplibre.png` | エミュ + 実機 |
| 5 | `issue-5-geojson.md` | `GeoJSON (GeoJSONレイヤー)` | `issue5-geojson-maplibre.png`, `issue5-geojson-openmobilemaps.png`, `issue5-geojson-filtered-maplibre.png`, `issue5-geojson-selected-maplibre.png` | エミュ + 実機 |
| 6 | `issue-6-ground-raster.md` | `Ground & Raster (GroundImage & RasterLayer)` | `issue-6-gsi-std-maplibre.png`, `issue-6-gsi-pale-maplibre.png`, `issue-6-gsi-photo-maplibre.png`, `issue-6-ground-image-maplibre.png`, `issue-6-ground-image-off-maplibre.png`, `issue-6-ground-image-openmobilemaps.png`, `issue-6-same-camera-maplibre.png`, `issue-6-same-camera-openmobilemaps.png` | エミュ + 実機 |
| 7 | `issue-7-camera-events.md` | `Camera Events (カメラ操作 & タップイベント)` | `issue-7-camera-events-maplibre.png`, `issue-7-camera-events-counter-maplibre.png`, `issue-7-camera-events-counter-openmobilemaps.png` | エミュ + 実機 |
| 8 | `issue-8-drag-and-track.md` | `Drag & Track (マーカードラッグ & GPS軌跡)` | `issue-8-drag-maplibre.png`, `issue-8-track-maplibre.png`, `issue-8-track-cleared-maplibre.png` | エミュ |
| 9 | `issue-9-polyline-advanced.md` | `Polyline Advanced (複数ルート & 測地線)` | `issue-9-three-routes-maplibre.png`, `issue-9-three-routes-openmobilemaps.png`, `issue-9-geodesic-on-maplibre.png`, `issue-9-geodesic-off-maplibre.png`, `issue-9-geodesic-on-openmobilemaps.png`, `issue-9-geodesic-off-openmobilemaps.png`, `issue-9-selected-highlight-maplibre.png`, `issue-9-clicked-closest-point-maplibre.png`, `issue-9-clickable-off-maplibre.png`, `issue-9-same-camera-maplibre.png`, `issue-9-same-camera-openmobilemaps.png` | エミュ + 実機 |
| 10 | `issue-10-polygon-holes.md` | `Polygon Holes (穴あきポリゴン & 内外判定)` | `issue-10-polygon-holes-maplibre.png` | エミュ |
| 11 | `issue-11-circle-geofence.md` | `Circle Geofence (円ジオフェンス & 内外判定)` | `issue-11-circle-geofence-maplibre.png` | エミュ |
| 12 | `issue-12-infobubble.md` | `Info Bubble (吹き出しの展開表示)` | `issue-12-infobubble-maplibre.png` | エミュ |
| 13 | `issue-13-clustering.md` | `Marker Clustering (マーカークラスタリング)` | `issue-13-clustering-maplibre.png` | エミュ |
| 14 | `issue-14-animated-marker.md` | `Animated Marker (マーカーアニメーション)` | `issue-14-animated-marker-maplibre.png`（動きは GIF 追加が望ましい） | エミュ |
| 15 | `issue-15-map-style-dark-mode.md` | `Map Style & Dark Mode (地図スタイル切替)` | `issue-15-map-style-light.png`（ダーク側も撮るなら `-dark.png`） | エミュ |
| 16 | `issue-16-projection-overlay.md` | `Projection Overlay (座標投影オーバーレイ)` | `issue-16-projection-maplibre.png` | エミュ |
| 17 | `issue-17-current-location.md` | `Current Location (現在地表示)` | `issue-17-current-location-follow-on.png`, `issue-17-current-location-emulator-location.png` | エミュ（位置モック） |
| 18 | `issue-18-osrm-routing.md` | `OSRM Routing (経路検索 & ルート描画)` | `issue-18-osrm-routing-maplibre.png` | エミュ（要ネット） |
| 19 | `issue-19-spot-search-sheet.md` | `Spot Search Sheet (スポット検索 BottomSheet)` | `issue-19-spot-search-sheet-maplibre.png` | エミュ |
| 20 | `issue-20-offline-cache.md` | `Offline Cache (タイルキャッシュ検証)` | `issue-20-offline-cache-online.png`, `issue-20-offline-cache-airplane-hit.png`, `issue-20-offline-cache-airplane-miss.png` | エミュ（機内モード切替） |
| 21 | `issue-21-tilt-compass.md` | `Tilt & Compass (チルト・ベアリング)` | `issue-21-tilt-compass-maplibre-3d.png`, `issue-21-tilt-compass-openmobilemaps.png` | エミュ + 実機 |
| 22 | `issue-22-measure-tool.md` | `Measure Tool (距離・面積計測)` | `issue-22-measure-tool-distance.png`, `issue-22-measure-tool-area.png` | エミュ |
| 23 | `issue-23-disaster-map.md` | `Disaster Map (防災マップ)` | `issue-23-disaster-map-overview.png`, `issue-23-disaster-map-filter.png`, `issue-23-disaster-map-nearest.png` | エミュ |
| 24 | `issue-24-photo-map.md` | `Photo Map (Exifフォトマップ)` | `issue-24-photo-map-initial.png`, `issue-24-photo-map-card.png`, `issue-24-photo-map-device-photos.png` | 実機推奨（端末写真の選択） |
| 25 | `issue-25-provider-comparison.md` | `Provider Comparison (AAR/.so実測比較)` | `issue-25-provider-comparison-maplibre.png`, `issue-25-provider-comparison-omm.png`, `issue-25-provider-comparison-capability.png` | エミュ + 実機 |
| 26 | `issue-26-recomposition-opt.md` | `Recomposition Opt (再コンポーズ最適化)` | `issue-26-recomposition-opt-bad.png`, `issue-26-recomposition-opt-good.png` | エミュ |
| 27 | `issue-27-viewmodel-udf.md` | `UDF Architecture (ViewModel + StateFlow)` | `issue-27-udf-main.png`, `issue-27-udf-provider.png`, `issue-27-udf-rotation.png` | エミュ |
| 28 | `issue-28-ui-tests.md` | `MapConductor デモカタログ` / `Hello Map` | `issue-28-catalog-list.png`, `issue-28-hello-map-openmobilemaps.png` | 自動撮影 + 実機 |
| 29 | `issue-29-edge-cases-bugs.md` | `Edge Case Stress (エッジケース検証)` | 画像なし（logcat・ヒープ値・再現手順を本文へ） | 実機中心 |
| 30 | `issue-30-feature-requests.md` | — | 画像なし（表・コードのみ） | — |
| 31 | `issue-31-google-maps-provider.md` | `Three Providers (3プロバイダ切替)` | `issue-31-three-providers.png` | 要 API キー（エミュ可） |
| 32 | `issue-32-other-providers-comparison.md` | — | `issue-32-other-providers.png`（比較表の画像。再撮なら画面キャプチャ） | — |
| 33 | `issue-33-flutter-platformview.md` | — | `issue-33-flutter-map.png`, `issue-33-flutter-provider.png` | Flutter 側の実装が必要 |
| 34 | `issue-34-dart-native-jnigen.md` | — | 画像なし | — |
| 35 | `issue-35-kmp-abstraction.md` | — | 画像なし | — |
| 36 | `issue-36-responsive-layout.md` | `Responsive Layout (600dp 2ペイン)` | `issue-36-responsive-compact.png`, `issue-36-responsive-two-pane.png`, `issue-36-responsive-force-preview.png` | エミュ（幅切替） |
| 37 | `issue-37-bom-upgrade-guide.md` | — | `issue-37-bom-upgrade.png`（`scripts/check_mapconductor_bom.sh` の出力） | ホスト |
| 38 | `issue-38-compose-preview.md` | `Preview Safe Map (@Preview安全化)` | 画像なし（Android Studio Preview のスクショは任意） | — |
| 39 | `issue-39-accessibility.md` | `Accessible Map (アクセシビリティ)` | `issue-39-accessible-overview.png`, `issue-39-accessible-high-contrast.png`, `issue-39-accessible-talkback.png` | 実機 or エミュ（TalkBack） |
| 40 | `issue-40-grand-summary.md` | — | 画像なし（#2〜#39 の画像を再利用） | — |

### 6.3 記事別の補足

- **#1**: `qiita-draft.md` だけ画像 URL が raw.githubusercontent の絶対 URL。既存の `screenshots/` に
  `step1-*`〜`step4-*` が揃っているため、基本は再撮不要。GIF 化するなら
  `step4-camera-handoff` の前後を `record` で撮り、`step4-provider-switch.gif` を追加する。
- **#2**: 性能表（`TODO` セル）はスクショでは埋まらない。`adb logcat -s MCMarkerTrace` で
  `elapsedMs=` を拾い、計測条件（端末・件数・プロバイダ）と一緒に記録する。
- **#15**: ダークモードは `adb shell cmd uimode night yes` / `no` で切り替えると確実。
  アプリ内トグルと OS 連動の両方を撮ると記事の主張が伝わる。
- **#17**: 位置モックは「エミュレータの Extended Controls」と「アプリ内の疑似現在地」で
  どちらを撮ったかキャプションに書く。実機の実測と混同しない。
- **#20**: 機内モードは `adb shell cmd connectivity airplane-mode enable` / `disable`。
  オンライン → 機内（ヒット）→ 機内（ミス）の 3 枚を同じカメラで撮る。
- **#24**: 端末写真は `adb push` で `/sdcard/Pictures/` に Exif 付き JPEG を置くと、
  実機でなくても「端末写真から選ぶ」導線を撮れる。
- **#28**: 画像は `CatalogSmokeUiTest` の自動撮影結果をそのまま使える。
  `catalog-list` は provider が `none` なのでファイル名に `-none-` が入る点だけ注意。
- **#36**: 2 ペインは幅 600dp 以上が必要。`adb shell wm size 1600x2560` + `wm density 240` などで
  疑似的に広い画面を作れるが、**元に戻すのを忘れない**（`wm size reset` / `wm density reset`）。
- **#39**: TalkBack は `adb shell settings put secure enabled_accessibility_services` を直接いじらず、
  設定画面から ON にするのが安全。読み上げ中のスクショは TalkBack のフォーカス枠が写る。

---

## 7. 困ったときの早見表

| 症状 | 原因の候補 | 対処 |
|---|---|---|
| `error: 接続中のデバイスがありません` | 未接続 / 複数台で未指定 / スリープ | `adb devices -l`、`ADB_SERIAL` 指定、`KEYCODE_WAKEUP` |
| スクショが 0 バイト | `adb` が別 SDK のもの / 端末が unauthorized | `which adb`、`adb kill-server` |
| スクショにデバッグ枠や通知が出る | ステータスバー設定 | 2.4 のデモモード、通知 OFF |
| OMM だけ真っ白 | GLES 3.2 非対応 | 実機で撮る（5.2） |
| Google Maps が出ない | キー未設定 / `default` イメージ / 再インストール忘れ | 5.3 の確認手順 |
| GIF が重い | fps・解像度・秒数 | `fps=10`、`scale=540:-1`、`-t 5` |
| `screenrecord` が失敗 | 録画時間超過 / 解像度変更 / `FLAG_SECURE` | 180 秒以内、録画中に設定変更しない |
| 画面が縦にならない | 自動回転 ON | `settings put system accelerometer_rotation 0`、`user_rotation 0` |

---

## 8. 参考

- `scripts/capture_emulator.sh` — スクショ / 録画スクリプト（`help` で使い方表示）
- `app/src/androidTest/java/com/example/mapconductorprc/CatalogSmokeUiTest.kt` — 自動巡回・スクショ回帰
- `app/src/main/java/com/example/mapconductorprc/CatalogScreen.kt` — デモ一覧と画面名の定義
- `article/issue-28-ui-tests.md` — UiAutomator とスクショ回帰の設計
- `article/issue-31-google-maps-provider.md` — Google Maps のキー注入とフォールバック
- [Android Developers: エミュレータで位置を設定する](https://developer.android.com/studio/run/emulator#location)
- [Android Developers: adb](https://developer.android.com/tools/adb)
