package com.example.mapconductorprc

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import android.os.SystemClock
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Direction
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until
import com.example.mapconductorprc.uiauto.RegressionResult
import com.example.mapconductorprc.uiauto.RegressionVerdict
import com.example.mapconductorprc.uiauto.ScreenshotMetadata
import com.example.mapconductorprc.uiauto.compareScreenshotPixels
import com.example.mapconductorprc.uiauto.screenshotMetadataJson
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.Locale

private const val CATALOG_TITLE = "MapConductor デモカタログ"
private const val HELLO_MAP_TITLE = "Hello Map (基本図形 & SDK切替)"
private const val BACK_LABEL = "← 戻る"
private const val MAPLIBRE_SWITCH_LABEL = "MapLibre に切り替え"

private const val LAUNCH_TIMEOUT_MS = 30_000L
private const val STEP_TIMEOUT_MS = 10_000L
private const val SCROLL_STEP_TIMEOUT_MS = 1_000L
private const val MAX_SCROLLS = 8

// 地図タイルは非同期に読み込まれ、Espresso のようなアイドル待ちが効かない。
// スクショの揺れを抑えるため、読み込み完了とみなすまでの固定待ちを入れる
private const val MAP_SETTLE_MS = 3_000L

private const val SCREENSHOT_DIR = "ui-screenshots"
private const val BASELINE_DIR = "ui-screenshots-baseline"

@RunWith(AndroidJUnit4::class)
class CatalogSmokeUiTest {

    @get:Rule
    val activityRule = ActivityScenarioRule(MainActivity::class.java)

    private val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())

    @Test
    fun launchesCatalogAndSavesScreenshot() {
        assertCatalogVisible()

        val saved = capture("catalog-list", provider = "none")

        assertTrue("スクリーンショットが保存されていません: $saved", saved.isFile)
        assertTrue("スクリーンショットが空です: $saved", saved.length() > 0L)
        assertTrue(metadataFileFor(saved).isFile)
    }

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
        val captured = capture("hello-map", provider = "openmobilemaps")
        assertTrue(captured.isFile)
    }

    @Test
    fun backFromDemoReturnsToCatalog() {
        openDemo(HELLO_MAP_TITLE)
        capture("hello-map-detail", provider = "maplibre")

        val back = device.wait(Until.findObject(By.text(BACK_LABEL)), STEP_TIMEOUT_MS)
            ?: throw AssertionError("「$BACK_LABEL」が見つかりません")
        back.click()

        assertCatalogVisible()
    }

    private fun assertCatalogVisible() {
        assertTrue(
            "カタログ一覧が表示されませんでした",
            device.wait(Until.hasObject(By.text(CATALOG_TITLE)), LAUNCH_TIMEOUT_MS),
        )
    }

    private fun openDemo(title: String) {
        assertCatalogVisible()
        findWithScroll(title).click()
        assertTrue(
            "「$title」のデモ画面へ遷移しませんでした",
            device.wait(Until.hasObject(By.text(BACK_LABEL)), STEP_TIMEOUT_MS),
        )
    }

    // カタログは LazyColumn なので、画面外のカードは下へスクロールしながら探す
    private fun findWithScroll(text: String): UiObject2 {
        device.wait(Until.findObject(By.text(text)), STEP_TIMEOUT_MS)?.let { return it }

        repeat(MAX_SCROLLS) {
            val list = device.findObject(By.scrollable(true)) ?: return@repeat
            list.scroll(Direction.DOWN, 0.8f)
            device.wait(Until.findObject(By.text(text)), SCROLL_STEP_TIMEOUT_MS)?.let { return it }
        }
        throw AssertionError("「$text」が見つかりません")
    }

    private fun capture(caseId: String, provider: String): File {
        val metadata = metadataFor(caseId, provider)
        val directory = screenshotDirectory(SCREENSHOT_DIR)
        val file = File(directory, metadata.fileName)

        val bitmap = device.takeScreenshot()
            ?: throw AssertionError("スクリーンショットを取得できませんでした: $caseId")
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        val regression = compareAgainstBaseline(metadata, bitmap)
        File(directory, metadata.metadataFileName)
            .writeText(screenshotMetadataJson(metadata, regression))

        assertTrue("スクリーンショットのサイズが不正です: ${bitmap.width}x${bitmap.height}", bitmap.width > 0 && bitmap.height > 0)
        return file
    }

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

    private fun Bitmap.argbPixels(): IntArray =
        IntArray(width * height).also { getPixels(it, 0, width, 0, 0, width, height) }

    private fun metadataFor(caseId: String, provider: String): ScreenshotMetadata {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val targetContext = instrumentation.targetContext
        val metrics = targetContext.resources.displayMetrics
        return ScreenshotMetadata(
            caseId = caseId,
            provider = provider,
            capturedAtMillis = System.currentTimeMillis(),
            deviceModel = Build.MODEL,
            sdkInt = Build.VERSION.SDK_INT,
            localeTag = Locale.getDefault().toLanguageTag(),
            densityDpi = metrics.densityDpi,
            widthPx = device.displayWidth,
            heightPx = device.displayHeight,
            gitRevision = InstrumentationRegistry.getArguments().getString("gitRevision"),
        )
    }

    private fun metadataFileFor(screenshot: File): File =
        File(screenshot.parentFile, screenshot.nameWithoutExtension + ".json")

    // 端末内の外部ファイル領域に置くと、adb pull でそのまま回収できる
    private fun screenshotDirectory(name: String): File {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val root = context.getExternalFilesDir(null) ?: context.filesDir
        return File(root, name).apply { mkdirs() }
    }
}
