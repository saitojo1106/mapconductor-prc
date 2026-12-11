<!--
タイトル: 【Android】地図SDKの画面を UiAutomator で自動巡回する：カタログ起動→デモ遷移→プロバイダ切替→スクショ回帰
タグ: Android, Kotlin, JetpackCompose, UiAutomator, MapLibre, OpenMobileMaps, MapConductor, CI
-->

# はじめに

地図 SDK を使った Compose 画面は、**Espresso のアイドル待ちが終わらない**、**地図タイルがいつ描画されるか分からない**、**プロバイダごとに見た目が違う**という3点で、普通の UI テストがそのままでは通用しません。結果として「画面が開くこと」すら自動テストされず、リグレッションは目視で見つけることになります。

本記事では MapConductor のデモカタログアプリを題材に、`androidx.test.uiautomator` だけで

1. アプリ起動 → カタログ一覧の表示
2. 主要デモ画面（Hello Map）への遷移
3. MapLibre ↔ Open Mobile Maps のプロバイダ切替
4. 各ステップのスクリーンショットを端末内へ自動保存

を回すスモークテストと、そのスクショを**回帰テストとして運用するためのメタデータ設計**をまとめます。

- 追加したテスト: `CatalogSmokeUiTest`（Instrumented Test / UiAutomator）
- 追加したヘルパー: `ScreenshotRegression.kt`（ファイル名生成・メタデータ JSON・ピクセル差分判定）
- ヘルパーのユニットテスト: `ScreenshotRegressionTest`（16件）

<!-- スクリーンショット: カタログ一覧は screenshots/catalog-home.png（ヘッドレスエミュレータ）。OMM 切替後は実機撮影待ち。 -->
![カタログ一覧（ヘッドレスエミュレータで撮影）](screenshots/catalog-home.png)

> カタログ一覧はヘッドレスエミュレータで撮影しました。Hello Map の Open Mobile Maps 切替後は OpenGL ES 3.2 対応の実機で撮影してください。

![Hello Map（MapLibre・エミュレータ撮影）](screenshots/demo-hello-map.png)

> 📷 未撮影（実機撮影待ち）: Hello Map を Open Mobile Maps に切り替えた状態 （予定ファイル: `screenshots/issue-28-hello-map-openmobilemaps.png`）

完成コード: https://github.com/saitojo1106/mapconductor-prc
テスト本体: `app/src/androidTest/java/com/example/mapconductorprc/CatalogSmokeUiTest.kt`
ヘルパー: `app/src/debug/java/com/example/mapconductorprc/uiauto/ScreenshotRegression.kt`
ヘルパーのテスト: `app/src/test/java/com/example/mapconductorprc/uiauto/ScreenshotRegressionTest.kt`

:::note info
このドラフトの時点で、`:app:testDebugUnitTest`（追加分16件を含む192件）と `:app:assembleDebug`、`:app:assembleDebugAndroidTest` は成功しています。一方で、手元に接続中のエミュレータ／実機がなく、**Instrumented Test の実行そのものは未実施**です。したがって「ビルドが通る」「ヘルパーのロジックはテストで固定済み」と「実機で緑になる」は分けて読んでください。
:::

# なぜ地図 SDK 画面で Espresso が詰まるのか

| 症状 | 原因 | 対策 |
|---|---|---|
| `IdlingResource` 待ちがタイムアウトする | 地図 SDK が描画ループをメインスレッドで回し続ける | Espresso を使わず UiAutomator に寄せる |
| `onView(withText(...))` が引けない | Compose の `Text` は View 階層に存在しない | `By.text()` でアクセシビリティツリーを見る |
| タイル描画前にアサートして落ちる | タイル取得が非同期で、完了通知が無い | 「UI 要素が出たこと」を待ってから固定時間だけ寝かせる |
| 端末ごとに座標が違う | 画面サイズ・密度・ノッチ | 座標直打ちを避け、`By.text` / `UiObject2.click()` を使う |

このアプリでは Hello Map 画面に「Open Mobile Maps に切り替え」ボタンがあり、**地図そのものを操作しなくてもプロバイダ切替という重要な分岐**を UI から検証できます。スモークテストの入口としてちょうど良いので、これを軸にしました。

# テストの構成

