package com.example.mapconductorprc.bridge

import com.mapconductor.core.features.GeoPoint
import com.mapconductor.core.features.GeoRectBounds
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Dart Native（package:jnigen / dart:ffi）から直接バインディングするための境界ファサード。
 *
 * JNI を越える型は String / Double / Int / Boolean / DoubleArray だけに限定する。
 * Kotlin の data class・inline class・nullable なモデルは境界に出さず、
 * - 座標列は [lat, lon, lat, lon, ...] のフラットな DoubleArray
 * - 構造化データは JSON 文字列
 * として受け渡し、内部で MapConductor の GeoPoint / GeoRectBounds に変換する。
 */
object MapConductorJniFacade {

    const val EARTH_RADIUS_METERS: Double = 6_371_008.8

    // DoubleArray 上の 1 座標あたりの要素数（latitude, longitude）。
    private const val COORDINATE_STRIDE = 2

    private const val MAX_GRID_ROWS = 512
    private const val MAX_GRID_COLUMNS = 512

    private const val NUMBER_PATTERN = "-?\\d+(?:\\.\\d+)?(?:[eE][+-]?\\d+)?"
    private val NUMBER_REGEX = Regex(NUMBER_PATTERN)
    private val LATITUDE_PATTERN = Regex("\"(?:latitude|lat)\"\\s*:\\s*($NUMBER_PATTERN)")
    private val LONGITUDE_PATTERN = Regex("\"(?:longitude|lng|lon)\"\\s*:\\s*($NUMBER_PATTERN)")

    /**
     * JSON 文字列をフラットな座標列へ変換する。
     *
     * 受け付ける形:
     * - `[{"latitude":35.68,"longitude":139.76}, ...]`
     * - `[[35.68,139.76], ...]`
     *
     * 有限でない値や欠損は読み飛ばす。壊れた JSON でも例外を投げず空配列を返す
     * （Dart 側で例外を JNI 越しに扱うより、空 = データなしとして処理する方が安全）。
     */
    @JvmStatic
    fun coordinatesFromJson(json: String): DoubleArray {
        val trimmed = json.trim()
        if (trimmed.isEmpty()) return DoubleArray(0)
        return if (trimmed.startsWith("[[")) {
            coordinatesFromPairs(trimmed)
        } else {
            coordinatesFromObjects(trimmed)
        }
    }

    /** フラットな座標列を `[[lat,lon], ...]` の JSON へ戻す。 */
    @JvmStatic
    fun coordinatesToJson(coordinates: DoubleArray): String {
        val values = sanitizedPairs(coordinates)
        return values.joinToString(prefix = "[", postfix = "]") { (latitude, longitude) ->
            "[${formatDouble(latitude)},${formatDouble(longitude)}]"
        }
    }

    /** 2 点間の距離（メートル）。ハバーサイン公式。非有限値は NaN。 */
    @JvmStatic
    fun distanceMeters(
        fromLatitude: Double,
        fromLongitude: Double,
        toLatitude: Double,
        toLongitude: Double,
    ): Double {
        if (!isFiniteCoordinate(fromLatitude, fromLongitude) ||
            !isFiniteCoordinate(toLatitude, toLongitude)
        ) {
            return Double.NaN
        }
        val deltaLatitude = Math.toRadians(toLatitude - fromLatitude)
        val deltaLongitude = Math.toRadians(toLongitude - fromLongitude)
        val fromLatitudeRadians = Math.toRadians(fromLatitude)
        val toLatitudeRadians = Math.toRadians(toLatitude)
        val sinLatitude = sin(deltaLatitude / 2.0)
        val sinLongitude = sin(deltaLongitude / 2.0)
        val a = sinLatitude * sinLatitude +
            cos(fromLatitudeRadians) * cos(toLatitudeRadians) * sinLongitude * sinLongitude
        return 2.0 * EARTH_RADIUS_METERS * asin(min(1.0, sqrt(a)))
    }

    /** 折れ線の総延長（メートル）。2 点未満なら 0。 */
    @JvmStatic
    fun pathLengthMeters(coordinates: DoubleArray): Double {
        val values = sanitizedPairs(coordinates)
        if (values.size < 2) return 0.0
        var total = 0.0
        for (index in 1 until values.size) {
            val previous = values[index - 1]
            val current = values[index]
            total += distanceMeters(previous.first, previous.second, current.first, current.second)
        }
        return total
    }

