package com.example.ui.camera

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.data.model.CameraHardwareCapabilities
import com.example.data.model.FocusPeakingColor
import com.example.data.model.HdrProfile
import com.example.data.model.PeakingOverlayData
import com.example.data.model.ReelPreset
import com.example.data.model.ReelPresets
import com.example.data.model.SafeZoneType
import com.example.data.model.formatShutterSpeed
import com.example.ui.theme.ChalkWhite
import com.example.ui.theme.CinemaAmber
import com.example.ui.theme.CoolTitanium
import com.example.ui.theme.DarkroomSlate
import com.example.ui.theme.GunmetalSurface
import com.example.ui.theme.HairlineOptical
import com.example.ui.theme.OpticalBlack
import com.example.ui.theme.OpticalCyan
import com.example.ui.theme.SafeGreen
import com.example.ui.theme.TallyCrimson
import kotlin.math.abs

@Composable
fun ViewfinderOpticalOverlays(
    showGrid: Boolean,
    showHorizon: Boolean,
    rollDegrees: Float,
    safeZone: SafeZoneType,
    peakingEnabled: Boolean,
    peakingColor: FocusPeakingColor,
    zebraEnabled: Boolean,
    peakingData: PeakingOverlayData,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier.fillMaxSize()) {
        val w = size.width
        val h = size.height

        // 1. Focus Peaking Sobel Edge Highlights
        if (peakingEnabled && peakingData.edgePoints.size >= 2) {
            val pts = peakingData.edgePoints
            val color = peakingColor.color.copy(alpha = 0.85f)
            var i = 0
            while (i < pts.size - 1) {
                val px = pts[i] * w
                val py = pts[i + 1] * h
                drawCircle(color = color, radius = 3.2f, center = Offset(px, py))
                i += 2
            }
        }

        // 2. Overexposure Zebra Stripes (>95% luma)
        if (zebraEnabled && peakingData.zebraBlocks.size >= 2) {
            val z = peakingData.zebraBlocks
            var i = 0
            while (i < z.size - 1) {
                val zx = z[i] * w
                val zy = z[i + 1] * h
                drawLine(
                    color = TallyCrimson.copy(alpha = 0.72f),
                    start = Offset(zx - 8f, zy + 8f),
                    end = Offset(zx + 8f, zy - 8f),
                    strokeWidth = 2.4f
                )
                i += 2
            }
        }

        // 3. Rule-of-Thirds Framing Grid
        if (showGrid) {
            val gridColor = ChalkWhite.copy(alpha = 0.22f)
            drawLine(gridColor, Offset(w / 3f, 0f), Offset(w / 3f, h), strokeWidth = 1f)
            drawLine(gridColor, Offset(w * 2f / 3f, 0f), Offset(w * 2f / 3f, h), strokeWidth = 1f)
            drawLine(gridColor, Offset(0f, h / 3f), Offset(w, h / 3f), strokeWidth = 1f)
            drawLine(gridColor, Offset(0f, h * 2f / 3f), Offset(w, h * 2f / 3f), strokeWidth = 1f)
        }

        // 4. Social Vertical Safe-Zone / Cinema Crop Guides
        val dash = PathEffect.dashPathEffect(floatArrayOf(14f, 10f), 0f)
        when (safeZone) {
            SafeZoneType.REELS_TIKTOK -> {
                // Safe frame inside Reels/TikTok right buttons + bottom caption zone
                drawRect(
                    color = CinemaAmber.copy(alpha = 0.55f),
                    topLeft = Offset(w * 0.05f, h * 0.13f),
                    size = Size(w * 0.78f, h * 0.65f),
                    style = Stroke(width = 1.8f, pathEffect = dash)
                )
            }
            SafeZoneType.YOUTUBE_SHORTS -> {
                drawRect(
                    color = OpticalCyan.copy(alpha = 0.55f),
                    topLeft = Offset(w * 0.06f, h * 0.11f),
                    size = Size(w * 0.80f, h * 0.68f),
                    style = Stroke(width = 1.8f, pathEffect = dash)
                )
            }
            SafeZoneType.CINEMA_239 -> {
                // Subtle anamorphic 2.39:1 letterbox guide bars
                val barH = h * 0.16f
                drawRect(OpticalBlack.copy(alpha = 0.45f), Offset.Zero, Size(w, barH))
                drawRect(OpticalBlack.copy(alpha = 0.45f), Offset(0f, h - barH), Size(w, barH))
                drawLine(CinemaAmber.copy(alpha = 0.5f), Offset(0f, barH), Offset(w, barH), strokeWidth = 1.5f)
                drawLine(CinemaAmber.copy(alpha = 0.5f), Offset(0f, h - barH), Offset(w, h - barH), strokeWidth = 1.5f)
            }
            SafeZoneType.NONE -> Unit
        }

        // 5. Google Camera-style Horizon Leveler
        if (showHorizon) {
            val isLevel = abs(rollDegrees) <= 1.8f
            val levelColor = if (isLevel) SafeGreen else ChalkWhite.copy(alpha = 0.68f)
            val cx = w / 2f
            val cy = h / 2f

            // Fixed center reference ticks
            drawLine(ChalkWhite.copy(alpha = 0.4f), Offset(cx - 56f, cy), Offset(cx - 34f, cy), strokeWidth = 2f)
            drawLine(ChalkWhite.copy(alpha = 0.4f), Offset(cx + 34f, cy), Offset(cx + 56f, cy), strokeWidth = 2f)

            rotate(degrees = -rollDegrees, pivot = Offset(cx, cy)) {
                drawLine(
                    color = levelColor,
                    start = Offset(cx - 28f, cy),
                    end = Offset(cx + 28f, cy),
                    strokeWidth = if (isLevel) 3.5f else 2.2f
                )
            }
        }
    }
}

