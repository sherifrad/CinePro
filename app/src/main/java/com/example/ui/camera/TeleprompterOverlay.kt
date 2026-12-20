package com.example.ui.camera

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Flip
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.material3.minimumInteractiveComponentSize
import com.example.data.local.TeleprompterScriptEntity
import com.example.ui.theme.ChalkWhite
import com.example.ui.theme.CinemaAmber
import com.example.ui.theme.CoolTitanium
import com.example.ui.theme.DarkroomSlate
import com.example.ui.theme.GunmetalSurface
import com.example.ui.theme.HairlineOptical
import com.example.ui.theme.OpticalBlack
import com.example.ui.theme.OpticalCyan
import com.example.ui.theme.TallyCrimson
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@Composable
fun FloatingTeleprompterOverlay(
    script: TeleprompterScriptEntity?,
    isScrolling: Boolean,
    onToggleScroll: () -> Unit,
    onOpenScriptEditor: () -> Unit,
    onClose: () -> Unit,
    onUpdateScriptSettings: (TeleprompterScriptEntity) -> Unit,
    modifier: Modifier = Modifier,
    maxDragDp: Dp = 280.dp
) {
    val activeScript = script ?: TeleprompterScriptEntity(
        title = "Quick Script",
        bodyText = "Tap the edit icon to load or write your reel teleprompter script."
    )
    var offsetY by remember { mutableFloatStateOf(0f) }
    var wpm by remember(activeScript.id) { mutableIntStateOf(activeScript.wpmSpeed) }
    var fontSize by remember(activeScript.id) { mutableFloatStateOf(activeScript.fontSizeSp) }
    var mirrored by remember(activeScript.id) { mutableStateOf(activeScript.isMirrored) }
    val scrollState = rememberScrollState()
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val maxDragPx = with(density) { maxDragDp.toPx() }.coerceAtLeast(80f)
    val minDragPx = with(density) { (-24).dp.toPx() }

    LaunchedEffect(isScrolling, wpm, fontSize, activeScript.id) {
        if (isScrolling) {
            // Wait up to 1.5s for long scripts to finish layout before concluding no scroll needed
            var waitAttempts = 0
            while (scrollState.maxValue == 0 && waitAttempts < 30) {
                delay(50L)
                waitAttempts++
            }
            if (scrollState.maxValue > 0) {
                val lineHeightPx = with(density) { (fontSize * 1.42f).sp.toPx() }
                // ~6.5 words per vertical viewfinder line => pixels per second calibrated to WPM & font size
                val pxPerSecond = ((wpm / 60f) / 6.5f) * lineHeightPx
                var lastFrameNanos = withFrameNanos { it }
                var fractionalAccum = 0f
                while (scrollState.value < scrollState.maxValue) {
                    val nowNanos = withFrameNanos { it }
                    val dtSec = ((nowNanos - lastFrameNanos) / 1_000_000_000f).coerceIn(0f, 0.1f)
                    lastFrameNanos = nowNanos
                    fractionalAccum += pxPerSecond * dtSec
                    val stepPx = fractionalAccum.toInt()
                    if (stepPx >= 1) {
                        fractionalAccum -= stepPx
                        scrollState.scrollTo((scrollState.value + stepPx).coerceAtMost(scrollState.maxValue))
                    }
                }
            }
            onToggleScroll()
        }
    }

    Surface(
        modifier = modifier
            .offset { IntOffset(0, offsetY.coerceIn(minDragPx, maxDragPx).roundToInt()) }
            .fillMaxWidth()
            .padding(horizontal = 12.dp)
            .testTag("teleprompter_overlay"),
        shape = RoundedCornerShape(16.dp),
        color = OpticalBlack.copy(alpha = activeScript.opacity.coerceIn(0.45f, 0.90f)),
        border = BorderStroke(1.dp, if (isScrolling) CinemaAmber else HairlineOptical)
    ) {
        Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)) {
            // Row 1: Drag handle, script title, Edit & Close (all 48dp touch targets)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .pointerInput(maxDragPx) {
                        detectVerticalDragGestures { _, dragAmount ->
                            offsetY = (offsetY + dragAmount).coerceIn(minDragPx, maxDragPx)
                        }
                    },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Default.DragHandle,
                        contentDescription = "Drag teleprompter position",
                        tint = CoolTitanium,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = activeScript.title,
                        style = MaterialTheme.typography.labelMedium,
                        color = CinemaAmber,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = onOpenScriptEditor,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("teleprompter_edit_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Edit,
                            contentDescription = "Edit teleprompter scripts",
                            tint = ChalkWhite,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    IconButton(
                        onClick = onClose,
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Hide teleprompter",
                            tint = CoolTitanium,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }

            // Reading eye-line indicator + scrollable script text
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(126.dp)
                    .padding(vertical = 2.dp)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(2.dp)
                        .align(Alignment.TopCenter)
                        .offset(y = 26.dp)
                        .background(CinemaAmber.copy(alpha = 0.35f))
                )
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(scrollState)
                        .graphicsLayer { scaleX = if (mirrored) -1f else 1f }
                ) {
                    Spacer(Modifier.height(14.dp))
                    Text(
                        text = activeScript.bodyText,
                        style = MaterialTheme.typography.bodyLarge.copy(
                            fontSize = fontSize.sp,
                            lineHeight = (fontSize * 1.42f).sp
                        ),
                        color = ChalkWhite
                    )
                    Spacer(Modifier.height(72.dp))
                }
            }

            // Row 2: Playback & Mirror actions + WPM speed slider & font size toggle (48dp touch targets)
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                IconButton(
                    onClick = onToggleScroll,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("teleprompter_play_pause")
                ) {
                    Icon(
                        imageVector = if (isScrolling) Icons.Default.Pause else Icons.Default.PlayArrow,
                        contentDescription = if (isScrolling) "Pause script" else "Scroll script",
                        tint = if (isScrolling) CinemaAmber else ChalkWhite
                    )
                }
                IconButton(
                    onClick = { scope.launch { scrollState.scrollTo(0) } },
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Replay,
                        contentDescription = "Reset script to top",
                        tint = CoolTitanium,
                        modifier = Modifier.size(20.dp)
                    )
                }
                IconButton(
                    onClick = {
                        mirrored = !mirrored
                        onUpdateScriptSettings(activeScript.copy(isMirrored = mirrored))
                    },
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Flip,
                        contentDescription = "Mirror teleprompter text",
                        tint = if (mirrored) OpticalCyan else CoolTitanium,
                        modifier = Modifier.size(20.dp)
                    )
                }
                Slider(
                    value = wpm.toFloat(),
                    onValueChange = { wpm = it.roundToInt() },
                    onValueChangeFinished = {
                        onUpdateScriptSettings(activeScript.copy(wpmSpeed = wpm))
                    },
                    valueRange = 60f..260f,
                    modifier = Modifier.weight(1f),
                    colors = SliderDefaults.colors(
                        thumbColor = OpticalCyan,
                        activeTrackColor = OpticalCyan
                    )
                )
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = GunmetalSurface,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .clickable {
                            fontSize = if (fontSize >= 26f) 16f else fontSize + 2f
                            onUpdateScriptSettings(activeScript.copy(fontSizeSp = fontSize))
                        }
                ) {
                    Text(
                        text = "${wpm}w·Aa",
                        style = MaterialTheme.typography.labelSmall,
                        color = ChalkWhite,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TeleprompterScriptSheet(
    scripts: List<TeleprompterScriptEntity>,
    selectedScriptId: Long?,
    onSelectScript: (Long) -> Unit,
    onSaveScript: (TeleprompterScriptEntity) -> Unit,
    onDeleteScript: (Long) -> Unit,
    onDismiss: () -> Unit
) {
    val active = scripts.firstOrNull { it.id == selectedScriptId } ?: scripts.firstOrNull()
    var editingId by remember(active?.id) { mutableStateOf(active?.id ?: 0L) }
    var title by remember(active?.id) { mutableStateOf(active?.title ?: "") }
    var body by remember(active?.id) { mutableStateOf(active?.bodyText ?: "") }
    var autoStart by remember(active?.id) { mutableStateOf(active?.autoStartOnRecord ?: true) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = DarkroomSlate
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Teleprompter Scripts", style = MaterialTheme.typography.headlineSmall, color = ChalkWhite)
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = CinemaAmber.copy(alpha = 0.16f),
                    border = BorderStroke(1.dp, CinemaAmber),
                    modifier = Modifier.clickable {
                        editingId = 0L
                        title = "New Reel Script"
                        body = ""
                        autoStart = true
                    }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null, tint = CinemaAmber, modifier = Modifier.size(16.dp))
                        Text("New", style = MaterialTheme.typography.labelMedium, color = CinemaAmber)
                    }
                }
            }

            // Saved scripts strip
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                scripts.forEach { item ->
                    val isSelected = item.id == editingId
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = if (isSelected) GunmetalSurface else OpticalBlack.copy(alpha = 0.5f),
                        border = BorderStroke(1.dp, if (isSelected) CinemaAmber else HairlineOptical),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                editingId = item.id
                                title = item.title
                                body = item.bodyText
                                autoStart = item.autoStartOnRecord
                                onSelectScript(item.id)
                            }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(item.title, style = MaterialTheme.typography.titleSmall, color = ChalkWhite)
                                Text(
                                    text = "${item.wpmSpeed} WPM • ${item.bodyText.take(48)}...",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = CoolTitanium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (scripts.size > 1) {
                                IconButton(onClick = { onDeleteScript(item.id) }) {
                                    Icon(Icons.Default.Delete, contentDescription = "Delete script", tint = TallyCrimson)
                                }
                            }
                        }
                    }
                }
            }

            OutlinedTextField(
                value = title,
                onValueChange = { title = it },
                label = { Text("Script Title") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = body,
                onValueChange = { body = it },
                label = { Text("Teleprompter Copy") },
                minLines = 4,
                maxLines = 6,
                modifier = Modifier.fillMaxWidth()
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text("Auto-Scroll on Record", style = MaterialTheme.typography.titleSmall, color = ChalkWhite)
                    Text("Starts scrolling automatically when you hit Record", style = MaterialTheme.typography.bodySmall, color = CoolTitanium)
                }
                Switch(checked = autoStart, onCheckedChange = { autoStart = it })
            }

            Button(
                onClick = {
                    onSaveScript(
                        TeleprompterScriptEntity(
                            id = editingId,
                            title = title.ifBlank { "Untitled Script" },
                            bodyText = body.ifBlank { "Write your talking points here..." },
                            wpmSpeed = active?.wpmSpeed ?: 135,
                            fontSizeSp = active?.fontSizeSp ?: 20f,
                            opacity = active?.opacity ?: 0.72f,
                            isMirrored = active?.isMirrored ?: false,
                            autoStartOnRecord = autoStart
                        )
                    )
                },
                colors = ButtonDefaults.buttonColors(containerColor = CinemaAmber, contentColor = OpticalBlack),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("save_teleprompter_script_button")
            ) {
                Text("Save & Load in Viewfinder", style = MaterialTheme.typography.titleSmall)
            }
        }
    }
}