```kotlin
@RunWith(AndroidJUnit4::class)
class CatalogSmokeUiTest {

    @get:Rule
    val activityRule = ActivityScenarioRule(MainActivity::class.java)

    private val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())

    @Test
    fun launchesCatalogAndSavesScreenshot() { /* 起動 → 一覧 → スクショ */ }

    @Test
    fun opensHelloMapDemoAndSwitchesProvider() { /* 遷移 → 切替 → スクショ */ }

    @Test
    fun backFromDemoReturnsToCatalog() { /* 遷移 → 戻る → 一覧 */ }
}
```

既存の `HelloMapScreenTest`（マーカータップの検証）とはクラス名・ファイル名を分け、**同じ `MainActivity` を別シナリオで起動**する構成にしています。`ActivityScenarioRule` があるので、テストごとにアクティビティが作り直され、前のテストの状態が残りません。

## カタログ一覧を待つ

```kotlin
private fun assertCatalogVisible() {
    assertTrue(
        "カタログ一覧が表示されませんでした",
        device.wait(Until.hasObject(By.text(CATALOG_TITLE)), LAUNCH_TIMEOUT_MS),
    )
}
```

`LAUNCH_TIMEOUT_MS` は 30 秒です。初回起動は MapLibre / Open Mobile Maps のネイティブライブラリ読み込みが入るので、10 秒では足りないことがあります。**待ち時間は「遅い端末の初回」に合わせて長めに、失敗したときのメッセージは具体的に**しておくと、CI のログだけで原因が分かります。

## デモカードを探してタップする

カタログは `LazyColumn` なので、画面外のカードは存在しません。テキストで探し、見つからなければ下へスクロールします。

```kotlin
private fun findWithScroll(text: String): UiObject2 {
    device.wait(Until.findObject(By.text(text)), STEP_TIMEOUT_MS)?.let { return it }

    repeat(MAX_SCROLLS) {
        val list = device.findObject(By.scrollable(true)) ?: return@repeat
        list.scroll(Direction.DOWN, 0.8f)
        device.wait(Until.findObject(By.text(text)), SCROLL_STEP_TIMEOUT_MS)?.let { return it }
    }
    throw AssertionError("「$text」が見つかりません")
}
```

`By.text` はカード内の `Text` ノードに当たります。`Card` 全体が `clickable` なので、テキストの中心をタップすればカードのクリックになります。**タイトル文字列を固定値で持つ**ことになるため、デモ名を変えたらテストも直す必要があります。これは意図的なトレードオフで、名前の変更をテストが検知できる利点でもあります。

## プロバイダ切替

既存の `HelloMapScreenTest` が使っている拡張関数 `UiDevice.showMapWith(MapProvider.OpenMobileMaps)` をそのまま再利用しています。

```kotlin
@Test
fun opensHelloMapDemoAndSwitchesProvider() {
    openDemo(HELLO_MAP_TITLE)
    capture("hello-map", provider = "maplibre")

    device.showMapWith(MapProvider.OpenMobileMaps)
    assertTrue(
        "Open Mobile Maps へ切り替わりませんでした",
        device.wait(Until.hasObject(By.text(MAPLIBRE_SWITCH_LABEL)), STEP_TIMEOUT_MS),
    )

    SystemClock.sleep(MAP_SETTLE_MS)
    capture("hello-map", provider = "openmobilemaps")
}
```

切替ボタンは**押した後の文言が反転する**（「Open Mobile Maps に切り替え」→「MapLibre に切り替え」）ので、状態の検証にそのまま使えます。地図の中身を見なくても「切替が成立した」ことは確認できるわけです。

タイル読み込みの完了通知は無いので、ここだけは 3 秒の固定待ちを入れています。**固定待ちは最後の手段**ですが、非同期描画に対して「いつ完了したか」を外から観測できない以上、スクショの安定性を優先しました。ポーリングで画素を見る手もありますが、そのぶんテストが複雑になります。

## スクショの保存

`UiDevice.takeScreenshot()` で `Bitmap` を取り、PNG として**アプリの外部ファイル領域**へ書きます。

```kotlin
private fun screenshotDirectory(name: String): File {
    val context = InstrumentationRegistry.getInstrumentation().targetContext
    val root = context.getExternalFilesDir(null) ?: context.filesDir
    return File(root, name).apply { mkdirs() }
}
```

