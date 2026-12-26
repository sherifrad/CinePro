package com.example.ui.camera

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.ColorMatrixColorFilter
import android.graphics.RenderEffect
import androidx.core.graphics.toColorInt
import android.os.Build
import android.view.ViewGroup
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.extensions.ExtensionMode
import androidx.camera.view.PreviewView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Cameraswitch
import androidx.compose.material.icons.filled.FlashAuto
import androidx.compose.material.icons.filled.FlashOff
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.FlashlightOn
import androidx.compose.material.icons.filled.GridOn
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.filled.Thermostat
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.example.R
import com.example.data.local.MediaTakeEntity
import com.example.data.model.AudioMonitorState
import com.example.data.model.CaptureMode
import com.example.data.model.FlashOption
import com.example.data.model.FocusPeakingColor
import com.example.data.model.HistogramData
import com.example.data.model.PeakingOverlayData
import com.example.data.model.SafeZoneType
import com.example.engine.LutColorEngine
import com.example.ui.theme.ChalkWhite
import com.example.ui.theme.CinemaAmber
import com.example.ui.theme.CoolTitanium
import com.example.ui.theme.GunmetalSurface
import com.example.ui.theme.HairlineOptical
import com.example.ui.theme.OpticalBlack
import com.example.ui.theme.OpticalCyan
import com.example.ui.theme.TallyCrimson
import com.example.viewmodel.CameraViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlin.math.abs
import kotlin.math.roundToInt

internal fun lutChipLabel(lutName: String, isVideo: Boolean): String =
    if (isVideo) "LUT preview only: $lutName" else "LUT: $lutName"