    /**
     * 座標列をすべて含む矩形を `[south, west, north, east]` で返す。
     * 有効な座標が 1 つも無ければ空配列。
     */
    @JvmStatic
    fun boundsOf(coordinates: DoubleArray): DoubleArray {
        val values = sanitizedPairs(coordinates)
        if (values.isEmpty()) return DoubleArray(0)
        var south = values[0].first
        var west = values[0].second
        var north = values[0].first
        var east = values[0].second
        for (index in 1 until values.size) {
            val (latitude, longitude) = values[index]
            south = min(south, latitude)
            west = min(west, longitude)
            north = max(north, latitude)
            east = max(east, longitude)
        }
        return doubleArrayOf(south, west, north, east)
    }

    /**
     * 矩形の中心を MapConductor の GeoRectBounds 経由で `[latitude, longitude]` として返す。
     * 有効な座標が無い場合は `[NaN, NaN]`。
     */
    @JvmStatic
    fun boundsCenter(coordinates: DoubleArray): DoubleArray {
        val bounds = boundsOf(coordinates)
        if (bounds.size < 4) return doubleArrayOf(Double.NaN, Double.NaN)
        val rect = GeoRectBounds(
            GeoPoint(bounds[0], bounds[1]),
            GeoPoint(bounds[2], bounds[3]),
        )
        // GeoRectBounds.center は nullable。null を Dart へ渡さず NaN に正規化する。
        val center = rect.center ?: return doubleArrayOf(Double.NaN, Double.NaN)
        return doubleArrayOf(center.latitude, center.longitude)
    }

    /** GeoRectBounds.contains をそのまま JNI 越しに使うための判定。 */
    @JvmStatic
    fun containsPoint(
        south: Double,
        west: Double,
        north: Double,
        east: Double,
        latitude: Double,
        longitude: Double,
    ): Boolean {
        if (!isFiniteCoordinate(south, west) ||
            !isFiniteCoordinate(north, east) ||
            !isFiniteCoordinate(latitude, longitude)
        ) {
            return false
        }
        val rect = GeoRectBounds(GeoPoint(south, west), GeoPoint(north, east))
        return rect.contains(GeoPoint(latitude, longitude))
    }

    /**
     * 矩形を rows × columns の格子に分割した座標列を返す（行優先）。
     * Dart 側で大量マーカーを一括生成する用途。1 未満の指定は 1 に丸める。
     */
    @JvmStatic
    fun gridCoordinates(
        south: Double,
        west: Double,
        north: Double,
        east: Double,
        rows: Int,
        columns: Int,
    ): DoubleArray {
        if (!isFiniteCoordinate(south, west) || !isFiniteCoordinate(north, east)) {
            return DoubleArray(0)
        }
        val rowCount = rows.coerceIn(1, MAX_GRID_ROWS)
        val columnCount = columns.coerceIn(1, MAX_GRID_COLUMNS)
        val minLatitude = min(south, north)
        val maxLatitude = max(south, north)
        val minLongitude = min(west, east)
        val maxLongitude = max(west, east)

        val result = DoubleArray(rowCount * columnCount * COORDINATE_STRIDE)
        var cursor = 0
        for (row in 0 until rowCount) {
            val latitude = interpolate(minLatitude, maxLatitude, row, rowCount)
            for (column in 0 until columnCount) {
                result[cursor++] = latitude
                result[cursor++] = interpolate(minLongitude, maxLongitude, column, columnCount)
            }
        }
        return result
    }

    /**
     * マーカーの `MarkerState` を Dart 側で組み立てるための JSON 配列。
     * 形: `[{"id":"marker-0","title":"...","latitude":..,"longitude":..}, ...]`
     */
    @JvmStatic
    fun markersJson(coordinates: DoubleArray, titlePrefix: String): String {
        val values = sanitizedPairs(coordinates)
        val escapedPrefix = escapeJson(titlePrefix)
        return values.mapIndexed { index, (latitude, longitude) ->
            buildString {
                append('{')
                append("\"id\":\"marker-").append(index).append("\",")
                append("\"title\":\"").append(escapedPrefix).append(' ').append(index).append("\",")
                append("\"latitude\":").append(formatDouble(latitude)).append(',')
                append("\"longitude\":").append(formatDouble(longitude))
                append('}')
            }
        }.joinToString(prefix = "[", postfix = "]")
    }