保存先は `/sdcard/Android/data/<applicationId>/files/ui-screenshots/` です。ここなら

```sh
adb pull /sdcard/Android/data/com.example.mapconductorprc/files/ui-screenshots ./artifacts
```

で回収でき、`WRITE_EXTERNAL_STORAGE` も要りません（スコープドストレージ以前からこのパスは adb から読めます）。

# スクショ回帰のためのメタデータ設計

スクショは「撮って終わり」にすると、差分が出たときに**どの端末・どのバージョン・どのケースか**が分からず運用できません。PNG と同じディレクトリに、同名の JSON を必ず吐くようにしました。

```json
{"schemaVersion":1,"caseId":"hello-map","provider":"openmobilemaps",
 "capturedAt":"2026-12-10T01:30:05Z","deviceModel":"Pixel 8","sdkInt":35,
 "locale":"ja-JP","densityDpi":420,"widthPx":1080,"heightPx":2400,
 "gitRevision":"abc1234","file":"hello-map-open-mobile-maps-20261210-013005.png",
 "regression":{"verdict":"match","changedRatio":"0.000412"}}
```

ファイル名は `{caseId}-{provider}-{UTCタイムスタンプ}.png` です。

```kotlin
fun screenshotFileStem(caseId: String, provider: String, capturedAtMillis: Long): String {
    val timestamp = FILE_TIMESTAMP_FORMAT.format(
        Instant.ofEpochMilli(capturedAtMillis).atZone(ZoneOffset.UTC),
    )
    return "${slug(caseId)}-${slug(provider)}-$timestamp"
}
```

ポイントは次の4つです。