@Composable
fun CameraScreen(
    viewModel: CameraViewModel,
    onOpenColorLab: () -> Unit,
    onOpenStudioGallery: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    // Only collect slow/discrete UI state at root; high-frequency telemetry (audio, roll, histogram, peaking)
    // is collected inside isolated leaf composables below to avoid viewfinder recomposition storms.
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val activeProject by viewModel.activeProject.collectAsStateWithLifecycle()
    val latestTake by viewModel.latestTake.collectAsStateWithLifecycle()
    val luts by viewModel.lutProfiles.collectAsStateWithLifecycle()
    val scripts by viewModel.scripts.collectAsStateWithLifecycle()
    val sessionState by viewModel.sessionState.collectAsStateWithLifecycle()

    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        )
    }
    var hasAudioPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        )
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        hasCameraPermission = grants[Manifest.permission.CAMERA] == true || hasCameraPermission
        hasAudioPermission = grants[Manifest.permission.RECORD_AUDIO] == true || hasAudioPermission
    }

    LaunchedEffect(Unit) {
        if (!hasCameraPermission || !hasAudioPermission) {
            permissionLauncher.launch(
                arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)
            )
        }
    }

    DisposableEffect(lifecycleOwner, hasAudioPermission) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> viewModel.startSensorsAndAudio(hasAudioPermission)
                Lifecycle.Event.ON_PAUSE -> viewModel.stopSensorsAndAudio()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
            viewModel.startSensorsAndAudio(hasAudioPermission)
        }
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            viewModel.stopSensorsAndAudio()
        }
    }

    DisposableEffect(lifecycleOwner) {
        onDispose { viewModel.unbindCamera() }
    }

    if (!hasCameraPermission) {
        CameraPermissionGate(
            onRequestPermissions = {
                permissionLauncher.launch(
                    arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)
                )
            },
            onOpenColorLab = onOpenColorLab,
            onOpenStudioGallery = onOpenStudioGallery
        )
        return
    }

    val activeLut = remember(luts, uiState.activeLutId) {
        luts.firstOrNull { it.id == uiState.activeLutId }
    }
    val lutOverlayColors = remember(activeLut) {
        activeLut?.paletteHexCsv
            ?.split(",")
            ?.mapNotNull { hex -> runCatching { Color(hex.trim().toColorInt()) }.getOrNull() }
            ?.takeIf { it.size >= 3 }
    }
    val needsCompatiblePreview = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && activeLut != null

    val previewView = remember {
        PreviewView(context).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            scaleType = PreviewView.ScaleType.FILL_CENTER
            implementationMode = if (needsCompatiblePreview) {
                PreviewView.ImplementationMode.COMPATIBLE
            } else {
                PreviewView.ImplementationMode.PERFORMANCE
            }
        }
    }

    // Flash/torch is applied in-place via CameraEngine.applyFlashModeInPlace() to avoid preview flicker.
    // Never unbind/rebind while recording video; defer COMPATIBLE/PERFORMANCE switch until recording stops.
    LaunchedEffect(
        uiState.captureMode,
        uiState.lensFacing,
        uiState.activePreset.id,
        uiState.hdrProfile,
        settings.rawDngEnabled,
        settings.highResPhotoEnabled,
        needsCompatiblePreview,
        uiState.isRecording
    ) {
        if (uiState.isRecording) return@LaunchedEffect
        val targetImplMode = if (needsCompatiblePreview) {
            PreviewView.ImplementationMode.COMPATIBLE
        } else {
            PreviewView.ImplementationMode.PERFORMANCE
        }
        if (previewView.implementationMode != targetImplMode) {
            previewView.implementationMode = targetImplMode
        }
        viewModel.bindCamera(lifecycleOwner, previewView)
    }

    // Apply real-time LUT ColorMatrix RenderEffect on API 31+ (TextureView COMPATIBLE mode required).
    LaunchedEffect(activeLut, uiState.lutIntensity) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            runCatching {
                if (activeLut != null && uiState.lutIntensity > 0.02f) {
                    val matrix = LutColorEngine.parseColorMatrix(activeLut.colorMatrixCsv, uiState.lutIntensity)
                    previewView.setRenderEffect(
                        RenderEffect.createColorFilterEffect(ColorMatrixColorFilter(matrix))
                    )
                } else {
                    previewView.setRenderEffect(null)
                }
            }
        }
    }

    var focusReticlePos by remember { mutableStateOf<Offset?>(null) }
    var showDualExposureSliders by remember { mutableStateOf(false) }

    LaunchedEffect(focusReticlePos) {
        if (focusReticlePos != null) {
            delay(2600L)
            focusReticlePos = null
        }
    }

    // Auto-dismiss Pixel dual exposure sliders after 4 seconds of inactivity
    LaunchedEffect(
        showDualExposureSliders,
        uiState.manualSettings.exposureCompensationIndex,
        uiState.manualSettings.shadowLift
    ) {
        if (showDualExposureSliders) {
            delay(4000L)
            showDualExposureSliders = false
        }
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(OpticalBlack)
    ) {
        val isLandscape = maxWidth > maxHeight
        val maxTeleprompterDragDp = (maxHeight - 220.dp).coerceAtLeast(100.dp)

        // 1. Live CameraX PreviewView (PERFORMANCE by default, COMPATIBLE for API 31+ LUT RenderEffect) with tap-to-focus & pinch-to-zoom
        AndroidView(
            factory = { previewView },
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    detectTransformGestures { _, _, zoom, _ ->
                        if (zoom != 1f) {
                            viewModel.scaleZoomBy(zoom)
                        }
                    }
                }
                .pointerInput(Unit) {
                    detectTapGestures { offset ->
                        focusReticlePos = offset
                        showDualExposureSliders = true
                        viewModel.cameraEngine.tapToFocus(previewView, offset.x, offset.y)
                    }
                }
                .testTag("camera_viewfinder")
        )

        // API < 31 fallback: subtle real-time LUT color-grade preview wash when a custom/cinema LUT is active
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S && lutOverlayColors != null && uiState.lutIntensity > 0.02f) {
            val alpha = (uiState.lutIntensity * 0.24f).coerceIn(0f, 0.28f)
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                lutOverlayColors.last().copy(alpha = alpha),
                                lutOverlayColors[lutOverlayColors.size / 2].copy(alpha = alpha * 0.65f),
                                lutOverlayColors.first().copy(alpha = alpha * 1.1f)
                            )
                        )
                    )
            )
        }

        // Subtle real-time Shadow Lift / Crush optical preview feedback
        val shadowLift = uiState.manualSettings.shadowLift
        if (abs(shadowLift) > 0.03f) {
            val shadowTint = if (shadowLift > 0f) {
                ChalkWhite.copy(alpha = (shadowLift * 0.12f).coerceIn(0f, 0.14f))
            } else {
                OpticalBlack.copy(alpha = (-shadowLift * 0.24f).coerceIn(0f, 0.26f))
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(shadowTint)
            )
        }

        // Subtle atmospheric gradient scrims top & bottom for effortless HUD legibility
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(140.dp)
                .align(Alignment.TopCenter)
                .background(Brush.verticalGradient(listOf(OpticalBlack.copy(alpha = 0.72f), Color.Transparent)))
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(if (isLandscape) 170.dp else 270.dp)
                .align(Alignment.BottomCenter)
                .background(Brush.verticalGradient(listOf(Color.Transparent, OpticalBlack.copy(alpha = 0.88f))))
        )

        // 2. Optical Overlays (Isolated Leaf Collector for rollDegrees & peakingFlow)
        ViewfinderOpticalOverlaysHost(
            rollDegreesFlow = viewModel.rollDegrees,
            peakingFlow = viewModel.peakingFlow,
            showGrid = settings.gridOverlayEnabled,
            showHorizon = settings.horizonLevelerEnabled,
            safeZone = if (uiState.captureMode.isVideo) uiState.safeZone else SafeZoneType.NONE,
            peakingEnabled = uiState.manualSettings.focusPeakingEnabled,
            peakingColor = uiState.manualSettings.focusPeakingColor,
            zebraEnabled = uiState.manualSettings.zebraEnabled
        )

        // Tap-to-focus optical reticle
        focusReticlePos?.let { pos ->
            val density = LocalDensity.current
            val halfPx = with(density) { 30.dp.toPx() }
            Box(
                modifier = Modifier
                    .offset { IntOffset((pos.x - halfPx).roundToInt(), (pos.y - halfPx).roundToInt()) }
                    .size(60.dp)
                    .border(2.dp, CinemaAmber, RoundedCornerShape(12.dp))
            )
        }

        // Shutter flash pulse animation (isolated leaf collector)
        ShutterFlashPulseHost(pulseFlow = viewModel.shutterFlashPulse)

        // 3. Top Pixel-style Quick Settings & Telemetry Bar
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(
                    start = 8.dp,
                    end = if (isLandscape) 104.dp else 8.dp,
                    top = 4.dp
                ),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TopIconPill(
                        icon = when (uiState.flashOption) {
                            FlashOption.OFF -> Icons.Default.FlashOff
                            FlashOption.AUTO -> Icons.Default.FlashAuto
                            FlashOption.ON -> Icons.Default.FlashOn
                            FlashOption.TORCH -> Icons.Default.FlashlightOn
                        },
                        contentDescription = "Flash mode ${uiState.flashOption.label}",
                        active = uiState.flashOption != FlashOption.OFF,
                        onClick = viewModel::cycleFlashOption,
                        tag = "flash_button"
                    )
                    TopTextPill(
                        text = if (uiState.timerSeconds == 0) "0s" else "${uiState.timerSeconds}s",
                        contentDescription = "Capture timer ${uiState.timerSeconds} seconds",
                        active = uiState.timerSeconds > 0,
                        onClick = viewModel::cycleTimer,
                        tag = "timer_button"
                    )
                    TopIconPill(
                        icon = Icons.Default.GridOn,
                        contentDescription = "Toggle grid overlay",
                        active = settings.gridOverlayEnabled,
                        onClick = viewModel::toggleGridOverlay,
                        tag = "grid_toggle_button"
                    )
                }

                // Active Reel Preset / HDR / RAW badge pill (48dp touch target)
                Box(
                    modifier = Modifier
                        .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                        .semantics(mergeDescendants = true) {}
                        .clickable { viewModel.setShowPresetSheet(true) }
                        .testTag("preset_hdr_pill"),
                    contentAlignment = Alignment.Center
                ) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = OpticalBlack.copy(alpha = 0.72f),
                        border = BorderStroke(1.dp, CinemaAmber.copy(alpha = 0.7f))
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = if (uiState.captureMode.isVideo) {
                                    "${uiState.activePreset.badge} • ${uiState.hdrProfile.shortBadge}"
                                } else {
                                    if (settings.rawDngEnabled) "RAW+JPG" else "JPG HI-RES"
                                },
                                style = MaterialTheme.typography.labelMedium,
                                color = CinemaAmber
                            )
                        }
                    }
                }

                // Teleprompter Toggle
                TopIconPill(
                    icon = Icons.Default.Subtitles,
                    contentDescription = "Toggle teleprompter",
                    active = uiState.showTeleprompter,
                    onClick = viewModel::toggleTeleprompter,
                    tag = "teleprompter_toggle_button"
                )
            }

            // Second telemetry row: Active Project chip + Audio Waveform Mini-Pill + Thermal + Histogram
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = OpticalBlack.copy(alpha = 0.65f),
                        border = BorderStroke(1.dp, HairlineOptical),
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .semantics(mergeDescendants = true) {}
                            .clickable {
                                if (!uiState.captureMode.isVideo) viewModel.toggleRawDng() else onOpenStudioGallery()
                            }
                            .testTag("raw_or_project_pill")
                    ) {
                        Text(
                            text = if (!uiState.captureMode.isVideo) {
                                if (settings.rawDngEnabled) "DNG ON" else "DNG OFF"
                            } else {
                                activeProject?.name ?: "Reel Project"
                            },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (!uiState.captureMode.isVideo && settings.rawDngEnabled) OpticalCyan else ChalkWhite,
                            modifier = Modifier
                                .widthIn(max = 124.dp)
                                .padding(horizontal = 8.dp, vertical = 6.dp)
                        )
                    }

                    LiveAudioWaveformPillHost(
                        audioStateFlow = viewModel.audioState,
                        onClick = { viewModel.setShowAudioRackSheet(true) }
                    )

                    ThermalWarningPillHost(thermalFlow = viewModel.thermalWarning)

                    if (sessionState.isBound) {
                        val extensionBadge = if (sessionState.extensionMode != ExtensionMode.NONE) {
                            sessionState.extensionLabel
                        } else {
                            null
                        }
                        val sessionSummary = listOfNotNull(
                            sessionState.dynamicRangeLabel,
                            sessionState.fpsRangeLabel.takeIf { it.isNotBlank() },
                            extensionBadge
                        ).joinToString(" • ")
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = OpticalBlack.copy(alpha = 0.65f),
                            border = BorderStroke(1.dp, HairlineOptical),
                            modifier = Modifier
                                .testTag("session_state_pill")
                                .semantics {
                                    contentDescription =
                                        "Session bound=${sessionState.isBound} analyzer=${sessionState.analyzerAttached} ext=${sessionState.extensionLabel}"
                                }
                        ) {
                            Text(
                                text = sessionSummary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.labelSmall,
                                color = ChalkWhite,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)
                            )
                        }
                    }
                }

                if (uiState.isRecording) {
                    RecordingTallyBadgeHost(durationMsFlow = viewModel.recordingDurationMs)
                } else if (uiState.isProHudExpanded && uiState.manualSettings.histogramEnabled) {
                    LiveRgbHistogramHost(histogramFlow = viewModel.histogramFlow)
                } else if (activeLut != null) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = CinemaAmber.copy(alpha = 0.18f),
                        border = BorderStroke(1.dp, CinemaAmber),
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .clickable(onClick = onOpenColorLab)
                    ) {
                        Text(
                            text = lutChipLabel(activeLut.name, uiState.captureMode.isVideo),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.labelSmall,
                            color = CinemaAmber,
                            modifier = Modifier
                                .widthIn(max = 180.dp)
                                .padding(horizontal = 8.dp, vertical = 6.dp)
                        )
                    }
                }
            }

            // Floating Draggable Teleprompter Overlay directly below top lens axis
            AnimatedVisibility(visible = uiState.showTeleprompter) {
                val activeScript = scripts.firstOrNull { it.id == uiState.selectedScriptId } ?: scripts.firstOrNull()
                FloatingTeleprompterOverlay(
                    script = activeScript,
                    isScrolling = uiState.teleprompterScrolling,
                    maxDragDp = maxTeleprompterDragDp,
                    onToggleScroll = viewModel::toggleTeleprompterScrolling,
                    onOpenScriptEditor = { viewModel.setShowScriptEditorSheet(true) },
                    onClose = viewModel::toggleTeleprompter,
                    onUpdateScriptSettings = viewModel::saveScript
                )
            }
        }

        // Countdown overlay (3 - 2 - 1)
        if (uiState.countdownRemaining > 0) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "${uiState.countdownRemaining}",
                    style = MaterialTheme.typography.displaySmall.copy(fontSize = 84.sp),
                    color = CinemaAmber
                )
            }
        }

        // Pixel-style Dual Exposure (Brightness EV + Shadow Lift) Slider on right edge when tapped
        AnimatedVisibility(
            visible = showDualExposureSliders && !uiState.isProHudExpanded,
            modifier = Modifier
                .align(if (isLandscape) Alignment.CenterStart else Alignment.CenterEnd)
                .padding(horizontal = 12.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = OpticalBlack.copy(alpha = 0.78f),
                border = BorderStroke(1.dp, HairlineOptical),
                modifier = Modifier.testTag("pixel_dual_exposure_panel")
            ) {
                Column(
                    modifier = Modifier
                        .width(142.dp)
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("BRIGHT", style = MaterialTheme.typography.labelSmall, color = CinemaAmber)
                        Text(
                            text = "${if (uiState.manualSettings.exposureCompensationIndex >= 0) "+" else ""}${uiState.manualSettings.exposureCompensationIndex} EV",
                            style = MaterialTheme.typography.labelSmall,
                            color = ChalkWhite
                        )
                    }
                    Slider(
                        value = uiState.manualSettings.exposureCompensationIndex.toFloat(),
                        onValueChange = { viewModel.setExposureCompensation(it.roundToInt()) },
                        valueRange = -6f..6f,
                        colors = SliderDefaults.colors(thumbColor = CinemaAmber, activeTrackColor = CinemaAmber)
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("SHADOW", style = MaterialTheme.typography.labelSmall, color = OpticalCyan)
                        Text(
                            text = "${if (shadowLift >= 0f) "+" else ""}${(shadowLift * 100).roundToInt()}%",
                            style = MaterialTheme.typography.labelSmall,
                            color = ChalkWhite
                        )
                    }
                    Slider(
                        value = shadowLift,
                        onValueChange = { viewModel.setShadowLift(it) },
                        valueRange = -1f..1f,
                        colors = SliderDefaults.colors(thumbColor = OpticalCyan, activeTrackColor = OpticalCyan)
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Reset",
                            style = MaterialTheme.typography.labelSmall,
                            color = OpticalCyan,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .clickable {
                                    viewModel.setExposureCompensation(0)
                                    viewModel.setShadowLift(0f)
                                }
                                .padding(horizontal = 4.dp, vertical = 4.dp)
                        )
                        Text(
                            text = "Done",
                            style = MaterialTheme.typography.labelSmall,
                            color = CoolTitanium,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .clickable { showDualExposureSliders = false }
                                .padding(horizontal = 4.dp, vertical = 4.dp)
                        )
                    }
                }
            }
        }

        // Status Toast Banner (top-anchored so open bottom sheets never obscure feedback)
        uiState.statusToast?.let { toast ->
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = GunmetalSurface.copy(alpha = 0.94f),
                border = BorderStroke(1.dp, CinemaAmber.copy(alpha = 0.6f)),
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .statusBarsPadding()
                    .padding(top = 64.dp, start = 24.dp, end = 24.dp)
            ) {
                Text(
                    text = toast,
                    style = MaterialTheme.typography.labelMedium,
                    color = ChalkWhite,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
                )
            }
        }

        // 4. Adaptive Bottom / Side Controls
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(
                    bottom = 10.dp,
                    end = if (isLandscape) 104.dp else 0.dp
                ),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            ProHudDock(
                visible = uiState.isProHudExpanded,
                selectedParam = uiState.selectedProParameter,
                manualSettings = uiState.manualSettings,
                capabilities = uiState.hardwareCapabilities,
                luts = luts,
                activeLutId = uiState.activeLutId,
                lutIntensity = uiState.lutIntensity,
                shutterAngleHint = uiState.activePreset.shutterAngleRule,
                onSelectParam = viewModel::selectProParameter,
                onShutterChange = viewModel::updateManualShutter,
                onIsoChange = viewModel::updateManualIso,
                onFocusChange = viewModel::updateManualFocus,
                onWbChange = viewModel::updateManualWb,
                onResetAuto = viewModel::resetParameterToAuto,
                onTogglePeaking = viewModel::toggleFocusPeaking,
                onPeakingColor = viewModel::setFocusPeakingColor,
                onPeakingSensitivity = viewModel::setFocusPeakingSensitivity,
                onToggleZebra = viewModel::toggleZebra,
                onToggleHistogram = viewModel::toggleHistogram,
                onSelectLut = { id -> viewModel.applyLut(id) },
                onLutIntensityChange = viewModel::setLutIntensity,
                manualControlsDisabledReason = sessionState.manualControlsDisabledReason
            )

            // Lens zoom pills + PRO toggle + Color Lab shortcut
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Toggleable PRO HUD Pill
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = if (uiState.isProHudExpanded) CinemaAmber else OpticalBlack.copy(alpha = 0.72f),
                    border = BorderStroke(1.dp, if (uiState.isProHudExpanded) CinemaAmber else HairlineOptical),
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .semantics(mergeDescendants = true) {}
                        .clickable { viewModel.toggleProHud() }
                        .testTag("toggle_pro_hud_button")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Tune,
                            contentDescription = "Toggle Pro Cinema HUD",
                            tint = if (uiState.isProHudExpanded) OpticalBlack else CinemaAmber,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = "PRO",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                            color = if (uiState.isProHudExpanded) OpticalBlack else ChalkWhite
                        )
                    }
                }

                // Pixel-style Lens Zoom Pill Selector
                Surface(
                    shape = RoundedCornerShape(22.dp),
                    color = OpticalBlack.copy(alpha = 0.72f),
                    border = BorderStroke(1.dp, HairlineOptical)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 3.dp),
                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        uiState.hardwareCapabilities.availableLensPills.forEach { zoom ->
                            val selected = abs(uiState.zoomRatio - zoom) < 0.25f
                            val label = if (zoom == 1.0f) "1×" else String.format(java.util.Locale.US, "%.1f×", zoom)
                            Box(
                                modifier = Modifier
                                    .sizeIn(minWidth = 42.dp, minHeight = 40.dp)
                                    .clip(CircleShape)
                                    .background(if (selected) CinemaAmber.copy(alpha = 0.22f) else Color.Transparent)
                                    .clickable { viewModel.setZoomRatio(zoom) }
                                    .padding(horizontal = 8.dp, vertical = 6.dp)
                                    .testTag("lens_pill_$label"),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (selected) CinemaAmber else ChalkWhite
                                )
                            }
                        }
                    }
                }

                // Color Lab Quick Access Pill
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = OpticalBlack.copy(alpha = 0.72f),
                    border = BorderStroke(1.dp, if (activeLut != null) OpticalCyan else HairlineOptical),
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .semantics(mergeDescendants = true) {}
                        .clickable(onClick = onOpenColorLab)
                        .testTag("open_color_lab_button")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.AutoAwesome,
                            contentDescription = "Open Color Lab and LUT Extractor",
                            tint = OpticalCyan,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = "LUTS",
                            style = MaterialTheme.typography.labelMedium,
                            color = ChalkWhite
                        )
                    }
                }
            }

            // Google Camera Mode Carousel
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(18.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically
            ) {
                CaptureMode.entries.forEach { mode ->
                    val selected = mode == uiState.captureMode
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .semantics(mergeDescendants = true) {}
                            .clickable(enabled = !uiState.isRecording) { viewModel.setCaptureMode(mode) }
                            .padding(horizontal = 4.dp, vertical = 6.dp)
                            .testTag("mode_${mode.name.lowercase()}")
                    ) {
                        Text(
                            text = mode.label,
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                            ),
                            color = if (selected) CinemaAmber else CoolTitanium
                        )
                        if (selected) {
                            Spacer(Modifier.height(3.dp))
                            Box(
                                modifier = Modifier
                                    .size(5.dp)
                                    .clip(CircleShape)
                                    .background(CinemaAmber)
                            )
                        }
                    }
                }
            }

            // Portrait Primary Capture Row
            if (!isLandscape) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 32.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    GalleryThumbButton(latestTake = latestTake, onClick = onOpenStudioGallery)
                    PrimaryShutterButton(
                        isVideo = uiState.captureMode.isVideo,
                        isRecording = uiState.isRecording,
                        onClick = { viewModel.onPrimaryCaptureClick(hasAudioPermission) }
                    )
                    FlipCameraButton(
                        enabled = !uiState.isRecording,
                        onClick = viewModel::toggleLensFacing
                    )
                }
            }
        }

        // Landscape / Tablet Right-Docked Primary Capture Rail
        if (isLandscape) {
            Column(
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .fillMaxHeight()
                    .navigationBarsPadding()
                    .statusBarsPadding()
                    .padding(end = 14.dp, top = 20.dp, bottom = 20.dp),
                verticalArrangement = Arrangement.SpaceEvenly,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                FlipCameraButton(
                    enabled = !uiState.isRecording,
                    onClick = viewModel::toggleLensFacing
                )
                PrimaryShutterButton(
                    isVideo = uiState.captureMode.isVideo,
                    isRecording = uiState.isRecording,
                    onClick = { viewModel.onPrimaryCaptureClick(hasAudioPermission) }
                )
                GalleryThumbButton(latestTake = latestTake, onClick = onOpenStudioGallery)
            }
        }
    }

    // Bottom Sheets
    if (uiState.showPresetSheet) {
        ReelPresetsAndHdrSheet(
            activePreset = uiState.activePreset,
            activeHdr = uiState.hdrProfile,
            activeSafeZone = uiState.safeZone,
            capabilities = uiState.hardwareCapabilities,
            highResPhotoEnabled = settings.highResPhotoEnabled,
            onToggleHighResPhoto = viewModel::toggleHighResPhoto,
            onSelectPreset = viewModel::applyReelPreset,
            onSelectHdr = viewModel::setHdrProfile,
            onSelectSafeZone = viewModel::setSafeZone,
            onDismiss = { viewModel.setShowPresetSheet(false) }
        )
    }

    if (uiState.showAudioRackSheet) {
        AudioRackSheetHost(
            audioStateFlow = viewModel.audioState,
            onRefreshDevices = { viewModel.audioMonitorEngine.refreshInputDevices() },
            onSelectDevice = { viewModel.audioMonitorEngine.selectInputDevice(it) },
            onGainChange = { viewModel.audioMonitorEngine.setInputGainDb(it) },
            onWindCutToggle = { viewModel.audioMonitorEngine.setWindCut(it) },
            onLiveMonitorToggle = { viewModel.audioMonitorEngine.setLiveMonitoring(it) },
            onDismiss = { viewModel.setShowAudioRackSheet(false) }
        )
    }

    if (uiState.showScriptEditorSheet) {
        TeleprompterScriptSheet(
            scripts = scripts,
            selectedScriptId = uiState.selectedScriptId,
            onSelectScript = viewModel::selectScript,
            onSaveScript = viewModel::saveScript,
            onDeleteScript = viewModel::deleteScript,
            onDismiss = { viewModel.setShowScriptEditorSheet(false) }
        )
    }
}

