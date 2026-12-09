package com.example.mapconductorprc.demos

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonColors
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mapconductor.compose.MapViewScope
import com.mapconductor.compose.circle.Circle
import com.mapconductor.compose.marker.Marker
import com.mapconductor.core.circle.CircleState
import com.mapconductor.core.features.GeoPoint
import com.mapconductor.core.map.MapCameraPosition
import com.mapconductor.core.marker.ColorDefaultIcon
import com.mapconductor.core.marker.MarkerState
import com.mapconductor.maplibre.MapLibreDesign
import com.mapconductor.maplibre.MapLibreMapView
import com.mapconductor.maplibre.rememberMapLibreMapViewState
import com.mapconductor.openmobilemaps.OpenMobileMapsDesign
import com.mapconductor.openmobilemaps.OpenMobileMapsMapView
import com.mapconductor.openmobilemaps.rememberOpenMobileMapsMapViewState
import java.util.Locale

private val COMPARISON_CAMERA = MapCameraPosition(
    position = GeoPoint(35.6812, 139.7671),
    zoom = 13.0,
)

private val PREVIEW_CIRCLE_COLOR = Color(0xFFFF6F00)
private val PREVIEW_MARKER_COLOR = Color(0xFF1565C0)
private val WIN_COLOR = Color(0xFF2E7D32)
private val SUPPORTED_COLOR = Color(0xFF2E7D32)
private val APPROXIMATED_COLOR = Color(0xFFEF6C00)
private val UNSUPPORTED_COLOR = Color(0xFFC62828)
private val UNDECLARED_COLOR = Color(0xFF757575)

private val MAP_PREVIEW_HEIGHT = 250.dp

@Composable
private fun providerButtonColors(selected: Boolean): ButtonColors =
    if (selected) {
        ButtonDefaults.buttonColors()
    } else {
        ButtonDefaults.buttonColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }

@Composable
private fun ProviderSwitch(
    selected: MapProvider,
    onSelect: (MapProvider) -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier
            .statusBarsPadding()
            .padding(8.dp),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.93f),
        tonalElevation = 2.dp,
        shadowElevation = 4.dp,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = "Provider Comparison / 実測値",
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.Bold,
            )
            Row(
                modifier = Modifier.padding(top = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                MapProvider.entries.forEach { provider ->
                    Button(
                        onClick = { onSelect(provider) },
                        colors = providerButtonColors(provider == selected),
                    ) {
                        Text(provider.shortLabel, fontSize = 12.sp)
                    }
                }
            }
            Text(
                text = "プレビュー: ${selected.label}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
    }
}

@Composable
private fun MetricCell(
    value: String,
    selected: Boolean,
    winner: Boolean,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .padding(start = 6.dp)
            .background(
                color = if (selected) {
                    MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
                } else {
                    Color.Transparent
                },
                shape = RoundedCornerShape(8.dp),
            )
            .padding(horizontal = 6.dp, vertical = 4.dp),
        horizontalAlignment = Alignment.End,
    ) {
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.SemiBold,
            color = if (winner) WIN_COLOR else MaterialTheme.colorScheme.onSurface,
        )
        if (winner) {
            Text(
                text = "小さい",
                style = MaterialTheme.typography.labelSmall,
                color = WIN_COLOR,
                fontSize = 9.sp,
            )
        }
    }
}

