package com.example.ui.camera

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.local.LutProfileEntity
import com.example.data.model.CameraHardwareCapabilities
import com.example.data.model.FocusPeakingColor
import com.example.data.model.HistogramData
import com.example.data.model.ManualCameraSettings
import com.example.data.model.ProParameter
import com.example.data.model.formatShutterSpeed
import com.example.ui.theme.ChalkWhite
import com.example.ui.theme.CinemaAmber
import com.example.ui.theme.CoolTitanium
import com.example.ui.theme.GunmetalSurface
import com.example.ui.theme.HairlineOptical
import com.example.ui.theme.OpticalBlack
import com.example.ui.theme.OpticalCyan
import com.example.ui.theme.TallyCrimson
import kotlin.math.ln
import kotlin.math.pow

@Composable
fun LiveRgbHistogramCard(
    histogram: HistogramData,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier
            .width(126.dp)
            .height(54.dp)
            .testTag("live_rgb_histogram"),
        shape = RoundedCornerShape(10.dp),
        color = OpticalBlack.copy(alpha = 0.72f),
        border = BorderStroke(1.dp, HairlineOptical.copy(alpha = 0.8f))
    ) {
        Box(modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp)) {
            Canvas(modifier = Modifier.matchParentSize()) {
                val w = size.width
                val h = size.height
                fun drawCurve(bins: List<Float>, color: Color, fillAlpha: Float) {
                    if (bins.size < 2) return
                    val path = Path()
                    val strokePath = Path()
                    path.moveTo(0f, h)
                    bins.forEachIndexed { idx, value ->
                        val x = (idx.toFloat() / (bins.size - 1)) * w
                        val y = h - (value.coerceIn(0f, 1f) * (h * 0.88f))
                        if (idx == 0) {
                            path.lineTo(x, y)
                            strokePath.moveTo(x, y)
                        } else {
                            path.lineTo(x, y)
                            strokePath.lineTo(x, y)
                        }
                    }
                    path.lineTo(w, h)
                    path.close()
                    drawPath(path, color.copy(alpha = fillAlpha))
                    drawPath(strokePath, color.copy(alpha = 0.85f), style = Stroke(width = 1.4f))
                }
                drawCurve(histogram.red, Color(0xFFFF5252), 0.22f)
                drawCurve(histogram.green, Color(0xFF4ADE80), 0.20f)
                drawCurve(histogram.blue, Color(0xFF38BDF8), 0.22f)
                drawCurve(histogram.luma, ChalkWhite, 0.14f)
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "RGB",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.sp),
                    color = CoolTitanium
                )
                if (histogram.overexposedPercent >= 3.5f) {
                    Text(
                        text = "CLIP ${histogram.overexposedPercent.toInt()}%",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.sp),
                        color = TallyCrimson
                    )
                }
            }
        }
    }
}