@Composable
private fun ViewfinderOpticalOverlaysHost(
    rollDegreesFlow: StateFlow<Float>,
    peakingFlow: StateFlow<PeakingOverlayData>,
    showGrid: Boolean,
    showHorizon: Boolean,
    safeZone: SafeZoneType,
    peakingEnabled: Boolean,
    peakingColor: FocusPeakingColor,
    zebraEnabled: Boolean
) {
    val rollDegrees by rollDegreesFlow.collectAsStateWithLifecycle()
    val peakingData by peakingFlow.collectAsStateWithLifecycle()
    ViewfinderOpticalOverlays(
        showGrid = showGrid,
        showHorizon = showHorizon,
        rollDegrees = rollDegrees,
        safeZone = safeZone,
        peakingEnabled = peakingEnabled,
        peakingColor = peakingColor,
        zebraEnabled = zebraEnabled,
        peakingData = peakingData
    )
}

@Composable
private fun LiveAudioWaveformPillHost(
    audioStateFlow: StateFlow<AudioMonitorState>,
    onClick: () -> Unit
) {
    val audioState by audioStateFlow.collectAsStateWithLifecycle()
    LiveAudioWaveformPill(audioState = audioState, onClick = onClick)
}

@Composable
private fun LiveRgbHistogramHost(
    histogramFlow: StateFlow<HistogramData>
) {
    val histogram by histogramFlow.collectAsStateWithLifecycle()
    LiveRgbHistogramCard(histogram = histogram)
}