@Composable
private fun MetricRow(
    label: String,
    maplibreValue: String,
    openMobileMapsValue: String,
    selected: MapProvider,
    maplibreWins: Boolean,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            modifier = Modifier.weight(1.2f),
            style = MaterialTheme.typography.bodySmall,
        )
        MetricCell(
            value = maplibreValue,
            selected = selected == MapProvider.MAPLIBRE,
            winner = maplibreWins,
            modifier = Modifier.weight(1f),
        )
        MetricCell(
            value = openMobileMapsValue,
            selected = selected == MapProvider.OPEN_MOBILE_MAPS,
            winner = !maplibreWins,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun SummaryCard(selected: MapProvider) {
    val maplibre = footprintFor(MapProvider.MAPLIBRE)
    val openMobileMaps = footprintFor(MapProvider.OPEN_MOBILE_MAPS)
    val arm64 = abiFootprintFor("arm64-v8a")

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(14.dp)) {
            Text(
                text = "実測サマリー",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = "MapConductor 1.3.1 / Gradle キャッシュの AAR と jni/*.so を byte 単位で計測",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 2.dp),
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 10.dp),
            ) {
                Text(
                    text = "指標",
                    modifier = Modifier.weight(1.2f),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = "MapLibre",
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = "OMM",
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))

            MetricRow(
                label = "AAR/JAR 合計",
                maplibreValue = formatComparisonBytes(maplibre.artifactBytes),
                openMobileMapsValue = formatComparisonBytes(openMobileMaps.artifactBytes),
                selected = selected,
                maplibreWins = maplibre.artifactBytes <= openMobileMaps.artifactBytes,
            )
            MetricRow(
                label = "ネイティブ .so 合計（4 ABI）",
                maplibreValue = formatComparisonBytes(maplibre.nativeBytes),
                openMobileMapsValue = formatComparisonBytes(openMobileMaps.nativeBytes),
                selected = selected,
                maplibreWins = maplibre.nativeBytes <= openMobileMaps.nativeBytes,
            )
            MetricRow(
                label = "SDK の classes.jar",
                maplibreValue = formatComparisonBytes(maplibre.sdkClassesJarBytes),
                openMobileMapsValue = formatComparisonBytes(openMobileMaps.sdkClassesJarBytes),
                selected = selected,
                maplibreWins = maplibre.sdkClassesJarBytes <= openMobileMaps.sdkClassesJarBytes,
            )
            MetricRow(
                label = "arm64-v8a の .so",
                maplibreValue = formatComparisonBytes(arm64.bytesFor(MapProvider.MAPLIBRE)),
                openMobileMapsValue = formatComparisonBytes(arm64.bytesFor(MapProvider.OPEN_MOBILE_MAPS)),
                selected = selected,
                maplibreWins = arm64.bytesFor(MapProvider.MAPLIBRE) <=
                    arm64.bytesFor(MapProvider.OPEN_MOBILE_MAPS),
            )

            Text(
                text = "差分: AAR +${formatComparisonBytes(maplibre.artifactBytes - openMobileMaps.artifactBytes)} / " +
                    ".so +${formatComparisonBytes(nativeSizeDeltaBytes())}（MapLibre が大）",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
    }
}

@Composable
private fun AbiRow(abi: AbiFootprint) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = abi.abi,
            modifier = Modifier.weight(1.2f),
            style = MaterialTheme.typography.bodySmall,
        )
        Text(
            text = formatComparisonBytes(abi.bytesFor(MapProvider.MAPLIBRE)),
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
            text = formatComparisonBytes(abi.bytesFor(MapProvider.OPEN_MOBILE_MAPS)),
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
            text = "−${String.format(Locale.US, "%.1f", abi.savingsPercent())}%",
            modifier = Modifier.weight(0.8f),
            style = MaterialTheme.typography.labelSmall,
            color = WIN_COLOR,
        )
    }
}

@Composable
private fun AbiCard() {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(14.dp)) {
            Text(
                text = "ABI 別ネイティブ .so",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = "OMM は libmapscore.so + libc++_shared.so の合計。% は MapLibre 比の削減率。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 2.dp),
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp),
            ) {
                Text(
                    text = "ABI",
                    modifier = Modifier.weight(1.2f),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = "MapLibre",
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = "OMM",
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = "削減",
                    modifier = Modifier.weight(0.8f),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
            abiFootprints.forEach { AbiRow(it) }
        }
    }
}

private fun statusColor(status: CapabilityStatus): Color = when (status) {
    CapabilityStatus.SUPPORTED -> SUPPORTED_COLOR
    CapabilityStatus.APPROXIMATED -> APPROXIMATED_COLOR
    CapabilityStatus.UNSUPPORTED -> UNSUPPORTED_COLOR
    CapabilityStatus.UNDECLARED -> UNDECLARED_COLOR
}