@Composable
fun ProHudDock(
    visible: Boolean,
    selectedParam: ProParameter,
    manualSettings: ManualCameraSettings,
    capabilities: CameraHardwareCapabilities,
    luts: List<LutProfileEntity>,
    activeLutId: Long?,
    lutIntensity: Float,
    shutterAngleHint: String,
    onSelectParam: (ProParameter) -> Unit,
    onShutterChange: (Long) -> Unit,
    onIsoChange: (Int) -> Unit,
    onFocusChange: (Float) -> Unit,
    onWbChange: (Int) -> Unit,
    onResetAuto: (ProParameter) -> Unit,
    onTogglePeaking: () -> Unit,
    onPeakingColor: (FocusPeakingColor) -> Unit,
    onPeakingSensitivity: (Float) -> Unit,
    onToggleZebra: () -> Unit,
    onToggleHistogram: () -> Unit,
    onSelectLut: (Long?) -> Unit,
    onLutIntensityChange: (Float) -> Unit,
    manualControlsDisabledReason: String? = null,
    modifier: Modifier = Modifier
) {
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn() + expandVertically(animationSpec = spring(stiffness = Spring.StiffnessMediumLow)),
        exit = fadeOut() + shrinkVertically(),
        modifier = modifier
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp)
                .testTag("pro_hud_dock"),
            shape = RoundedCornerShape(18.dp),
            color = GunmetalSurface.copy(alpha = 0.88f),
            border = BorderStroke(1.dp, HairlineOptical)
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                // Parameter selector strip
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    ProParameter.entries.forEach { param ->
                        val isSelected = param == selectedParam
                        val valueBadge = when (param) {
                            ProParameter.SHUTTER -> if (manualSettings.isManualShutter) formatShutterSpeed(manualSettings.shutterSpeedNs) else "AUTO"
                            ProParameter.ISO -> if (manualSettings.isManualIso) "${manualSettings.isoValue}" else "AUTO"
                            ProParameter.FOCUS -> if (manualSettings.isManualFocus) "${(manualSettings.focusDistanceNormalized * 100).toInt()}%" else "AF"
                            ProParameter.WB -> if (manualSettings.isManualWb) "${manualSettings.whiteBalanceKelvin}K" else "AWB"
                            ProParameter.PEAKING -> if (manualSettings.focusPeakingEnabled) "ON" else "OFF"
                            ProParameter.LUT -> luts.firstOrNull { it.id == activeLutId }?.name?.take(5) ?: "NONE"
                        }
                        val isManualActive = when (param) {
                            ProParameter.SHUTTER -> manualSettings.isManualShutter
                            ProParameter.ISO -> manualSettings.isManualIso
                            ProParameter.FOCUS -> manualSettings.isManualFocus
                            ProParameter.WB -> manualSettings.isManualWb
                            ProParameter.PEAKING -> manualSettings.focusPeakingEnabled
                            ProParameter.LUT -> activeLutId != null
                        }

                        Column(
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .semantics(mergeDescendants = true) {}
                                .clip(RoundedCornerShape(10.dp))
                                .background(
                                    if (isSelected) CinemaAmber.copy(alpha = 0.18f)
                                    else OpticalBlack.copy(alpha = 0.45f)
                                )
                                .border(
                                    width = 1.dp,
                                    color = if (isSelected) CinemaAmber else HairlineOptical.copy(alpha = 0.6f),
                                    shape = RoundedCornerShape(10.dp)
                                )
                                .clickable { onSelectParam(param) }
                                .padding(horizontal = 7.dp, vertical = 6.dp)
                                .testTag("pro_param_${param.shortLabel.lowercase()}"),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = param.shortLabel,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (isSelected) CinemaAmber else CoolTitanium
                            )
                            Text(
                                text = valueBadge,
                                style = MaterialTheme.typography.labelMedium,
                                color = if (isManualActive) ChalkWhite else CoolTitanium
                            )
                        }
                    }
                }

                Text(
                    text = "Peaking, zebra & histogram pause during recording for full video quality",
                    style = MaterialTheme.typography.labelSmall,
                    color = CoolTitanium
                )

                // Active control dial / selector body
                when (selectedParam) {
                    ProParameter.SHUTTER -> {
                        val minNs = capabilities.shutterNsRange.first.coerceAtLeast(125_000L)
                        val maxNs = capabilities.shutterNsRange.last.coerceAtMost(1_000_000_000L)
                        val logMin = ln(minNs.toDouble())
                        val logMax = ln(maxNs.toDouble())
                        val normalized = ((ln(manualSettings.shutterSpeedNs.coerceIn(minNs, maxNs).toDouble()) - logMin) /
                            (logMax - logMin).coerceAtLeast(0.01)).toFloat().coerceIn(0f, 1f)

                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            if (manualControlsDisabledReason != null) {
                                Text(
                                    text = manualControlsDisabledReason,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = CinemaAmber,
                                    modifier = Modifier.testTag("manual_controls_disabled_reason")
                                )
                            }
                            ProDialRow(
                                title = "SHUTTER SPEED",
                                readout = if (manualSettings.isManualShutter) formatShutterSpeed(manualSettings.shutterSpeedNs) else "AUTO",
                                hint = "180° rule: $shutterAngleHint",
                                value = normalized,
                                onValueChange = { frac ->
                                    val ns = Math.exp(logMin + frac * (logMax - logMin)).toLong()
                                    onShutterChange(ns)
                                },
                                onAutoClick = { onResetAuto(ProParameter.SHUTTER) },
                                enabled = manualControlsDisabledReason == null
                            )
                        }
                    }

                    ProParameter.ISO -> {
                        val minIso = capabilities.isoRange.first.toFloat()
                        val maxIso = capabilities.isoRange.last.toFloat()
                        val normalized = ((manualSettings.isoValue - minIso) / (maxIso - minIso).coerceAtLeast(1f))
                            .coerceIn(0f, 1f)
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            if (manualControlsDisabledReason != null) {
                                Text(
                                    text = manualControlsDisabledReason,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = CinemaAmber,
                                    modifier = Modifier.testTag("manual_controls_disabled_reason")
                                )
                            }
                            ProDialRow(
                                title = "ISO SENSITIVITY",
                                readout = if (manualSettings.isManualIso) "ISO ${manualSettings.isoValue}" else "AUTO",
                                hint = "Range ${capabilities.isoRange.first}–${capabilities.isoRange.last}",
                                value = normalized,
                                onValueChange = { frac ->
                                    val iso = (minIso + frac * (maxIso - minIso)).toInt()
                                    val snapped = ((iso + 25) / 50) * 50
                                    onIsoChange(snapped.coerceIn(capabilities.isoRange.first, capabilities.isoRange.last))
                                },
                                onAutoClick = { onResetAuto(ProParameter.ISO) },
                                enabled = manualControlsDisabledReason == null
                            )
                        }
                    }

                    ProParameter.FOCUS -> {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            if (manualControlsDisabledReason != null) {
                                Text(
                                    text = manualControlsDisabledReason,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = CinemaAmber,
                                    modifier = Modifier.testTag("manual_controls_disabled_reason")
                                )
                            }
                            ProDialRow(
                                title = "MANUAL FOCUS",
                                readout = if (manualSettings.isManualFocus) {
                                    when {
                                        manualSettings.focusDistanceNormalized < 0.08f -> "∞ INF"
                                        manualSettings.focusDistanceNormalized > 0.90f -> "MACRO"
                                        else -> String.format(java.util.Locale.US, "%.2f D", manualSettings.focusDistanceNormalized * capabilities.minFocusDistance)
                                    }
                                } else "CONTINUOUS AF",
                                hint = if (manualSettings.focusPeakingEnabled) "Peaking Active" else "Tip: Enable PEAK",
                                value = manualSettings.focusDistanceNormalized,
                                onValueChange = onFocusChange,
                                onAutoClick = { onResetAuto(ProParameter.FOCUS) },
                                enabled = manualControlsDisabledReason == null
                            )
                        }
                    }

                    ProParameter.WB -> {
                        val norm = ((manualSettings.whiteBalanceKelvin - 2600f) / 6400f).coerceIn(0f, 1f)
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            if (manualControlsDisabledReason != null) {
                                Text(
                                    text = manualControlsDisabledReason,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = CinemaAmber,
                                    modifier = Modifier.testTag("manual_controls_disabled_reason")
                                )
                            }
                            ProDialRow(
                                title = "WHITE BALANCE",
                                readout = if (manualSettings.isManualWb) "${manualSettings.whiteBalanceKelvin}K" else "AUTO WB",
                                hint = "2600K Tungsten to 9000K Shade",
                                value = norm,
                                onValueChange = { frac ->
                                    val k = (2600 + (frac * 6400)).toInt()
                                    onWbChange((k / 100) * 100)
                                },
                                onAutoClick = { onResetAuto(ProParameter.WB) },
                                enabled = manualControlsDisabledReason == null
                            )
                        }
                    }

                    ProParameter.PEAKING -> {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    ToggleChip(
                                        label = "PEAKING",
                                        active = manualSettings.focusPeakingEnabled,
                                        accent = OpticalCyan,
                                        onClick = onTogglePeaking,
                                        tag = "toggle_focus_peaking"
                                    )
                                    ToggleChip(
                                        label = "ZEBRA 95%",
                                        active = manualSettings.zebraEnabled,
                                        accent = TallyCrimson,
                                        onClick = onToggleZebra,
                                        tag = "toggle_zebra"
                                    )
                                    ToggleChip(
                                        label = "HIST",
                                        active = manualSettings.histogramEnabled,
                                        accent = CinemaAmber,
                                        onClick = onToggleHistogram,
                                        tag = "toggle_histogram"
                                    )
                                }
                                Row(
                                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    FocusPeakingColor.entries.forEach { swatch ->
                                        Box(
                                            modifier = Modifier
                                                .size(48.dp)
                                                .semantics { contentDescription = "Focus peaking color ${swatch.name}" }
                                                .clickable { onPeakingColor(swatch) }
                                                .testTag("peaking_color_${swatch.name.lowercase()}"),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(22.dp)
                                                    .clip(CircleShape)
                                                    .background(swatch.color)
                                                    .border(
                                                        width = if (manualSettings.focusPeakingColor == swatch) 2.5.dp else 1.dp,
                                                        color = if (manualSettings.focusPeakingColor == swatch) ChalkWhite else HairlineOptical,
                                                        shape = CircleShape
                                                    )
                                            )
                                        }
                                    }
                                }
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = "EDGE SENS",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = CoolTitanium
                                )
                                Slider(
                                    value = manualSettings.focusPeakingSensitivity,
                                    onValueChange = onPeakingSensitivity,
                                    valueRange = 0.2f..0.95f,
                                    modifier = Modifier.weight(1f),
                                    colors = SliderDefaults.colors(
                                        thumbColor = OpticalCyan,
                                        activeTrackColor = OpticalCyan
                                    )
                                )
                                Text(
                                    text = "${(manualSettings.focusPeakingSensitivity * 100).toInt()}%",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = ChalkWhite
                                )
                            }
                        }
                    }

                    ProParameter.LUT -> {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                LutMiniChip(
                                    name = "OFF",
                                    selected = activeLutId == null,
                                    onClick = { onSelectLut(null) }
                                )
                                luts.forEach { lut ->
                                    LutMiniChip(
                                        name = lut.name,
                                        selected = activeLutId == lut.id,
                                        onClick = { onSelectLut(lut.id) }
                                    )
                                }
                            }
                            if (activeLutId != null) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        text = "STRENGTH",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = CoolTitanium
                                    )
                                    Slider(
                                        value = lutIntensity,
                                        onValueChange = onLutIntensityChange,
                                        modifier = Modifier.weight(1f),
                                        colors = SliderDefaults.colors(
                                            thumbColor = CinemaAmber,
                                            activeTrackColor = CinemaAmber
                                        )
                                    )
                                    Text(
                                        text = "${(lutIntensity * 100).toInt()}%",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = CinemaAmber
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ProDialRow(
    title: String,
    readout: String,
    hint: String,
    value: Float,
    onValueChange: (Float) -> Unit,
    onAutoClick: () -> Unit,
    enabled: Boolean = true
) {
    val labelColor = if (enabled) CoolTitanium else CoolTitanium.copy(alpha = 0.45f)
    val readoutColor = if (enabled) CinemaAmber else CinemaAmber.copy(alpha = 0.45f)
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(text = title, style = MaterialTheme.typography.labelSmall, color = labelColor)
                Text(
                    text = readout,
                    style = MaterialTheme.typography.labelLarge,
                    color = readoutColor
                )
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(text = hint, style = MaterialTheme.typography.labelSmall, color = labelColor)
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = OpticalBlack.copy(alpha = 0.7f),
                    border = BorderStroke(1.dp, HairlineOptical),
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .clickable(enabled = enabled) { onAutoClick() }
                ) {
                    Text(
                        text = "AUTO",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (enabled) ChalkWhite else CoolTitanium.copy(alpha = 0.5f),
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                    )
                }
            }
        }
        // Optical tick marks behind slider
        Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(14.dp)
                    .padding(horizontal = 10.dp)
            ) {
                val tickCount = 29
                for (i in 0..tickCount) {
                    val x = (i.toFloat() / tickCount) * size.width
                    val major = i % 7 == 0
                    drawLine(
                        color = if (major) CoolTitanium.copy(alpha = 0.65f) else HairlineOptical,
                        start = Offset(x, if (major) 0f else 4f),
                        end = Offset(x, size.height),
                        strokeWidth = if (major) 2f else 1f
                    )
                }
            }
            Slider(
                value = value,
                onValueChange = onValueChange,
                modifier = Modifier.fillMaxWidth(),
                enabled = enabled,
                colors = SliderDefaults.colors(
                    thumbColor = CinemaAmber,
                    activeTrackColor = CinemaAmber,
                    inactiveTrackColor = HairlineOptical.copy(alpha = 0.4f)
                )
            )
        }
    }
}

@Composable
private fun ToggleChip(
    label: String,
    active: Boolean,
    accent: Color,
    onClick: () -> Unit,
    tag: String
) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = if (active) accent.copy(alpha = 0.2f) else OpticalBlack.copy(alpha = 0.6f),
        border = BorderStroke(1.dp, if (active) accent else HairlineOptical),
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .semantics(mergeDescendants = true) {}
            .clickable(onClick = onClick)
            .testTag(tag)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = if (active) accent else CoolTitanium,
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 7.dp)
        )
    }
}

@Composable
private fun LutMiniChip(
    name: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = if (selected) CinemaAmber.copy(alpha = 0.22f) else OpticalBlack.copy(alpha = 0.6f),
        border = BorderStroke(1.dp, if (selected) CinemaAmber else HairlineOptical),
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .semantics(mergeDescendants = true) {}
            .clickable(onClick = onClick)
    ) {
        Text(
            text = name,
            style = MaterialTheme.typography.labelMedium.copy(
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
            ),
            color = if (selected) CinemaAmber else ChalkWhite,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
        )
    }
}
