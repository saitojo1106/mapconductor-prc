package com.example.mapconductorprc.demos

import androidx.compose.ui.graphics.toArgb
import com.mapconductor.core.features.GeoPoint
import com.mapconductor.core.map.MapCameraPosition
import java.util.Locale
import kotlin.math.pow

// アクセシブル地図画面の純粋ロジック。Compose / Android API に依存させず JVM テストで検証する。

internal const val ACCESSIBLE_MIN_ZOOM = 3.0
internal const val ACCESSIBLE_MAX_ZOOM = 20.0
internal const val ACCESSIBLE_ZOOM_STEP = 0.75

// 1 回のパンボタンで動かす量。ズーム 0 の世界幅 360 度を基準に、表示中のズームで割る。
internal const val ACCESSIBLE_PAN_FRACTION = 0.25

internal const val ACCESSIBLE_MAX_LATITUDE = 85.0

internal enum class AccessiblePanDirection(val label: String) {
    UP("上へ移動"),
    DOWN("下へ移動"),
    LEFT("左へ移動"),
    RIGHT("右へ移動"),
}

internal enum class WcagContrastLevel(val label: String) {
    AAA("WCAG AAA"),
    AA("WCAG AA"),
    AA_LARGE("WCAG AA（大文字）"),
    FAIL("WCAG 未達"),
}

internal data class AccessibleCategoryColors(
    val fill: Int,
    val label: Int,
    val labelOutline: Int,
)

internal data class AccessibleMapPalette(
    val highContrast: Boolean,
    val panelBackground: Int,
    val panelForeground: Int,
    val mutedForeground: Int,
    val selectedRowBackground: Int,
    val selectedRowForeground: Int,
    val markerStroke: Int,
    val markerStrokeWidthDp: Float,
    val markerLabelSizeSp: Float,
)

// 通常パレット: 既存カテゴリ色を使い、ラベルは白。
// 高コントラストパレット: 色覚多様性でも区別しやすい Okabe-Ito 系の 4 色に置き換え、
// 文字色は「塗りつぶしとのコントラストが最大になる側（黒 or 白）」を選ぶ。
private const val OKABE_ITO_ORANGE = 0xFFE69F00.toInt()
private const val OKABE_ITO_BLUISH_GREEN = 0xFF009E73.toInt()
private const val OKABE_ITO_REDDISH_PURPLE = 0xFFCC79A7.toInt()
private const val OKABE_ITO_BLUE = 0xFF0072B2.toInt()

private const val HIGH_CONTRAST_WHITE = 0xFFFFFFFF.toInt()
private const val HIGH_CONTRAST_BLACK = 0xFF000000.toInt()
private const val HIGH_CONTRAST_AMBER = 0xFFFFD54F.toInt()

internal fun accessibleCategoryColors(
    category: SpotCategory,
    highContrast: Boolean,
): AccessibleCategoryColors =
    if (highContrast) {
        when (category) {
            SpotCategory.CAFE -> AccessibleCategoryColors(
                fill = OKABE_ITO_ORANGE,
                label = HIGH_CONTRAST_BLACK,
                labelOutline = HIGH_CONTRAST_WHITE,
            )
            SpotCategory.PARK -> AccessibleCategoryColors(
                fill = OKABE_ITO_BLUISH_GREEN,
                label = HIGH_CONTRAST_BLACK,
                labelOutline = HIGH_CONTRAST_WHITE,
            )
            SpotCategory.MUSEUM -> AccessibleCategoryColors(
                fill = OKABE_ITO_REDDISH_PURPLE,
                label = HIGH_CONTRAST_BLACK,
                labelOutline = HIGH_CONTRAST_WHITE,
            )
            SpotCategory.STATION -> AccessibleCategoryColors(
                fill = OKABE_ITO_BLUE,
                label = HIGH_CONTRAST_WHITE,
                labelOutline = HIGH_CONTRAST_BLACK,
            )
        }
    } else {
        AccessibleCategoryColors(
            fill = category.color.toArgb(),
            label = HIGH_CONTRAST_WHITE,
            labelOutline = HIGH_CONTRAST_BLACK,
        )
    }

internal fun accessibleMapPalette(highContrast: Boolean): AccessibleMapPalette =
    if (highContrast) {
        AccessibleMapPalette(
            highContrast = true,
            panelBackground = HIGH_CONTRAST_WHITE,
            panelForeground = HIGH_CONTRAST_BLACK,
            mutedForeground = HIGH_CONTRAST_BLACK,
            selectedRowBackground = HIGH_CONTRAST_AMBER,
            selectedRowForeground = HIGH_CONTRAST_BLACK,
            markerStroke = HIGH_CONTRAST_BLACK,
            markerStrokeWidthDp = 4f,
            markerLabelSizeSp = 14f,
        )
    } else {
        AccessibleMapPalette(
            highContrast = false,
            panelBackground = HIGH_CONTRAST_WHITE,
            panelForeground = 0xFF1B1B1B.toInt(),
            mutedForeground = 0xFF555555.toInt(),
            selectedRowBackground = HIGH_CONTRAST_AMBER,
            selectedRowForeground = HIGH_CONTRAST_BLACK,
            markerStroke = HIGH_CONTRAST_WHITE,
            markerStrokeWidthDp = 2f,
            markerLabelSizeSp = 12f,
        )
    }

