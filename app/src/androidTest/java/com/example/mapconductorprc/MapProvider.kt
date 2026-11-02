package com.example.mapconductorprc

import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until

private const val SWITCH_TIMEOUT_MS = 10_000L
private const val SWITCH_TO_GOOGLE_MAPS = "Google Maps に切り替え"
private const val SWITCH_TO_MAPLIBRE = "MapLibre に切り替え"

enum class MapProvider(private val label: String) {
    MapLibre("MapLibre"),
    GoogleMaps("Google Maps"),
    ;

    override fun toString(): String = label
}

// 起動直後は MapLibre。Google Maps は画面上の切り替えボタンで移る
fun UiDevice.showMapWith(provider: MapProvider) {
    if (provider == MapProvider.MapLibre) return

    val button = wait(Until.findObject(By.text(SWITCH_TO_GOOGLE_MAPS)), SWITCH_TIMEOUT_MS)
        ?: throw AssertionError("「$SWITCH_TO_GOOGLE_MAPS」ボタンが見つかりません")
    button.click()
    if (!wait(Until.hasObject(By.text(SWITCH_TO_MAPLIBRE)), SWITCH_TIMEOUT_MS)) {
        throw AssertionError("$provider に切り替わりませんでした")
    }
}