@Composable
private fun ThermalWarningPillHost(
    thermalFlow: StateFlow<String?>
) {
    val warning by thermalFlow.collectAsStateWithLifecycle()
    if (warning != null) {
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = TallyCrimson.copy(alpha = 0.25f),
            border = BorderStroke(1.dp, TallyCrimson),
            modifier = Modifier.testTag("thermal_warning_pill")
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Thermostat,
                    contentDescription = "Thermal throttle status",
                    tint = TallyCrimson,
                    modifier = Modifier.size(13.dp)
                )
                Text(
                    text = "WARM",
                    style = MaterialTheme.typography.labelSmall,
                    color = ChalkWhite
                )
            }
        }
    }
}

@Composable
private fun ShutterFlashPulseHost(
    pulseFlow: StateFlow<Boolean>
) {
    val visible by pulseFlow.collectAsStateWithLifecycle()
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(),
        exit = fadeOut()
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(ChalkWhite.copy(alpha = 0.55f))
        )
    }
}

@Composable
private fun RecordingTallyBadgeHost(
    durationMsFlow: StateFlow<Long>
) {
    val durationMs by durationMsFlow.collectAsStateWithLifecycle()
    RecordingTallyBadge(durationMs = durationMs)
}

@Composable
private fun AudioRackSheetHost(
    audioStateFlow: StateFlow<AudioMonitorState>,
    onRefreshDevices: () -> Unit,
    onSelectDevice: (Int) -> Unit,
    onGainChange: (Float) -> Unit,
    onWindCutToggle: (Boolean) -> Unit,
    onLiveMonitorToggle: (Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    val audioState by audioStateFlow.collectAsStateWithLifecycle()
    AudioRackSheet(
        audioState = audioState,
        onRefreshDevices = onRefreshDevices,
        onSelectDevice = onSelectDevice,
        onGainChange = onGainChange,
        onWindCutToggle = onWindCutToggle,
        onLiveMonitorToggle = onLiveMonitorToggle,
        onDismiss = onDismiss
    )
}

@Composable
private fun GalleryThumbButton(
    latestTake: MediaTakeEntity?,
    onClick: () -> Unit
) {
    Surface(
        shape = CircleShape,
        color = GunmetalSurface,
        border = BorderStroke(1.5.dp, HairlineOptical),
        modifier = Modifier
            .size(52.dp)
            .clickable(onClick = onClick)
            .testTag("open_project_gallery_button")
    ) {
        if (latestTake != null) {
            AsyncImage(
                model = latestTake.mediaStoreUri,
                contentDescription = "Open Studio Project Gallery",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.Default.PhotoLibrary,
                    contentDescription = "Open Studio Project Gallery",
                    tint = ChalkWhite
                )
            }
        }
    }
}