private fun linearizeChannel(channel: Int): Double {
    val srgb = (channel and 0xFF) / 255.0
    return if (srgb <= 0.04045) srgb / 12.92 else ((srgb + 0.055) / 1.055).pow(2.4)
}

// WCAG 2.1 の sRGB 相対輝度。引数は ARGB。
internal fun relativeLuminance(argb: Int): Double {
    val red = linearizeChannel((argb shr 16) and 0xFF)
    val green = linearizeChannel((argb shr 8) and 0xFF)
    val blue = linearizeChannel(argb and 0xFF)
    return 0.2126 * red + 0.7152 * green + 0.0722 * blue
}

// WCAG 2.1 のコントラスト比 (L1 + 0.05) / (L2 + 0.05)。1.0〜21.0。
internal fun contrastRatio(foreground: Int, background: Int): Double {
    val first = relativeLuminance(foreground)
    val second = relativeLuminance(background)
    val lighter = maxOf(first, second)
    val darker = minOf(first, second)
    return (lighter + 0.05) / (darker + 0.05)
}

// 通常テキストは 4.5:1、18pt 以上または 14pt 太字は 3:1 が AA の下限。
internal fun wcagContrastLevel(ratio: Double, largeText: Boolean = false): WcagContrastLevel =
    when {
        ratio >= 7.0 -> WcagContrastLevel.AAA
        ratio >= 4.5 -> WcagContrastLevel.AA
        largeText && ratio >= 3.0 -> WcagContrastLevel.AA_LARGE
        else -> WcagContrastLevel.FAIL
    }

internal fun meetsWcagAa(ratio: Double, largeText: Boolean = false): Boolean =
    ratio >= if (largeText) 3.0 else 4.5

// スクリーンリーダー向けの 1 行ラベル。順番・件数・名称・カテゴリ・評価・座標・状態を読み上げる。
internal fun accessibleSpotLabel(
    spot: Spot,
    index: Int,
    total: Int,
    selected: Boolean,
): String {
    val position = "緯度 ${formatAccessibleCoordinate(spot.position.latitude)}、" +
        "経度 ${formatAccessibleCoordinate(spot.position.longitude)}"
    val rating = String.format(Locale.US, "評価 %.1f", spot.rating)
    val state = if (selected) "選択中" else "未選択"
    return "${index + 1} / $total 件。${spot.name}。カテゴリ ${spot.category.label}。" +
        "$rating。$position。${spot.description}。$state"
}

internal fun accessibleSpotAnnouncement(spot: Spot, camera: MapCameraPosition): String =
    "${spot.name}（${spot.category.label}）を選択しました。" +
        accessibleCameraDescription(camera)

internal fun accessibleCameraDescription(camera: MapCameraPosition): String =
    "地図の中心 緯度 ${formatAccessibleCoordinate(camera.position.latitude)}、" +
        "経度 ${formatAccessibleCoordinate(camera.position.longitude)}、" +
        "ズーム ${formatAccessibleZoom(camera.zoom)}。"

internal fun formatAccessibleCoordinate(value: Double): String =
    String.format(Locale.US, "%.4f", value)

internal fun formatAccessibleZoom(zoom: Double): String =
    String.format(Locale.US, "%.1f", zoom)

internal fun zoomCamera(
    camera: MapCameraPosition,
    delta: Double,
): MapCameraPosition {
    val nextZoom = (camera.zoom + delta).coerceIn(ACCESSIBLE_MIN_ZOOM, ACCESSIBLE_MAX_ZOOM)
    return camera.copy(zoom = nextZoom)
}

internal fun panStepDegrees(zoom: Double): Double {
    val safeZoom = zoom.coerceIn(ACCESSIBLE_MIN_ZOOM, ACCESSIBLE_MAX_ZOOM)
    return 360.0 / 2.0.pow(safeZoom) * ACCESSIBLE_PAN_FRACTION
}

internal fun panCamera(
    camera: MapCameraPosition,
    direction: AccessiblePanDirection,
): MapCameraPosition {
    val step = panStepDegrees(camera.zoom)
    var latitude = camera.position.latitude
    var longitude = camera.position.longitude
    when (direction) {
        AccessiblePanDirection.UP -> latitude += step
        AccessiblePanDirection.DOWN -> latitude -= step
        AccessiblePanDirection.LEFT -> longitude -= step
        AccessiblePanDirection.RIGHT -> longitude += step
    }
    return camera.copy(
        position = GeoPoint(
            latitude = latitude.coerceIn(-ACCESSIBLE_MAX_LATITUDE, ACCESSIBLE_MAX_LATITUDE),
            longitude = normalizeLongitude(longitude),
        ),
    )
}

internal fun normalizeLongitude(longitude: Double): Double {
    var value = longitude % 360.0
    if (value > 180.0) value -= 360.0
    if (value < -180.0) value += 360.0
    return value
}
