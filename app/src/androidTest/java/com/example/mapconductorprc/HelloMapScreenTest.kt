package com.example.mapconductorprc

import android.os.SystemClock
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

private const val BUBBLE_TEXT = "Hello, MapConductor"
private const val MAP_READY_TIMEOUT_MS = 30_000L
private const val RETRY_INTERVAL_MS = 2_000L
private const val CLOSE_TIMEOUT_MS = 5_000L

// デフォルトのマーカーアイコンは下端中央が座標に合うので、座標より少し上を叩くとアイコンに当たる
private const val MARKER_ICON_OFFSET_DP = 12

// 地図ライブラリがメインスレッドで処理を回し続けるため、Espresso / Compose テストの
// アイドル待ちが終わらない。操作も検証も UiAutomator で行う
@RunWith(Parameterized::class)
class HelloMapScreenTest(private val provider: MapProvider) {
    companion object {
        @JvmStatic
        @Parameterized.Parameters(name = "{0}")
        fun providers(): List<MapProvider> = MapProvider.entries
    }

    @get:Rule
    val activityRule = ActivityScenarioRule(MainActivity::class.java)

    private val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())

    @Before
    fun setUp() {
        device.showMapWith(provider)
    }

    @Test
    fun tappingMarkerShowsInfoBubble() {
        assertFalse(device.hasObject(By.text(BUBBLE_TEXT)))

        tapMarkerUntilBubbleShown()

        assertTrue(device.hasObject(By.text(BUBBLE_TEXT)))
    }

    @Test
    fun tappingMapClosesInfoBubble() {
        tapMarkerUntilBubbleShown()

        tapScreenAt(fractionX = 0.2f, fractionY = 0.8f)

        assertTrue(device.wait(Until.gone(By.text(BUBBLE_TEXT)), CLOSE_TIMEOUT_MS))
    }

    // スタイルの読み込みが終わるまでマーカーは描画されないので、表示されるまで間隔を空けてタップし直す
    private fun tapMarkerUntilBubbleShown() {
        val deadline = SystemClock.uptimeMillis() + MAP_READY_TIMEOUT_MS
        while (SystemClock.uptimeMillis() < deadline) {
            tapMarker()
            if (device.wait(Until.hasObject(By.text(BUBBLE_TEXT)), RETRY_INTERVAL_MS)) return
        }
        throw AssertionError("$provider でマーカーをタップしても「$BUBBLE_TEXT」が表示されませんでした")
    }

    // MainActivity は edge-to-edge で地図が全画面なので、カメラ中心（＝マーカー）は画面中央にある
    private fun tapMarker() {
        val density = InstrumentationRegistry.getInstrumentation().targetContext.resources.displayMetrics.density
        device.click(
            device.displayWidth / 2,
            device.displayHeight / 2 - (MARKER_ICON_OFFSET_DP * density).toInt(),
        )
    }

    private fun tapScreenAt(fractionX: Float, fractionY: Float) {
        device.click(
            (device.displayWidth * fractionX).toInt(),
            (device.displayHeight * fractionY).toInt(),
        )
    }
}