@Composable
private fun PrimaryShutterButton(
    isVideo: Boolean,
    isRecording: Boolean,
    onClick: () -> Unit
) {
    val innerSize by animateDpAsState(
        targetValue = if (isRecording) 30.dp else 62.dp,
        label = "shutter_morph"
    )
    val innerCorner by animateDpAsState(
        targetValue = if (isRecording) 8.dp else 32.dp,
        label = "shutter_corner"
    )
    Box(
        modifier = Modifier
            .size(78.dp)
            .clip(CircleShape)
            .border(3.5.dp, ChalkWhite, CircleShape)
            .clickable(onClick = onClick)
            .testTag("primary_shutter_button"),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(innerSize)
                .clip(RoundedCornerShape(innerCorner))
                .background(if (isVideo) TallyCrimson else ChalkWhite)
        )
    }
}

@Composable
private fun FlipCameraButton(
    enabled: Boolean,
    onClick: () -> Unit
) {
    Surface(
        shape = CircleShape,
        color = GunmetalSurface.copy(alpha = 0.85f),
        border = BorderStroke(1.dp, HairlineOptical),
        modifier = Modifier
            .size(52.dp)
            .clickable(enabled = enabled, onClick = onClick)
            .testTag("flip_camera_button")
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = Icons.Default.Cameraswitch,
                contentDescription = "Switch front and rear camera",
                tint = ChalkWhite
            )
        }
    }
}

