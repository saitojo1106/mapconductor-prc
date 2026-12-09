package com.example.mapconductorprc.uiauto

import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs

const val SCREENSHOT_SCHEMA_VERSION = 1

private const val MAX_SLUG_LENGTH = 48
private val FILE_TIMESTAMP_FORMAT = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss", Locale.US)
private val SLUG_SEPARATOR = Regex("[^a-z0-9]+")
private val SLUG_DASH_RUN = Regex("-{2,}")

enum class RegressionVerdict {
    NEW_BASELINE,
    MATCH,
    CHANGED,
    SIZE_MISMATCH,
}

data class RegressionResult(
    val verdict: RegressionVerdict,
    val changedRatio: Double,
)

data class ScreenshotMetadata(
    val caseId: String,
    val provider: String,
    val capturedAtMillis: Long,
    val deviceModel: String,
    val sdkInt: Int,
    val localeTag: String,
    val densityDpi: Int,
    val widthPx: Int,
    val heightPx: Int,
    val gitRevision: String? = null,
) {
    val stem: String
        get() = screenshotFileStem(caseId, provider, capturedAtMillis)

    val fileName: String
        get() = "$stem.png"

    val metadataFileName: String
        get() = "$stem.json"
}

fun screenshotFileStem(caseId: String, provider: String, capturedAtMillis: Long): String {
    val timestamp = FILE_TIMESTAMP_FORMAT.format(
        Instant.ofEpochMilli(capturedAtMillis).atZone(ZoneOffset.UTC),
    )
    return "${slug(caseId)}-${slug(provider)}-$timestamp"
}

fun slug(value: String, maxLength: Int = MAX_SLUG_LENGTH): String {
    val normalized = value.trim()
        .lowercase(Locale.US)
        .replace(SLUG_SEPARATOR, "-")
        .replace(SLUG_DASH_RUN, "-")
        .trim('-')
        .take(maxLength)
        .trimEnd('-')
    return normalized.ifEmpty { "unnamed" }
}

fun screenshotMetadataJson(
    metadata: ScreenshotMetadata,
    regression: RegressionResult? = null,
): String = buildString {
    append('{')
    append("\"schemaVersion\":").append(SCREENSHOT_SCHEMA_VERSION)
    append(",\"caseId\":\"").append(metadata.caseId.jsonEscaped()).append('"')
    append(",\"provider\":\"").append(metadata.provider.jsonEscaped()).append('"')
    append(",\"capturedAt\":\"").append(Instant.ofEpochMilli(metadata.capturedAtMillis)).append('"')
    append(",\"deviceModel\":\"").append(metadata.deviceModel.jsonEscaped()).append('"')
    append(",\"sdkInt\":").append(metadata.sdkInt)
    append(",\"locale\":\"").append(metadata.localeTag.jsonEscaped()).append('"')
    append(",\"densityDpi\":").append(metadata.densityDpi)
    append(",\"widthPx\":").append(metadata.widthPx)
    append(",\"heightPx\":").append(metadata.heightPx)
    metadata.gitRevision?.let { append(",\"gitRevision\":\"").append(it.jsonEscaped()).append('"') }
    append(",\"file\":\"").append(metadata.fileName).append('"')
    regression?.let {
        append(",\"regression\":{")
        append("\"verdict\":\"").append(it.verdict.name.lowercase(Locale.US)).append('"')
        append(",\"changedRatio\":\"").append(formatRatio(it.changedRatio)).append('"')
        append('}')
    }
    append('}')
}

fun formatRatio(ratio: Double): String = String.format(Locale.US, "%.6f", ratio)

fun compareScreenshotPixels(
    baseline: IntArray,
    current: IntArray,
    channelTolerance: Int = 8,
    maxChangedRatio: Double = 0.002,
): RegressionResult {
    if (baseline.size != current.size) {
        return RegressionResult(RegressionVerdict.SIZE_MISMATCH, 1.0)
    }
    if (baseline.isEmpty()) {
        return RegressionResult(RegressionVerdict.MATCH, 0.0)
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

private fun maxChannelDelta(first: Int, second: Int): Int {
    var delta = abs(((first ushr 16) and 0xFF) - ((second ushr 16) and 0xFF))
    delta = maxOf(delta, abs(((first ushr 8) and 0xFF) - ((second ushr 8) and 0xFF)))
    return maxOf(delta, abs((first and 0xFF) - (second and 0xFF)))
}

private fun String.jsonEscaped(): String = buildString {
    for (char in this@jsonEscaped) {
        when (char) {
            '\\' -> append("\\\\")
            '"' -> append("\\\"")
            '\n' -> append("\\n")
            '\r' -> append("\\r")
            '\t' -> append("\\t")
            else -> if (char < ' ') {
                append(String.format(Locale.US, "\\u%04x", char.code))
            } else {
                append(char)
            }
        }
    }
}
