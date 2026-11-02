package com.example.mapconductorprc

import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until

private const val SWITCH_TIMEOUT_MS = 10_000L
private const val SWITCH_TO_OPEN_MOBILE_MAPS = "Open Mobile Maps に切り替え"
private const val SWITCH_TO_MAPLIBRE = "MapLibre に切り替え"

enum class MapProvider(private val label: String) {
    MapLibre("MapLibre"),
    OpenMobileMaps("Open Mobile Maps"),
    ;

    override fun toString(): String = label
}

// 起動直後は MapLibre。Open Mobile Maps は画面上の切り替えボタンで移る
fun UiDevice.showMapWith(provider: MapProvider) {
    if (provider == MapProvider.MapLibre) return

    val button = wait(Until.findObject(By.text(SWITCH_TO_OPEN_MOBILE_MAPS)), SWITCH_TIMEOUT_MS)
        ?: throw AssertionError("「$SWITCH_TO_OPEN_MOBILE_MAPS」ボタンが見つかりません")
    button.click()
    if (!wait(Until.hasObject(By.text(SWITCH_TO_MAPLIBRE)), SWITCH_TIMEOUT_MS)) {
        throw AssertionError("$provider に切り替わりませんでした")
    }
}