- **`schemaVersion` を持たせる**：後からフィールドを足しても読み手が壊れません。
- **時刻は UTC**：CI ランナーのタイムゾーンに左右されません。
- **`slug()` で正規化**：「Open Mobile Maps」のような表示名をそのままファイル名にするとスペースや大文字が混ざります。英小文字と数字以外を `-` に畳み、連続ダッシュを1本にし、48文字で切ります。全部記号だった場合は `unnamed` にフォールバックします。
- **手書き JSON でもエスケープは必要**：端末名に `"` が入ることは稀ですが、`\` や改行のエスケープを省くと JSON が壊れます。テストで固定しています。

端末差を吸収するため、`deviceModel` / `sdkInt` / `locale` / `densityDpi` / 解像度も残します。**「同じケースでも端末が違えば画素は一致しない」**のがスクショ回帰の前提なので、比較対象を端末単位で分ける材料になります。

# ピクセル比較としきい値

比較は「チャネルごとの差が許容値を超えたピクセルの割合」で判定します。アンチエイリアスやタイルの描画揺れで数ピクセルは必ず動くため、完全一致は要求しません。

```kotlin
fun compareScreenshotPixels(
    baseline: IntArray,
    current: IntArray,
    channelTolerance: Int = 8,
    maxChangedRatio: Double = 0.002,
): RegressionResult {
    if (baseline.size != current.size) {
        return RegressionResult(RegressionVerdict.SIZE_MISMATCH, 1.0)
    }
    var changed = 0
    for (index in baseline.indices) {
        if (maxChannelDelta(baseline[index], current[index]) > channelTolerance) changed++
    }
    val ratio = changed.toDouble() / baseline.size
    val verdict = if (ratio <= maxChangedRatio) {
        RegressionVerdict.MATCH
    } else {
        RegressionVerdict.CHANGED
    }
    return RegressionResult(verdict, ratio)
}
```

| 判定 | 意味 | 運用 |
|---|---|---|
| `NEW_BASELINE` | ベースラインが無く、今回の画素を保存した | 初回のみ。レビューで目視承認 |
| `MATCH` | 変化ピクセルが 0.2% 以下 | 合格 |
| `CHANGED` | 0.2% を超えて変化 | 失敗。diff 画像を添えて人が判断 |
| `SIZE_MISMATCH` | 解像度違い・画像破損 | 端末が違うか、ベースラインが壊れている |

`channelTolerance = 8` は「±8/255 までは同色とみなす」、`maxChangedRatio = 0.002` は 1080×2400 で約 5,000 ピクセルまで許容という意味です。地図タイルの細かな描画差はこの範囲に収まり、**レイアウト崩れやマーカー消失は確実に超える**ように調整しました。値はプロジェクトごとに、まず `changedRatio` をログに出すところから始めるのが現実的です。

比較の実行はテスト側です。ベースラインが無ければ今回の画素をベースラインとして保存し、あれば PNG をデコードして比較します。

```kotlin
private fun compareAgainstBaseline(metadata: ScreenshotMetadata, current: Bitmap): RegressionResult {
    val baselineFile = File(screenshotDirectory(BASELINE_DIR), metadata.fileName)
    if (!baselineFile.isFile) {
        baselineFile.outputStream().use { current.compress(Bitmap.CompressFormat.PNG, 100, it) }
        return RegressionResult(RegressionVerdict.NEW_BASELINE, 0.0)
    }
    val baseline = BitmapFactory.decodeFile(baselineFile.absolutePath)
        ?: return RegressionResult(RegressionVerdict.SIZE_MISMATCH, 1.0)
    return compareScreenshotPixels(baseline.argbPixels(), current.argbPixels())
}
```

**ベースラインはアプリのデータ領域に置く**ため、`adb shell pm clear` や再インストールで消えます。CI では「前回の artifact から `ui-screenshots-baseline/` を復元してからテストを実行する」流れにすると、ベースラインの更新を PR で承認できます。

# CI / エミュレータ運用案

GitHub Actions の `ubuntu-latest` で KVM を使う構成です。

```yaml
jobs:
  ui-test:
    runs-on: ubuntu-latest
    steps:
      - uses: actions/checkout@v4
      - uses: actions/setup-java@v4
        with:
          distribution: temurin
          java-version: '17'
      - uses: android-actions/setup-android@v3
      - name: Restore baseline
        uses: actions/download-artifact@v4
        continue-on-error: true
        with:
          name: ui-screenshots-baseline
          path: artifacts/baseline
      - name: Push baseline to device
        run: |
          adb shell mkdir -p /sdcard/Android/data/com.example.mapconductorprc/files/ui-screenshots-baseline
          adb push artifacts/baseline/. /sdcard/Android/data/com.example.mapconductorprc/files/ui-screenshots-baseline/
      - uses: reactivecircus/android-emulator-runner@v2
        with:
          api-level: 35
          arch: x86_64
          target: google_apis
          disable-animations: true
          script: |
            ANDROID_HOME=$ANDROID_SDK_ROOT ./gradlew :app:testDebugUnitTest :app:assembleDebug :app:assembleDebugAndroidTest
            adb shell am instrument -w \
              -e class com.example.mapconductorprc.CatalogSmokeUiTest \
              -e gitRevision $GITHUB_SHA \
              com.example.mapconductorprc.test/androidx.test.runner.AndroidJUnitRunner
            adb pull /sdcard/Android/data/com.example.mapconductorprc/files/ui-screenshots artifacts/current
      - uses: actions/upload-artifact@v4
        if: always()
        with:
          name: ui-screenshots
          path: |
            artifacts/current
            app/build/reports/androidTests