@Composable
private fun TopIconPill(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    active: Boolean,
    onClick: () -> Unit,
    tag: String
) {
    Box(
        modifier = Modifier
            .size(48.dp)
            .semantics(mergeDescendants = true) {}
            .clickable(onClick = onClick)
            .testTag(tag),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            shape = CircleShape,
            color = if (active) CinemaAmber.copy(alpha = 0.22f) else OpticalBlack.copy(alpha = 0.66f),
            border = BorderStroke(1.dp, if (active) CinemaAmber else HairlineOptical),
            modifier = Modifier.size(40.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = icon,
                    contentDescription = contentDescription,
                    tint = if (active) CinemaAmber else ChalkWhite,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}

@Composable
private fun TopTextPill(
    text: String,
    contentDescription: String,
    active: Boolean,
    onClick: () -> Unit,
    tag: String
) {
    Box(
        modifier = Modifier
            .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
            .semantics(mergeDescendants = true) {}
            .clickable(onClick = onClick)
            .testTag(tag),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = if (active) CinemaAmber.copy(alpha = 0.22f) else OpticalBlack.copy(alpha = 0.66f),
            border = BorderStroke(1.dp, if (active) CinemaAmber else HairlineOptical),
            modifier = Modifier.height(40.dp)
        ) {
            Box(
                modifier = Modifier.padding(horizontal = 10.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = text,
                    style = MaterialTheme.typography.labelMedium,
                    color = if (active) CinemaAmber else ChalkWhite
                )
            }
        }
    }
}

@Composable
private fun RecordingTallyBadge(durationMs: Long) {
    val totalSec = durationMs / 1000L
    val mins = totalSec / 60L
    val secs = totalSec % 60L
    val formatted = String.format(java.util.Locale.US, "%02d:%02d", mins, secs)

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = TallyCrimson.copy(alpha = 0.92f)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(ChalkWhite)
            )
            Text(
                text = "REC $formatted",
                style = MaterialTheme.typography.labelMedium,
                color = ChalkWhite
            )
        }
    }
}

