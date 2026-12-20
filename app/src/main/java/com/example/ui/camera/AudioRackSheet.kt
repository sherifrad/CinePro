package com.example.ui.camera

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Usb
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.data.model.AudioMonitorState
import com.example.ui.theme.ChalkWhite
import com.example.ui.theme.CinemaAmber
import com.example.ui.theme.CoolTitanium
import com.example.ui.theme.DarkroomSlate
import com.example.ui.theme.GunmetalSurface
import com.example.ui.theme.HairlineOptical
import com.example.ui.theme.OpticalBlack
import com.example.ui.theme.OpticalCyan
import com.example.ui.theme.PeakYellow
import com.example.ui.theme.SafeGreen
import com.example.ui.theme.TallyCrimson

@Composable
fun LiveAudioWaveformPill(
    audioState: AudioMonitorState,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val activeDevice = audioState.availableDevices.firstOrNull { it.id == audioState.selectedDeviceId }
    val isExt = activeDevice?.isExternal == true

    Surface(
        modifier = modifier
            .clickable(onClick = onClick)
            .testTag("audio_monitor_pill"),
        shape = RoundedCornerShape(12.dp),
        color = OpticalBlack.copy(alpha = 0.72f),
        border = BorderStroke(
            1.dp,
            when {
                audioState.isClipping -> TallyCrimson
                isExt -> OpticalCyan
                else -> HairlineOptical
            }
        )
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = if (isExt) Icons.Default.Usb else Icons.Default.Mic,
                contentDescription = "Audio input monitor",
                tint = when {
                    audioState.isClipping -> TallyCrimson
                    isExt -> OpticalCyan
                    else -> SafeGreen
                },
                modifier = Modifier.size(15.dp)
            )
            Canvas(
                modifier = Modifier
                    .width(54.dp)
                    .height(16.dp)
            ) {
                val samples = audioState.waveformSamples.takeLast(14)
                val barWidth = (size.width / samples.size) * 0.65f
                val step = size.width / samples.size
                samples.forEachIndexed { idx, amp ->
                    val barH = (amp * size.height).coerceAtLeast(3f)
                    val color = when {
                        amp > 0.88f -> TallyCrimson
                        amp > 0.72f -> PeakYellow
                        else -> SafeGreen
                    }
                    drawRoundRect(
                        color = color,
                        topLeft = Offset(idx * step, (size.height - barH) / 2f),
                        size = Size(barWidth, barH),
                        cornerRadius = CornerRadius(2f, 2f)
                    )
                }
            }
            Text(
                text = if (audioState.isClipping) "CLIP" else "${audioState.currentDbFs.toInt()}dB",
                style = MaterialTheme.typography.labelSmall,
                color = if (audioState.isClipping) TallyCrimson else ChalkWhite
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AudioRackSheet(
    audioState: AudioMonitorState,
    onRefreshDevices: () -> Unit,
    onSelectDevice: (Int) -> Unit,
    onGainChange: (Float) -> Unit,
    onWindCutToggle: (Boolean) -> Unit,
    onLiveMonitorToggle: (Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = DarkroomSlate
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 30.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                    Text("Audio Monitor & Mic Routing", style = MaterialTheme.typography.headlineSmall, color = ChalkWhite)
                    Text("Real-time dBFS waveform & external USB-C / BT inputs", style = MaterialTheme.typography.bodySmall, color = CoolTitanium)
                }
                IconButton(onClick = onRefreshDevices) {
                    Icon(Icons.Default.Refresh, contentDescription = "Scan microphones", tint = OpticalCyan)
                }
            }

            // Large live 48-bar scrolling waveform monitor
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = OpticalBlack,
                border = BorderStroke(1.dp, if (audioState.isClipping) TallyCrimson else HairlineOptical),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "LIVE ${String.format(java.util.Locale.US, "%.1f", audioState.currentDbFs)} dBFS",
                            style = MaterialTheme.typography.labelLarge,
                            color = if (audioState.isClipping) TallyCrimson else SafeGreen
                        )
                        Text(
                            text = "PEAK ${String.format(java.util.Locale.US, "%.1f", audioState.peakDbFs)} dBFS",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (audioState.peakDbFs > -2f) TallyCrimson else CinemaAmber
                        )
                    }

                    Canvas(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(74.dp)
                    ) {
                        val samples = audioState.waveformSamples
                        val count = samples.size.coerceAtLeast(1)
                        val step = size.width / count
                        val barW = step * 0.62f
                        val midY = size.height / 2f

                        // Center baseline
                        drawLine(
                            color = HairlineOptical.copy(alpha = 0.5f),
                            start = Offset(0f, midY),
                            end = Offset(size.width, midY),
                            strokeWidth = 1f
                        )

                        samples.forEachIndexed { idx, amp ->
                            val barH = (amp * size.height * 0.92f).coerceAtLeast(4f)
                            val barColor = when {
                                amp > 0.88f -> TallyCrimson
                                amp > 0.72f -> PeakYellow
                                else -> OpticalCyan
                            }
                            drawRoundRect(
                                color = barColor,
                                topLeft = Offset(idx * step, midY - barH / 2f),
                                size = Size(barW, barH),
                                cornerRadius = CornerRadius(3f, 3f)
                            )
                        }
                    }

                    // dB scale markings
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        listOf("-60", "-42", "-24", "-12", "-6", "0 dB").forEach { mark ->
                            Text(
                                text = mark,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (mark == "0 dB") TallyCrimson else CoolTitanium
                            )
                        }
                    }
                }
            }

            // Detected Audio Input Devices
            Text("AUDIO INPUT SOURCE", style = MaterialTheme.typography.labelMedium, color = CoolTitanium)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                audioState.availableDevices.forEach { device ->
                    val selected = device.id == audioState.selectedDeviceId
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = if (selected) CinemaAmber.copy(alpha = 0.14f) else GunmetalSurface,
                        border = BorderStroke(1.dp, if (selected) CinemaAmber else HairlineOptical),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSelectDevice(device.id) }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    imageVector = if (device.isExternal) Icons.Default.Usb else Icons.Default.Mic,
                                    contentDescription = null,
                                    tint = if (selected) CinemaAmber else OpticalCyan
                                )
                                Column {
                                    Text(device.name, style = MaterialTheme.typography.titleSmall, color = ChalkWhite)
                                    Text(device.typeLabel, style = MaterialTheme.typography.bodySmall, color = CoolTitanium)
                                }
                            }
                            if (selected) {
                                Text("ACTIVE", style = MaterialTheme.typography.labelSmall, color = CinemaAmber)
                            }
                        }
                    }
                }
            }

            // Input Gain Slider
            Column {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("MONITOR GAIN BOOST", style = MaterialTheme.typography.labelMedium, color = CoolTitanium)
                    Text(
                        text = String.format(java.util.Locale.US, "%+.0f dB", audioState.inputGainDb),
                        style = MaterialTheme.typography.labelLarge,
                        color = CinemaAmber
                    )
                }
                Slider(
                    value = audioState.inputGainDb,
                    onValueChange = onGainChange,
                    valueRange = -12f..18f,
                    colors = SliderDefaults.colors(
                        thumbColor = CinemaAmber,
                        activeTrackColor = CinemaAmber
                    )
                )
            }

            // Filters & Headphone Monitoring
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Wind-Cut Filter (Camcorder EQ)", style = MaterialTheme.typography.titleSmall, color = ChalkWhite)
                    Text("Reduces low-frequency rumble outdoors", style = MaterialTheme.typography.bodySmall, color = CoolTitanium)
                }
                Switch(checked = audioState.windCutEnabled, onCheckedChange = onWindCutToggle)
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.Headphones, contentDescription = null, tint = OpticalCyan)
                    Column {
                        Text("Visual Clip Cue Alert", style = MaterialTheme.typography.titleSmall, color = ChalkWhite)
                        Text("Highlight waveform border when peaks near 0 dBFS", style = MaterialTheme.typography.bodySmall, color = CoolTitanium)
                    }
                }
                Switch(checked = audioState.liveMonitoringEnabled, onCheckedChange = onLiveMonitorToggle)
            }
            Spacer(Modifier.height(4.dp))
        }
    }
}