    /** 件数・bounds・中心・総延長を 1 回の JNI 呼び出しで返すサマリ JSON。 */
    @JvmStatic
    fun summaryJson(coordinates: DoubleArray): String {
        val values = sanitizedPairs(coordinates)
        val bounds = boundsOf(coordinates)
        val center = boundsCenter(coordinates)
        return buildString {
            append('{')
            append("\"count\":").append(values.size).append(',')
            append("\"pathLengthMeters\":").append(formatDouble(pathLengthMeters(coordinates))).append(',')
            if (bounds.size < 4) {
                append("\"bounds\":null,")
                append("\"center\":null")
            } else {
                append("\"bounds\":{")
                append("\"south\":").append(formatDouble(bounds[0])).append(',')
                append("\"west\":").append(formatDouble(bounds[1])).append(',')
                append("\"north\":").append(formatDouble(bounds[2])).append(',')
                append("\"east\":").append(formatDouble(bounds[3]))
                append("},")
                append("\"center\":{")
                append("\"latitude\":").append(formatDouble(center[0])).append(',')
                append("\"longitude\":").append(formatDouble(center[1]))
                append('}')
            }
            append('}')
        }
    }

    private fun coordinatesFromObjects(json: String): DoubleArray {
        val latitudes = LATITUDE_PATTERN.findAll(json).map { it.groupValues[1].toDoubleOrNull() }.toList()
        val longitudes = LONGITUDE_PATTERN.findAll(json).map { it.groupValues[1].toDoubleOrNull() }.toList()
        val size = min(latitudes.size, longitudes.size)
        val result = ArrayList<Double>(size * COORDINATE_STRIDE)
        for (index in 0 until size) {
            val latitude = latitudes[index]
            val longitude = longitudes[index]
            if (latitude != null && longitude != null && isFiniteCoordinate(latitude, longitude)) {
                result.add(latitude)
                result.add(longitude)
            }
        }
        return result.toDoubleArray()
    }

    private fun coordinatesFromPairs(json: String): DoubleArray {
        val numbers = NUMBER_REGEX.findAll(json)
            .mapNotNull { it.value.toDoubleOrNull() }
            .filter { it.isFinite() }
            .toList()
        val result = ArrayList<Double>(numbers.size)
        var index = 0
        while (index + 1 < numbers.size) {
            val latitude = numbers[index]
            val longitude = numbers[index + 1]
            if (isFiniteCoordinate(latitude, longitude)) {
                result.add(latitude)
                result.add(longitude)
            }
            index += COORDINATE_STRIDE
        }
        return result.toDoubleArray()
    }

    // 偶数長だけを有効な (lat, lon) として取り出し、非有限値の組は捨てる。
    private fun sanitizedPairs(coordinates: DoubleArray): List<Pair<Double, Double>> {
        if (coordinates.size < COORDINATE_STRIDE) return emptyList()
        val pairCount = coordinates.size / COORDINATE_STRIDE
        val result = ArrayList<Pair<Double, Double>>(pairCount)
        for (index in 0 until pairCount) {
            val latitude = coordinates[index * COORDINATE_STRIDE]
            val longitude = coordinates[index * COORDINATE_STRIDE + 1]
            if (isFiniteCoordinate(latitude, longitude)) {
                result.add(latitude to longitude)
            }
        }
        return result
    }

    private fun interpolate(minValue: Double, maxValue: Double, index: Int, count: Int): Double =
        if (count <= 1) minValue else minValue + (maxValue - minValue) * index / (count - 1)

    private fun isFiniteCoordinate(latitude: Double, longitude: Double): Boolean =
        latitude.isFinite() &&
            longitude.isFinite() &&
            abs(latitude) <= 90.0 &&
            abs(longitude) <= 180.0

    // Double.toString はロケール非依存で最短表現になるため、JSON へそのまま埋め込める。
    private fun formatDouble(value: Double): String =
        if (value.isFinite()) value.toString() else "null"

    private fun escapeJson(value: String): String = buildString(value.length) {
        for (character in value) {
            when (character) {
                '\\' -> append("\\\\")
                '"' -> append("\\\"")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> if (character < ' ') {
                    append("\\u").append(character.code.toString(16).padStart(4, '0'))
                } else {
                    append(character)
                }
            }
        }
    }
}