@Composable
private fun CameraPermissionGate(
    onRequestPermissions: () -> Unit,
    onOpenColorLab: () -> Unit,
    onOpenStudioGallery: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(OpticalBlack)
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(28.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Surface(
            shape = CircleShape,
            color = CinemaAmber.copy(alpha = 0.14f),
            border = BorderStroke(1.5.dp, CinemaAmber),
            modifier = Modifier.size(84.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.Default.Videocam,
                    contentDescription = null,
                    tint = CinemaAmber,
                    modifier = Modifier.size(40.dp)
                )
            }
        }
        Spacer(Modifier.height(22.dp))
        Text(
            text = stringResource(R.string.permission_camera_title),
            style = MaterialTheme.typography.headlineMedium,
            color = ChalkWhite,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(10.dp))
        Text(
            text = stringResource(R.string.permission_camera_body),
            style = MaterialTheme.typography.bodyMedium,
            color = CoolTitanium,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(24.dp))
        Button(
            onClick = onRequestPermissions,
            colors = ButtonDefaults.buttonColors(containerColor = CinemaAmber, contentColor = OpticalBlack),
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp)
                .testTag("grant_camera_permission_button")
        ) {
            Text(stringResource(R.string.permission_grant_cta), style = MaterialTheme.typography.titleSmall)
        }
        Spacer(Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = GunmetalSurface,
                border = BorderStroke(1.dp, HairlineOptical),
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .clickable(onClick = onOpenColorLab)
            ) {
                Text(
                    text = "Open Color Lab",
                    style = MaterialTheme.typography.labelMedium,
                    color = OpticalCyan,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)
                )
            }
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = GunmetalSurface,
                border = BorderStroke(1.dp, HairlineOptical),
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .clickable(onClick = onOpenStudioGallery)
            ) {
                Text(
                    text = "Open Projects",
                    style = MaterialTheme.typography.labelMedium,
                    color = ChalkWhite,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)
                )
            }
        }
    }
}