@Composable
private fun CapabilityBadge(status: CapabilityStatus, selected: Boolean) {
    val color = statusColor(status)
    Surface(
        shape = RoundedCornerShape(6.dp),
        color = if (selected) color.copy(alpha = 0.16f) else MaterialTheme.colorScheme.surfaceVariant,
        border = if (selected) BorderStroke(1.dp, color) else null,
    ) {
        Text(
            text = "${status.symbol} ${status.label}",
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
            style = MaterialTheme.typography.labelSmall,
            fontSize = 10.sp,
            color = if (selected) color else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun CapabilityCard(selected: MapProvider) {
    var differencesOnly by remember { mutableStateOf(false) }
    val rows = capabilityRows(differencesOnly)

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(14.dp)) {
            Text(
                text = "Capability 宣言（17 件）",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = "MapLibre: ${declaredCapabilityCount(MapProvider.MAPLIBRE)} / 17 宣言 ・ " +
                    "OMM: ${declaredCapabilityCount(MapProvider.OPEN_MOBILE_MAPS)} / 17 宣言",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 2.dp),
            )

            Row(
                modifier = Modifier.padding(top = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                FilterChip(
                    selected = !differencesOnly,
                    onClick = { differencesOnly = false },
                    label = { Text("全 17 件", fontSize = 11.sp) },
                )
                FilterChip(
                    selected = differencesOnly,
                    onClick = { differencesOnly = true },
                    label = { Text("差分のみ", fontSize = 11.sp) },
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp),
            ) {
                Text(
                    text = "Capability",
                    modifier = Modifier.weight(1.4f),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = "MapLibre",
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = "OMM",
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))

            rows.forEach { row ->
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 3.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = row.capability,
                            modifier = Modifier.weight(1.4f),
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Box(
                            modifier = Modifier.weight(1f),
                            contentAlignment = Alignment.CenterStart,
                        ) {
                            CapabilityBadge(
                                status = row.maplibre,
                                selected = selected == MapProvider.MAPLIBRE,
                            )
                        }
                        Box(
                            modifier = Modifier.weight(1f),
                            contentAlignment = Alignment.CenterStart,
                        ) {
                            CapabilityBadge(
                                status = row.openMobileMaps,
                                selected = selected == MapProvider.OPEN_MOBILE_MAPS,
                            )
                        }
                    }
                    if (row.maplibre != row.openMobileMaps) {
                        Text(
                            text = row.note,
                            style = MaterialTheme.typography.bodySmall,
                            fontSize = 10.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 2.dp),
                        )
                    }
                }
            }

            Text(
                text = "「未宣言」はプロバイダが declare していないだけで、未対応を意味しません。",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 6.dp),
            )
        }
    }
}

@Composable
private fun BulletLine(text: String) {
    Row(modifier = Modifier.padding(vertical = 2.dp)) {
        Text(
            text = "・",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.primary,
        )
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun ApiBehaviorCard() {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(14.dp)) {
            Text(
                text = "API 挙動差",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
            BulletLine("Capability 宣言: MapLibre 0 / 17、OMM 8 / 17。MapLibre は capabilityStatus が全件 Unknown。")
            BulletLine("斜め視点: MapLibre はネイティブ pitch、OMM は 2D カメラの疑似チルト（Approximated）。")
            BulletLine("ジェスチャー: MapLibre は UiSettings で個別切替、OMM はタッチハンドラ全体のみ。")
            BulletLine("スタイル入力: MapLibreDesign は styleJsonURL、OpenMobileMapsDesign は tileUrlTemplate。")
        }
    }
}

@Composable
private fun ProfileLine(label: String, value: String) {
    Row(modifier = Modifier.padding(vertical = 2.dp)) {
        Text(
            text = label,
            modifier = Modifier.width(72.dp),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = value,
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

@Composable
private fun ProviderProfilePanel(profile: ProviderProfile, selected: Boolean) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 6.dp),
        shape = RoundedCornerShape(10.dp),
        color = if (selected) {
            MaterialTheme.colorScheme.primary.copy(alpha = 0.08f)
        } else {
            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
        },
        border = if (selected) {
            BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f))
        } else {
            null
        },
    ) {
        Column(modifier = Modifier.padding(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = profile.provider.label,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                )
                if (selected) {
                    Text(
                        text = "選択中",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(start = 6.dp),
                    )
                }
            }
            ProfileLine("SDK", "${profile.sdkVersion} / ${profile.license}")
            ProfileLine("エンジン", profile.engine)
            ProfileLine("スタイル", profile.styleInput)
            ProfileLine("ネイティブ", profile.nativeLibraryNames.joinToString(", "))
            ProfileLine("強み", profile.strength)
            ProfileLine("弱み", profile.weakness)
        }
    }
}

@Composable
private fun ProfileCard(selected: MapProvider) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(14.dp)) {
            Text(
                text = "プロバイダ特性",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
            ProviderProfilePanel(
                profile = profileFor(MapProvider.MAPLIBRE),
                selected = selected == MapProvider.MAPLIBRE,
            )
            ProviderProfilePanel(
                profile = profileFor(MapProvider.OPEN_MOBILE_MAPS),
                selected = selected == MapProvider.OPEN_MOBILE_MAPS,
            )
        }
    }
}

