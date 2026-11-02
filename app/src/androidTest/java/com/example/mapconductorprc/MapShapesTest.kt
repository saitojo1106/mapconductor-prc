package com.example.mapconductorprc

import android.graphics.Bitmap
import android.graphics.Color
import android.os.SystemClock
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import com.mapconductor.core.features.GeoPoint
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized
import kotlin.math.PI
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.tan

private val CAMERA_CENTER = GeoPoint(35.6812, 139.7671)
private const val CAMERA_ZOOM = 13.5

private const val DRAW_TIMEOUT_MS = 30_000L
private const val POLL_INTERVAL_MS = 1_000L
private const val SAMPLE_RADIUS_PX = 2
private const val REQUIRED_MATCH_RATIO = 0.6

// 東京駅から約600m（半径1kmの円の内側）
private val CIRCLE_SAMPLES = listOf(
    GeoPoint(35.6812, 139.7737),
    GeoPoint(35.6758, 139.7671),
    GeoPoint(35.6774, 139.7718),
)

// 神田〜秋葉原の区間上（円の外側）
private val POLYLINE_SAMPLES = listOf(
    GeoPoint(35.69411, 139.77167),
    GeoPoint(35.6951, 139.7720),
    GeoPoint(35.69609, 139.77233),
)

// 皇居の中心付近
private val POLYGON_SAMPLES = listOf(
    GeoPoint(35.6843, 139.7529),
    GeoPoint(35.6860, 139.7520),
    GeoPoint(35.6825, 139.7540),
)

// 図形は MapLibre の描画レイヤーに直接描かれ、アクセシビリティツリーには現れない。
// 画面のスクショを撮り、図形の内側に来るはずの点の色で描画を確かめる
@RunWith(Parameterized::class)
class MapShapesTest(private val provider: MapProvider) {
    companion object {
        @JvmStatic
        @Parameterized.Parameters(name = "{0}")
        fun providers(): List<MapProvider> = MapProvider.entries
    }

    @get:Rule
    val activityRule = ActivityScenarioRule(MainActivity::class.java)

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val density = instrumentation.targetContext.resources.displayMetrics.density

    @Before
    fun setUp() {
        UiDevice.getInstance(instrumentation).showMapWith(provider)
    }

    @Test
    fun circleIsDrawnAroundTokyoStation() {
        assertDrawn("円（青）", CIRCLE_SAMPLES) { r, g, b -> b > r + 30 && b > g + 30 }
    }

    @Test
    fun polylineIsDrawnFromKandaToAkihabara() {
        assertDrawn("線（赤）", POLYLINE_SAMPLES) { r, g, b -> r > 180 && g < 100 && b < 100 }
    }

    @Test
    fun polygonIsDrawnOverImperialPalace() {
        assertDrawn("多角形（マゼンタ）", POLYGON_SAMPLES) { r, g, b -> r > g + 30 && b > g + 30 }
    }

    // タイルと図形は非同期に描かれるので、色が揃うまで撮り直す
    private fun assertDrawn(name: String, samples: List<GeoPoint>, matches: (Int, Int, Int) -> Boolean) {
        val deadline = SystemClock.uptimeMillis() + DRAW_TIMEOUT_MS
        var ratio = 0.0
        while (SystemClock.uptimeMillis() < deadline) {
            val screenshot = instrumentation.uiAutomation.takeScreenshot()
            ratio = matchRatio(screenshot, samples, matches)
            screenshot.recycle()
            if (ratio >= REQUIRED_MATCH_RATIO) return
            SystemClock.sleep(POLL_INTERVAL_MS)
        }
        fail("$provider で $name が描画されていません（色の一致率 ${(ratio * 100).roundToInt()}%）")
    }

    // 地名ラベルや道路が重なる画素もあるので、各点の周囲の画素の多数決で判定する
    private fun matchRatio(screenshot: Bitmap, samples: List<GeoPoint>, matches: (Int, Int, Int) -> Boolean): Double {
        var matched = 0
        var total = 0
        samples.forEach { point ->
            val (cx, cy) = toScreen(point, screenshot.width, screenshot.height)
            for (dx in -SAMPLE_RADIUS_PX..SAMPLE_RADIUS_PX) {
                for (dy in -SAMPLE_RADIUS_PX..SAMPLE_RADIUS_PX) {
                    val pixel = screenshot.getPixel(cx + dx, cy + dy)
                    total++
                    if (matches(Color.red(pixel), Color.green(pixel), Color.blue(pixel))) matched++
                }
            }
        }
        return matched.toDouble() / total
    }

    // MapConductor のズームは Google Maps 基準（256px タイル）。地図は全画面なのでカメラ中心＝画面中央
    private fun toScreen(point: GeoPoint, width: Int, height: Int): Pair<Int, Int> {
        val worldPx = 256 * 2.0.pow(CAMERA_ZOOM) * density
        val x = width / 2.0 + (point.longitude - CAMERA_CENTER.longitude) / 360.0 * worldPx
        val y = height / 2.0 - (mercatorY(point.latitude) - mercatorY(CAMERA_CENTER.latitude)) * worldPx / (2 * PI)
        return x.roundToInt() to y.roundToInt()
    }

    private fun mercatorY(latitude: Double): Double = ln(tan(PI / 4 + Math.toRadians(latitude) / 2))
}