internal fun hdrUnavailableReason(is10Bit: Boolean, supports10BitHdr: Boolean): String? =
    if (is10Bit && !supports10BitHdr) {
        "10-bit HDR unavailable on this device (records SDR)"
    } else {
        null
    }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReelPresetsAndHdrSheet(
    activePreset: ReelPreset,
    activeHdr: HdrProfile,
    activeSafeZone: SafeZoneType,
    capabilities: CameraHardwareCapabilities,
    highResPhotoEnabled: Boolean = false,
    onToggleHighResPhoto: () -> Unit = {},
    onSelectPreset: (ReelPreset) -> Unit,
    onSelectHdr: (HdrProfile) -> Unit,
    onSelectSafeZone: (SafeZoneType) -> Unit,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = DarkroomSlate
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text("Reel Presets & HDR Profiles", style = MaterialTheme.typography.headlineSmall, color = ChalkWhite)

            // Hardware capability banner (Honor 400 / device Camera2 probe)
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = OpticalBlack,
                border = BorderStroke(1.dp, HairlineOptical),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "${capabilities.deviceModel} • ${capabilities.sensorLabel}",
                        style = MaterialTheme.typography.titleSmall,
                        color = CinemaAmber
                    )
                    Text(
                        text = "RAW DNG: ${if (capabilities.supportsRawDng) "Hardware Active" else "Fallback JPG"} • " +
                            "10-Bit HDR: ${if (capabilities.supports10BitHdr) "HLG/HDR10 Ready" else "Tone-Mapped SDR"} • " +
                            "OIS: ${if (capabilities.supportsOis) "Active" else "EIS"}",
                        style = MaterialTheme.typography.bodySmall,
                        color = CoolTitanium
                    )
                    if (capabilities.maxResLabel != null || capabilities.supportsLogicalMultiCam ||
                        capabilities.supportsBokehSceneMode || capabilities.supportedExtensions.isNotEmpty()
                    ) {
                        val extras = buildList {
                            capabilities.maxResLabel?.let { add(it) }
                            if (capabilities.supportsLogicalMultiCam) add("Logical Multi-Cam")
                            if (capabilities.supportsBokehSceneMode) add("Hardware Bokeh")
                            if (capabilities.supportedExtensions.isNotEmpty()) {
                                add("Ext: ${capabilities.supportedExtensions.joinToString("/")}")
                            }
                        }.joinToString(" • ")
                        Text(
                            text = extras,
                            style = MaterialTheme.typography.labelSmall,
                            color = SafeGreen
                        )
                    }
                    Text(
                        text = "ISO ${capabilities.isoRange.first}–${capabilities.isoRange.last} • " +
                            "Shutter ${formatShutterSpeed(capabilities.shutterNsRange.first)}–${formatShutterSpeed(capabilities.shutterNsRange.last)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = OpticalCyan
                    )
                }
            }

            Surface(
                shape = RoundedCornerShape(14.dp),
                color = GunmetalSurface,
                border = BorderStroke(1.dp, if (highResPhotoEnabled) CinemaAmber else HairlineOptical),
                modifier = Modifier
                    .fillMaxWidth()
                    .toggleable(
                        value = highResPhotoEnabled,
                        role = Role.Switch,
                        onValueChange = { onToggleHighResPhoto() }
                    )
                    .testTag("high_res_photo_row")
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                        Text(
                            text = "High-Res Photo Capture",
                            style = MaterialTheme.typography.titleSmall,
                            color = ChalkWhite
                        )
                        Text(
                            text = capabilities.maxResLabel ?: "Highest available sensor resolution",
                            style = MaterialTheme.typography.bodySmall,
                            color = CoolTitanium
                        )
                    }
                    Switch(
                        checked = highResPhotoEnabled,
                        onCheckedChange = null,
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = OpticalBlack,
                            checkedTrackColor = CinemaAmber,
                            uncheckedThumbColor = CoolTitanium,
                            uncheckedTrackColor = OpticalBlack,
                            uncheckedBorderColor = HairlineOptical
                        )
                    )
                }
            }

            Text("VERTICAL PRODUCTION PRESETS", style = MaterialTheme.typography.labelMedium, color = CoolTitanium)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ReelPresets.all.forEach { preset ->
                    val selected = preset.id == activePreset.id
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = if (selected) CinemaAmber.copy(alpha = 0.16f) else GunmetalSurface,
                        border = BorderStroke(1.dp, if (selected) CinemaAmber else HairlineOptical),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSelectPreset(preset) }
                            .testTag("preset_${preset.id}")
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(preset.title, style = MaterialTheme.typography.titleSmall, color = ChalkWhite)
                                Text(
                                    text = "${preset.aspectLabel} • ${preset.resolutionLabel} ${preset.targetFps}fps • ${preset.hdrProfile.shortBadge} • 180° ${preset.shutterAngleRule}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = CoolTitanium
                                )
                                hdrUnavailableReason(preset.hdrProfile.is10Bit, capabilities.supports10BitHdr)?.let { reason ->
                                    Text(
                                        text = reason,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = CinemaAmber
                                    )
                                }
                            }
                            if (selected) {
                                Text("ACTIVE", style = MaterialTheme.typography.labelSmall, color = CinemaAmber)
                            }
                        }
                    }
                }
            }

            Text("CINEMATIC HDR COLOR PROFILE", style = MaterialTheme.typography.labelMedium, color = CoolTitanium)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                HdrProfile.entries.forEach { profile ->
                    val selected = profile == activeHdr
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = if (selected) OpticalCyan.copy(alpha = 0.15f) else GunmetalSurface,
                        border = BorderStroke(1.dp, if (selected) OpticalCyan else HairlineOptical),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSelectHdr(profile) }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(profile.label, style = MaterialTheme.typography.titleSmall, color = ChalkWhite)
                                Text(profile.description, style = MaterialTheme.typography.bodySmall, color = CoolTitanium)
                                hdrUnavailableReason(profile.is10Bit, capabilities.supports10BitHdr)?.let { reason ->
                                    Text(
                                        text = reason,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = CinemaAmber
                                    )
                                }
                            }
                            Text(
                                text = profile.shortBadge,
                                style = MaterialTheme.typography.labelMedium,
                                color = if (selected) OpticalCyan else CoolTitanium
                            )
                        }
                    }
                }
            }

            Text("SAFE-ZONE FRAMING GUIDE", style = MaterialTheme.typography.labelMedium, color = CoolTitanium)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                SafeZoneType.entries.forEach { zone ->
                    val selected = zone == activeSafeZone
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = if (selected) CinemaAmber.copy(alpha = 0.18f) else GunmetalSurface,
                        border = BorderStroke(1.dp, if (selected) CinemaAmber else HairlineOptical),
                        modifier = Modifier
                            .weight(1f)
                            .clickable { onSelectSafeZone(zone) }
                    ) {
                        Box(
                            modifier = Modifier.padding(vertical = 10.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = zone.label,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (selected) CinemaAmber else ChalkWhite
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
        }
    }
}