@Composable
private fun UseCaseCard() {
    var useCase by remember { mutableStateOf(ComparisonUseCase.LIGHTWEIGHT_APK) }
    val recommendation = recommendationFor(useCase)

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(14.dp)) {
            Text(
                text = "選定フローチャート",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = "用途を選ぶと、実測値と API 差から推奨プロバイダを表示",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 2.dp),
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(top = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                ComparisonUseCase.entries.forEach { candidate ->
                    FilterChip(
                        selected = candidate == useCase,
                        onClick = { useCase = candidate },
                        label = { Text(candidate.label, fontSize = 11.sp) },
                    )
                }
            }

            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp),
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.primaryContainer,
            ) {
                Column(modifier = Modifier.padding(10.dp)) {
                    Text(
                        text = "推奨: ${recommendation.provider.label}",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                    Text(
                        text = recommendation.reason,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                    Text(
                        text = "注意: ${recommendation.caveat}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }

            Text(
                text = "早見表: APK 軽量化 → OMM / 3D → MapLibre / Style JSON → MapLibre / " +
                    "Capability → OMM / オフライン → MapLibre",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
    }
}

@Composable
private fun MeasurementNoteCard() {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(14.dp)) {
            Text(
                text = "計測メモ",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = "AAR/JAR は Gradle キャッシュ上の zip サイズ、.so は AAR 内 jni/*.so の uncompressed size。" +
                    " prefab 配下の静的ライブラリは APK に同梱されないため集計から除外。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp),
            )
            Text(
                text = "測定点: for-maplibre 1.3.1 / MapLibre 13.4.1、for-openmobilemaps 1.3.1 / mapscore 4.0.0。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
    }
}

@Composable
fun ProviderComparisonScreen(modifier: Modifier = Modifier) {
    var provider by remember { mutableStateOf(MapProvider.MAPLIBRE) }

    val mapLibreState = rememberMapLibreMapViewState(
        cameraPosition = COMPARISON_CAMERA,
        mapDesign = MapLibreDesign.OsmBrightJa,
    )
    val openMobileMapsState = rememberOpenMobileMapsMapViewState(
        cameraPosition = COMPARISON_CAMERA,
        mapDesign = OpenMobileMapsDesign.OpenStreetMapJapan,
    )

    val markerState = remember {
        MarkerState(
            position = COMPARISON_CAMERA.position,
            icon = ColorDefaultIcon(
                fillColor = PREVIEW_MARKER_COLOR,
                strokeColor = Color.White,
                strokeWidth = 2.dp,
            ),
        )
    }
    val circleState = remember {
        CircleState(
            center = COMPARISON_CAMERA.position,
            radiusMeters = 800.0,
            fillColor = PREVIEW_CIRCLE_COLOR.copy(alpha = 0.2f),
            strokeColor = PREVIEW_CIRCLE_COLOR,
            strokeWidth = 2.dp,
        )
    }

    val mapContent: @Composable MapViewScope.() -> Unit = {
        Circle(circleState)
        Marker(markerState)
    }

    LaunchedEffect(provider) {
        if (provider == MapProvider.OPEN_MOBILE_MAPS) {
            openMobileMapsState.moveCameraTo(mapLibreState.cameraPosition)
        } else {
            mapLibreState.moveCameraTo(openMobileMapsState.cameraPosition)
        }
    }

    Column(modifier = modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(MAP_PREVIEW_HEIGHT),
        ) {
            if (provider == MapProvider.OPEN_MOBILE_MAPS) {
                OpenMobileMapsMapView(
                    modifier = Modifier.fillMaxSize(),
                    state = openMobileMapsState,
                    content = mapContent,
                )
            } else {
                MapLibreMapView(
                    modifier = Modifier.fillMaxSize(),
                    state = mapLibreState,
                    content = mapContent,
                )
            }

            ProviderSwitch(
                selected = provider,
                onSelect = { provider = it },
                modifier = Modifier.align(Alignment.TopCenter),
            )
        }

        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .navigationBarsPadding(),
            contentPadding = PaddingValues(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item { SummaryCard(provider) }
            item { AbiCard() }
            item { CapabilityCard(provider) }
            item { ApiBehaviorCard() }
            item { ProfileCard(provider) }
            item { UseCaseCard() }
            item { MeasurementNoteCard() }
        }
    }
}