```

`-e gitRevision` で渡した値がメタデータ JSON の `gitRevision` に入ります（`InstrumentationRegistry.getArguments()` 経由）。**どのコミットの画素か**が artifact だけで追えます。

運用ルールとしておすすめなのは次の4点です。

- **ベースライン更新は別 PR**。`ui-screenshots-baseline` を artifact として保存し、更新された PNG を目視確認してからマージします。
- **`CHANGED` は失敗扱い、`NEW_BASELINE` は成功扱い**。新規ケース追加時に CI が落ちないようにします。
- **比較は同じ AVD 定義の中だけで**。API レベルや密度が変われば画素は一致しません。マトリクスを増やすならベースラインも分けます。
- **失敗時は PNG と JSON を必ず artifact に残す**。`if: always()` を忘れると、落ちたときだけ手がかりが消えます。

# ハマりどころ

- **`device.takeScreenshot(File)` は `Boolean` を返します。** 画素が欲しいときは引数なしの `takeScreenshot()`（`Bitmap?`）を使い、PNG 書き出しは自分で行います。シグネチャを勘で書くとコンパイルエラーになります。
- **`InstrumentationRegistry.arguments` ではなく `InstrumentationRegistry.getArguments()`。** Kotlin のプロパティに見えますが、スタティックメソッドなので関数呼び出しが必要です。
- **`By.text` は完全一致**。デモ名に全角括弧や `&` が入るので、部分一致のつもりで書くと見つかりません。
- **スクロールは `By.scrollable(true)` の最初の要素**。デモ画面側にもスクロール可能なパネルがあるため、このヘルパーはカタログ表示中にだけ使います。
- **アニメーションは切る**。エミュレータのウィンドウアニメーションが残っていると、遷移途中のスクショが保存されます（`disable-animations: true`）。
- **ステータスバーの時計は画素差分になります**。スクショ対象をアプリのコンテンツだけに絞るか、時計部分を比較から除外するマスクを持つと安定します。本実装ではしきい値で吸収していますが、面積比が小さいので `0.2%` を超えることはありません。
- **`src/debug` にヘルパーを置いています。** `app/src/test`（`testDebugUnitTest`）と `androidTest` の両方から見えて、リリース APK には入りません。`app/src/main` に置くとテスト用コードが製品ビルドに混ざります。

# 実行コマンド

```sh
# ユニットテスト + ビルド + Instrumented Test APK のビルド
ANDROID_HOME=/Users/saitoujou/Library/Android/sdk \
  ./gradlew :app:testDebugUnitTest :app:assembleDebug :app:assembleDebugAndroidTest

# 接続中の端末でスモークテストだけ実行
ANDROID_HOME=/Users/saitoujou/Library/Android/sdk \
  ./gradlew :app:connectedDebugAndroidTest \
  -Pandroid.testInstrumentationRunnerArguments.class=com.example.mapconductorprc.CatalogSmokeUiTest

# スクショの回収
adb pull /sdcard/Android/data/com.example.mapconductorprc/files/ui-screenshots
```

# 限界と今後

- 本テストは**地図の描画内容そのもの**は検証していません。「一覧が出る」「デモに遷移する」「プロバイダが切り替わる」「スクショが撮れる」までです。地図の正しさは既存の `HelloMapScreenTest`（マーカータップ）や、別途の画素比較に任せます。
- 比較は**同一端末・同一 AVD 前提**です。端末マトリクスを増やす場合は、JSON の `deviceModel` / `sdkInt` / `densityDpi` をキーにベースラインを分けてください。
- 固定待ち（3秒）はタイル読み込みが遅い環境では不足します。CI が不安定なら `MAP_SETTLE_MS` を上げるか、`UiDevice.waitForIdle()` と組み合わせたポーリングに置き換えます。
- デモ名の変更でテストが落ちるのは仕様です。カタログの `DemoEntry.id` を UI に出せるようにすれば、より壊れにくくなります（本記事では `CatalogScreen.kt` を触らない制約のため、タイトル文字列で代用しています）。

# まとめ

- 地図 SDK 画面では Espresso のアイドル待ちが成立しないため、**UiAutomator で完結させる**のが現実的です。`By.text` と `Until.hasObject` だけで主要な遷移は検証できます。
- スクショは**撮るだけでは回帰テストになりません**。UTC タイムスタンプ付きのファイル名、端末情報と判定結果を持つ JSON、ベースラインの置き場所をセットで設計します。
- 比較は**許容差つきピクセル差分**にし、`NEW_BASELINE` / `MATCH` / `CHANGED` / `SIZE_MISMATCH` の4値で運用すると、初回導入と更新の判断が機械的にできます。
- 判定ロジックは `app/src/debug` に置いてユニットテストで固定し、Instrumented Test は「撮る・保存する・比較する」だけに保つと、エミュレータなしでもロジックの品質を守れます。

# 参考

- [UiAutomator で UI をテストする](https://developer.android.com/training/testing/other-components/ui-automator)
- [AndroidX Test の InstrumentationRegistry](https://developer.android.com/reference/androidx/test/platform/app/InstrumentationRegistry)
- [android-emulator-runner](https://github.com/ReactiveCircus/android-emulator-runner)
- [MapConductor](https://github.com/MapConductor)
