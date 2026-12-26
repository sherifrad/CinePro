package com.example.engine

import android.annotation.SuppressLint
import android.content.ContentValues
import android.content.Context
import android.graphics.ImageFormat
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.params.RggbChannelVector
import android.hardware.camera2.params.TonemapCurve
import android.media.MediaRecorder
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.MediaStore
import android.util.Log
import android.util.Range
import android.util.Size
import androidx.annotation.OptIn
import androidx.camera.camera2.interop.Camera2CameraControl
import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.camera2.interop.Camera2Interop
import androidx.camera.camera2.interop.CaptureRequestOptions
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.core.AspectRatio
import androidx.camera.core.Camera
import androidx.camera.core.CameraInfo
import androidx.camera.core.CameraSelector
import androidx.camera.core.DynamicRange
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.extensions.ExtensionMode
import androidx.camera.extensions.ExtensionsManager
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.FallbackStrategy
import androidx.camera.video.FileOutputOptions
import androidx.camera.video.MediaStoreOutputOptions
import androidx.camera.video.Quality
import androidx.camera.video.QualitySelector
import androidx.camera.video.Recorder
import androidx.camera.video.Recording
import androidx.camera.video.VideoCapture
import androidx.camera.video.VideoRecordEvent
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import com.example.data.model.CameraHardwareCapabilities
import com.example.data.model.CameraSessionState
import com.example.data.model.CaptureMode
import com.example.data.model.FlashOption
import com.example.data.model.HdrProfile
import com.example.data.model.HistogramData
import com.example.data.model.ManualCameraSettings
import com.example.data.model.PeakingOverlayData
import com.example.data.model.ReelPreset
import com.example.data.model.VideoAspect
import com.example.data.model.VideoCapabilitySnapshot
import com.example.data.model.VideoResolution
import com.example.security.InputSanitizer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

data class CapturedMediaResult(
    val mediaUri: String,
    val rawDngUri: String? = null,
    val fileName: String,
    val mediaType: String,
    val mimeType: String,
    val durationMs: Long = 0L,
    val resolution: String,
    val fps: Int = 0,
    val status: String = "OK",
    val errorCode: String? = null,
    val errorMessage: String? = null
)

class CameraEngine(private val context: Context) {
    private val capabilityReader = CameraCapabilityReader()
    @Volatile private var analysisExecutor: ExecutorService = Executors.newSingleThreadExecutor()
    private val mainExecutor = ContextCompat.getMainExecutor(context)
    private val mainHandler = Handler(Looper.getMainLooper())

    private var cameraProvider: ProcessCameraProvider? = null
    private var extensionsManager: ExtensionsManager? = null
    private val extensionsLoading = AtomicBoolean(false)
    private var camera: Camera? = null
    private var imageCapture: ImageCapture? = null
    private var videoCapture: VideoCapture<Recorder>? = null
    private var activeRecording: Recording? = null
    private var pendingRecordingStart: Runnable? = null
    private var boundAnalyzer: ImageAnalysis? = null
    internal var analyzerUnboundForPendingTake: Boolean = false

    private val frameAnalyzer = FrameAnalyzer()

    private val _thermalWarning = MutableStateFlow<String?>(null)
    val thermalWarning: StateFlow<String?> = _thermalWarning.asStateFlow()

    private val _sessionState = MutableStateFlow(CameraSessionState())
    val sessionState: StateFlow<CameraSessionState> = _sessionState.asStateFlow()

    @Volatile
    private var activeExtensionMode: Int = ExtensionMode.NONE

    @Volatile
    private var lastManualOverrideMask: Int = 0

    @Volatile
    private var lastAppliedEvIndex: Int? = null

    internal fun applySessionState(state: CameraSessionState) {
        activeExtensionMode = state.extensionMode
        _sessionState.value = state
    }

    internal fun ensureAnalysisExecutor(): ExecutorService {
        if (analysisExecutor.isShutdown || analysisExecutor.isTerminated) {
            analysisExecutor = Executors.newSingleThreadExecutor()
        }
        return analysisExecutor
    }

    private val powerManager = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
    private var thermalListenerRegistered = false
    private val thermalListener: Any? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        PowerManager.OnThermalStatusChangedListener { status ->
            val severe = status >= PowerManager.THERMAL_STATUS_SEVERE
            val moderate = status >= PowerManager.THERMAL_STATUS_MODERATE
            frameAnalyzer.setThermalThrottled(moderate)
            _thermalWarning.value = when {
                severe -> "THERMAL HIGH • Analysis Paused"
                moderate -> "WARM • Eco Telemetry"
                else -> null
            }
        }
    } else null

    private var onTelemetryUpdate: ((HistogramData, PeakingOverlayData) -> Unit)? = null
    private val telemetryForwarder: (HistogramData, PeakingOverlayData) -> Unit = { hist, peaking ->
        onTelemetryUpdate?.invoke(hist, peaking)
    }
    private var onCapabilitiesReady: ((CameraHardwareCapabilities) -> Unit)? = null
    private var onRecordingAudioLevel: ((Double) -> Unit)? = null
    private var onRecordingDuration: ((Long) -> Unit)? = null

    fun setCallbacks(
        onTelemetry: (HistogramData, PeakingOverlayData) -> Unit,
        onCapabilities: (CameraHardwareCapabilities) -> Unit,
        onAudioAmplitude: (Double) -> Unit,
        onDurationUpdate: (Long) -> Unit
    ) {
        onTelemetryUpdate = onTelemetry
        onCapabilitiesReady = onCapabilities
        onRecordingAudioLevel = onAudioAmplitude
        onRecordingDuration = onDurationUpdate
    }

    fun startThermalMonitoring() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && !thermalListenerRegistered) {
            val listener = thermalListener as? PowerManager.OnThermalStatusChangedListener ?: return
            runCatching {
                powerManager?.addThermalStatusListener(listener)
                thermalListenerRegistered = true
            }
        }
    }

    fun stopThermalMonitoring() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && thermalListenerRegistered) {
            val listener = thermalListener as? PowerManager.OnThermalStatusChangedListener ?: return
            runCatching {
                powerManager?.removeThermalStatusListener(listener)
                thermalListenerRegistered = false
            }
        }
    }

    fun updateAnalyzerFlags(settings: ManualCameraSettings, proHudExpanded: Boolean = frameAnalyzer.proHudExpanded) {
        frameAnalyzer.updateFlags(settings, proHudExpanded)
    }

    fun applyFlashModeInPlace(flashOption: FlashOption) {
        imageCapture?.flashMode = mapFlashMode(flashOption)
        camera?.cameraControl?.enableTorch(flashOption == FlashOption.TORCH)
    }

    @OptIn(ExperimentalCamera2Interop::class)
    fun bindCamera(
        lifecycleOwner: LifecycleOwner,
        previewView: PreviewView,
        lensFacing: Int,
        mode: CaptureMode,
        preset: ReelPreset,
        hdrProfile: HdrProfile,
        rawEnabled: Boolean,
        flashOption: FlashOption,
        manualSettings: ManualCameraSettings,
        highResEnabled: Boolean = false,
        proHudExpanded: Boolean = false,
        onError: (String) -> Unit
    ) {
        val providerFuture = ProcessCameraProvider.getInstance(context)
        providerFuture.addListener({
            try {
                val provider = providerFuture.get()
                cameraProvider = provider
                val selector = buildPreferredSelector(provider, lensFacing)

                if (extensionsManager == null && extensionsLoading.compareAndSet(false, true)) {
                    val extFuture = runCatching { ExtensionsManager.getInstanceAsync(context, provider) }.getOrNull()
                    if (extFuture != null) {
                        extFuture.addListener({
                            extensionsLoading.set(false)
                            val mgr = runCatching { extFuture.get() }.getOrNull()
                            extensionsManager = mgr
                            if (mgr != null) {
                                val resolvedExts = probeSupportedExtensions(mgr, selector)
                                val refreshedInfo = provider.availableCameraInfos.firstOrNull { camInfo ->
                                    selector.filter(listOf(camInfo)).isNotEmpty()
                                }
                                if (refreshedInfo != null) {
                                    onCapabilitiesReady?.invoke(
                                        inspectCapabilitiesFromInfo(refreshedInfo, lensFacing, resolvedExts)
                                    )
                                }
                            }
                        }, mainExecutor)
                    } else {
                        extensionsLoading.set(false)
                    }
                }

                val supportedExts = probeSupportedExtensions(extensionsManager, selector)
                val requestedExtMode = if (!mode.isVideo) {
                    resolveExtensionMode(mode, rawEnabled, supportedExts)
                } else {
                    ExtensionMode.NONE
                }
                val extSelectorResult = if (requestedExtMode != ExtensionMode.NONE && extensionsManager != null) {
                    runCatching {
                        extensionsManager!!.getExtensionEnabledCameraSelector(selector, requestedExtMode)
                    }.getOrNull()
                } else {
                    null
                }
                val activeExtMode = if (extSelectorResult != null) requestedExtMode else ExtensionMode.NONE
                val bindSelector = extSelectorResult ?: selector

                val selectedCameraInfo = provider.availableCameraInfos.firstOrNull { camInfo ->
                    selector.filter(listOf(camInfo)).isNotEmpty()
                }
                val preBindCaps = selectedCameraInfo?.let { inspectCapabilitiesFromInfo(it, lensFacing, supportedExts) }
                    ?: CameraHardwareCapabilities(supportedExtensions = supportedExts)
                onCapabilitiesReady?.invoke(preBindCaps)

                val previewBuilder = Preview.Builder()
                if (mode.isVideo) {
                    previewBuilder.setResolutionSelector(
                        ResolutionSelector.Builder()
                            .setAspectRatioStrategy(
                                AspectRatioStrategy(
                                    aspectRatioFor(preset.aspect),
                                    AspectRatioStrategy.FALLBACK_RULE_AUTO
                                )
                            )
                            .build()
                    )
                }
                applyCamera2SessionHints(previewBuilder, selectedCameraInfo, preset, mode)
                val preview = previewBuilder.build().apply {
                    surfaceProvider = previewView.surfaceProvider
                }

                val analyzer = ImageAnalysis.Builder()
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .build()
                    .apply {
                        setAnalyzer(ensureAnalysisExecutor()) { proxy ->
                            frameAnalyzer.analyze(proxy, telemetryForwarder)
                        }
                    }

                provider.unbindAll()
                boundAnalyzer = null
                lastManualOverrideMask = 0
                lastAppliedEvIndex = null

                var actuallyAttachedAnalyzer = false
                if (mode.isVideo) {
                    val videoSnapshot = selectedCameraInfo?.let { capabilityReader.readVideo(it) }
                        ?: VideoCapabilitySnapshot()
                    val qualitySelector = QualitySelector.fromOrderedList(
                        preferredQualitiesFor(preset.resolution, hasUhdSize(videoSnapshot.videoSizes)),
                        FallbackStrategy.lowerQualityOrHigherThan(Quality.HD)
                    )
                    val recorder = Recorder.Builder()
                        .setQualitySelector(qualitySelector)
                        .setTargetVideoEncodingBitRate(preset.bitrateBitsPerSecond)
                        .setAspectRatio(aspectRatioFor(preset.aspect))
                        .build()

                    val targetDynamicRange = selectDynamicRange(videoSnapshot, hdrProfile)
                    val videoBuilder = VideoCapture.Builder(recorder)
                        .setDynamicRange(targetDynamicRange)

                    val targetFpsRange = selectBestFpsRange(
                        videoSnapshot.fpsRanges,
                        preset.targetFps,
                        mode == CaptureMode.SLOW_MO
                    )
                    targetFpsRange?.let { fpsRange ->
                        videoBuilder.setTargetFrameRate(fpsRange)
                    }

                    videoCapture = videoBuilder.build()
                    imageCapture = null

                    // Avoid CameraX StreamSharing downgrading 1080p/4K to 720p when live peaking/zebra overlays are off.
                    val attachVideoAnalyzer = shouldAttachVideoAnalyzer(manualSettings, proHudExpanded)
                    camera = try {
                        if (attachVideoAnalyzer) {
                            provider.bindToLifecycle(
                                lifecycleOwner,
                                selector,
                                preview,
                                videoCapture,
                                analyzer
                            ).also { actuallyAttachedAnalyzer = true }
                        } else {
                            provider.bindToLifecycle(
                                lifecycleOwner,
                                selector,
                                preview,
                                videoCapture
                            ).also { actuallyAttachedAnalyzer = false }
                        }
                    } catch (videoErr: Exception) {
                        Log.w(TAG, "VideoCapture bind failed; fallback to Preview+VideoCapture: ${videoErr.message}")
                        provider.unbindAll()
                        try {
                            provider.bindToLifecycle(lifecycleOwner, selector, preview, videoCapture)
                                .also { actuallyAttachedAnalyzer = false }
                        } catch (videoOnlyErr: Exception) {
                            videoCapture = null
                            provider.unbindAll()
                            if (attachVideoAnalyzer) {
                                Log.w(TAG, "VideoCapture unavailable; fallback to Preview+Analyzer: ${videoOnlyErr.message}")
                                provider.bindToLifecycle(lifecycleOwner, selector, preview, analyzer)
                                    .also { actuallyAttachedAnalyzer = true }
                            } else {
                                Log.w(TAG, "VideoCapture unavailable; fallback to Preview only: ${videoOnlyErr.message}")
                                provider.bindToLifecycle(lifecycleOwner, selector, preview)
                                    .also { actuallyAttachedAnalyzer = false }
                            }
                        }
                    }
                    boundAnalyzer = if (actuallyAttachedAnalyzer) analyzer else null
                    camera?.let { bound ->
                        runCatching {
                            val videoCaps = Recorder.getVideoCapabilities(bound.cameraInfo)
                            val sdrQualities = videoCaps.getSupportedQualities(DynamicRange.SDR)
                            val hlgQualities = videoCaps.getSupportedQualities(DynamicRange.HLG_10_BIT)
                            val hdr10Qualities = videoCaps.getSupportedQualities(DynamicRange.HDR10_10_BIT)
                            val sdrProfiles = sdrQualities.flatMap { quality ->
                                videoCaps.getProfiles(quality, DynamicRange.SDR)?.videoProfiles.orEmpty()
                            }
                            val sizes16x9 = sdrProfiles
                                .map { it.resolution }
                                .filter { maxOf(it.width, it.height) * 9 == minOf(it.width, it.height) * 16 }
                                .distinct()
                                .joinToString(",") { "${it.width}x${it.height}" }
                            val fps = sdrProfiles.map { it.frameRate }.distinct().sorted().joinToString(",")
                            val cameraId = Camera2CameraInfo.from(bound.cameraInfo).cameraId
                            Log.i(
                                TAG,
                                "Video bind requested: preset=${preset.id} requested=${preset.resolutionLabel}@${preset.targetFps}fps/${hdrProfile.shortBadge} " +
                                    "cameraId=$cameraId actuallyAttachedAnalyzer=$actuallyAttachedAnalyzer " +
                                    "sdr=$sdrQualities hlg=$hlgQualities hdr10=$hdr10Qualities " +
                                    "sizes16x9=[$sizes16x9] fps=[$fps] " +
                                    "targetDr=$targetDynamicRange targetFps=$targetFpsRange bitrate=${preset.bitrateBitsPerSecond}"
                            )
                        }
                    }
                } else {
                    val captureBuilder = ImageCapture.Builder()
                        .setCaptureMode(
                            if (shouldMaximizePhotoQuality(mode, highResEnabled)) {
                                ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY
                            } else {
                                ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY
                            }
                        )
                        .setFlashMode(mapFlashMode(flashOption))

                    if (highResEnabled && mode == CaptureMode.PHOTO) {
                        captureBuilder.setResolutionSelector(
                            ResolutionSelector.Builder()
                                .setResolutionStrategy(ResolutionStrategy.HIGHEST_AVAILABLE_STRATEGY)
                                .build()
                        )
                    }

                    if (mode == CaptureMode.PORTRAIT && preBindCaps.supportsBokehSceneMode &&
                        activeExtMode == ExtensionMode.NONE &&
                        Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
                    ) {
                        val ext = Camera2Interop.Extender(captureBuilder)
                        ext.setCaptureRequestOption(
                            CaptureRequest.CONTROL_EXTENDED_SCENE_MODE,
                            CaptureRequest.CONTROL_EXTENDED_SCENE_MODE_BOKEH_STILL_CAPTURE
                        )
                    }

                    if (rawEnabled && preBindCaps.supportsRawDng && activeExtMode == ExtensionMode.NONE) {
                        runCatching {
                            captureBuilder.setOutputFormat(ImageCapture.OUTPUT_FORMAT_RAW_JPEG)
                        }
                    }

                    imageCapture = captureBuilder.build()
                    videoCapture = null

                    // Per CameraX Extensions rules: drop ImageAnalysis when a vendor extension selector is active.
                    var photoAnalyzerAttached = false
                    camera = try {
                        if (activeExtMode != ExtensionMode.NONE) {
                            provider.bindToLifecycle(
                                lifecycleOwner,
                                bindSelector,
                                preview,
                                imageCapture
                            )
                        } else {
                            provider.bindToLifecycle(
                                lifecycleOwner,
                                selector,
                                preview,
                                imageCapture,
                                analyzer
                            ).also { photoAnalyzerAttached = true }
                        }
                    } catch (photoErr: Exception) {
                        Log.w(TAG, "Photo bind failed (ext=$activeExtMode); retrying standard JPEG: ${photoErr.message}")
                        provider.unbindAll()
                        val fallbackCapture = ImageCapture.Builder()
                            .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                            .setFlashMode(mapFlashMode(flashOption))
                            .build()
                        imageCapture = fallbackCapture
                        provider.bindToLifecycle(
                            lifecycleOwner,
                            selector,
                            preview,
                            fallbackCapture,
                            analyzer
                        ).also { photoAnalyzerAttached = true }
                    }
                    boundAnalyzer = if (photoAnalyzerAttached) analyzer else null
                }

                camera?.let { bound ->
                    val caps = inspectCapabilitiesFromInfo(bound.cameraInfo, lensFacing, supportedExts)
                    onCapabilitiesReady?.invoke(caps)
                    bound.cameraControl.enableTorch(flashOption == FlashOption.TORCH)
                    if (activeExtMode == ExtensionMode.NONE) {
                        applyManualControls(manualSettings, caps)
                    }
                }

                applySessionState(
                    CameraSessionState(
                        isRecording = activeRecording != null,
                        extensionMode = activeExtMode,
                        manualControlsDisabledReason = manualControlsDisabledReasonFor(activeExtMode)
                    )
                )
            } catch (e: Exception) {
                Log.e(TAG, "Camera bind failed", e)
                boundAnalyzer = null
                applySessionState(CameraSessionState())
                onError("Camera unavailable: ${e.localizedMessage ?: "Check camera permissions."}")
            }
        }, mainExecutor)
    }

    @OptIn(ExperimentalCamera2Interop::class)
    private fun applyCamera2SessionHints(
        previewBuilder: Preview.Builder,
        cameraInfo: CameraInfo?,
        preset: ReelPreset,
        mode: CaptureMode
    ) {
        if (!mode.isVideo || cameraInfo == null) return
        val ext = Camera2Interop.Extender(previewBuilder)
        val c2Info = Camera2CameraInfo.from(cameraInfo)

        // Keep optical stabilization (OIS) on and leave digital EIS off to preserve full uncropped FOV and sharpness.
        val videoStabModes = c2Info.getCameraCharacteristic(
            CameraCharacteristics.CONTROL_AVAILABLE_VIDEO_STABILIZATION_MODES
        )
        if (videoStabModes?.contains(CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE_OFF) == true) {
            ext.setCaptureRequestOption(
                CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE,
                CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE_OFF
            )
        }

        val oisModes = c2Info.getCameraCharacteristic(
            CameraCharacteristics.LENS_INFO_AVAILABLE_OPTICAL_STABILIZATION
        )
        if (oisModes?.contains(CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE_ON) == true) {
            ext.setCaptureRequestOption(
                CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE,
                CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE_ON
            )
        }

        findBestFpsRange(cameraInfo, preset.targetFps, mode == CaptureMode.SLOW_MO)?.let { range ->
            ext.setCaptureRequestOption(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, range)
        }
    }

    @OptIn(ExperimentalCamera2Interop::class)
    private fun findBestFpsRange(
        cameraInfo: CameraInfo?,
        targetFps: Int,
        preferSlowMo: Boolean
    ): Range<Int>? {
        val info = cameraInfo ?: return null
        // CONTROL_AE_TARGET_FPS_RANGE must use CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES; VideoCapture.Builder.setTargetFrameRate uses videoSnapshot.fpsRanges.
        val available = Camera2CameraInfo.from(info)
            .getCameraCharacteristic(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES)
            ?.toList()
            ?: return null
        return selectBestFpsRange(available, targetFps, preferSlowMo)
    }

    @OptIn(ExperimentalCamera2Interop::class)
    private fun inspectCapabilitiesFromInfo(
        cameraInfo: CameraInfo,
        lensFacing: Int,
        supportedExtensions: List<String> = emptyList()
    ): CameraHardwareCapabilities =
        capabilityReader.read(cameraInfo, lensFacing, supportedExtensions)

    @OptIn(ExperimentalCamera2Interop::class)
    fun applyManualControls(settings: ManualCameraSettings, caps: CameraHardwareCapabilities) {
        updateAnalyzerFlags(settings)
        if (activeExtensionMode != ExtensionMode.NONE) return
        val boundCamera = camera ?: return
        val newMask = manualOverrideMask(settings)
        val clearedAny = (lastManualOverrideMask and newMask.inv()) != 0
        try {
            val c2Control = Camera2CameraControl.from(boundCamera.cameraControl)
            val evRange = boundCamera.cameraInfo.exposureState.exposureCompensationRange
            val clampedEv = settings.exposureCompensationIndex.coerceIn(evRange.lower, evRange.upper)

            if (newMask == 0) {
                if (clearedAny) {
                    c2Control.clearCaptureRequestOptions()
                }
                if (clampedEv != lastAppliedEvIndex) {
                    boundCamera.cameraControl.setExposureCompensationIndex(clampedEv)
                    lastAppliedEvIndex = clampedEv
                }
                lastManualOverrideMask = 0
                return
            }

            val optionsBuilder = CaptureRequestOptions.Builder()

            if ((newMask and OVERRIDE_AE) != 0) {
                optionsBuilder.setCaptureRequestOption(
                    CaptureRequest.CONTROL_AE_MODE,
                    CaptureRequest.CONTROL_AE_MODE_OFF
                )
                val safeIso = settings.isoValue.coerceIn(caps.isoRange.first, caps.isoRange.last)
                val safeShutter = settings.shutterSpeedNs.coerceIn(caps.shutterNsRange.first, caps.shutterNsRange.last)
                optionsBuilder.setCaptureRequestOption(CaptureRequest.SENSOR_SENSITIVITY, safeIso)
                optionsBuilder.setCaptureRequestOption(CaptureRequest.SENSOR_EXPOSURE_TIME, safeShutter)
            } else if (clampedEv != lastAppliedEvIndex) {
                boundCamera.cameraControl.setExposureCompensationIndex(clampedEv)
                lastAppliedEvIndex = clampedEv
            }

            if ((newMask and OVERRIDE_AF) != 0) {
                optionsBuilder.setCaptureRequestOption(
                    CaptureRequest.CONTROL_AF_MODE,
                    CaptureRequest.CONTROL_AF_MODE_OFF
                )
                val diopters = (settings.focusDistanceNormalized.coerceIn(0f, 1f)) * caps.minFocusDistance
                optionsBuilder.setCaptureRequestOption(CaptureRequest.LENS_FOCUS_DISTANCE, diopters)
            }

            if ((newMask and OVERRIDE_AWB) != 0) {
                optionsBuilder.setCaptureRequestOption(
                    CaptureRequest.CONTROL_AWB_MODE,
                    CaptureRequest.CONTROL_AWB_MODE_OFF
                )
                optionsBuilder.setCaptureRequestOption(
                    CaptureRequest.COLOR_CORRECTION_MODE,
                    CaptureRequest.COLOR_CORRECTION_MODE_TRANSFORM_MATRIX
                )
                optionsBuilder.setCaptureRequestOption(
                    CaptureRequest.COLOR_CORRECTION_GAINS,
                    kelvinToRggbGains(settings.whiteBalanceKelvin)
                )
            }

            // Pixel-style dual exposure shadow lift mapped via Camera2 contrast tone curve
            if ((newMask and OVERRIDE_TONEMAP) != 0) {
                val points = buildShadowLiftTonemapCurve(settings.shadowLift)
                val curve = TonemapCurve(points, points, points)
                optionsBuilder.setCaptureRequestOption(
                    CaptureRequest.TONEMAP_MODE,
                    CaptureRequest.TONEMAP_MODE_CONTRAST_CURVE
                )
                optionsBuilder.setCaptureRequestOption(CaptureRequest.TONEMAP_CURVE, curve)
            }

            // Clear stale manual keys only when a manual override just turned off
            if (clearedAny) {
                c2Control.clearCaptureRequestOptions()
            }
            c2Control.setCaptureRequestOptions(optionsBuilder.build())
            lastManualOverrideMask = newMask
        } catch (e: Exception) {
            Log.w(TAG, "Partial manual control fallback: ${e.message}")
        }
    }

    fun setZoomRatio(ratio: Float) {
        val bound = camera ?: return
        val state = bound.cameraInfo.zoomState.value ?: return
        bound.cameraControl.setZoomRatio(ratio.coerceIn(state.minZoomRatio, state.maxZoomRatio))
    }

    fun tapToFocus(previewView: PreviewView, x: Float, y: Float) {
        val bound = camera ?: return
        val factory = previewView.meteringPointFactory
        val point = factory.createPoint(x, y)
        val action = FocusMeteringAction.Builder(point, FocusMeteringAction.FLAG_AF or FocusMeteringAction.FLAG_AE)
            .setAutoCancelDuration(4, TimeUnit.SECONDS)
            .build()
        bound.cameraControl.startFocusAndMetering(action)
    }

    fun capturePhoto(
        projectName: String,
        rawEnabled: Boolean,
        supportsRaw: Boolean,
        onCaptured: (CapturedMediaResult) -> Unit,
        onError: (String) -> Unit
    ) {
        val capture = imageCapture ?: run {
            onError("Camera is still initializing.")
            return
        }
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val baseName = "CINEREEL_${stamp}"
        val safeProject = InputSanitizer.sanitizeFolderName(projectName, "Reel_Project")

        val jpegOptions = buildPhotoOutputOptions(
            fileName = "$baseName.jpg",
            mimeType = "image/jpeg",
            relativeSubPath = "DCIM/CineReelPro/$safeProject",
            projectFolder = safeProject
        )

        if (rawEnabled && supportsRaw) {
            val rawOptions = buildPhotoOutputOptions(
                fileName = "$baseName.dng",
                mimeType = "image/x-adobe-dng",
                relativeSubPath = "DCIM/CineReelPro/$safeProject/RAW",
                projectFolder = "$safeProject/RAW"
            )

            var savedJpegUri: String? = null
            var savedDngUri: String? = null
            var completedCount = 0
            var errorCount = 0
            val delivered = AtomicBoolean(false)

            fun deliverIfReady(force: Boolean = false) {
                if (!force && (savedJpegUri == null || savedDngUri == null) && completedCount + errorCount < 2) {
                    return
                }
                if (savedJpegUri == null && savedDngUri == null) {
                    if (force && delivered.compareAndSet(false, true)) {
                        onError("RAW+JPG capture failed.")
                    }
                    return
                }
                if (!delivered.compareAndSet(false, true)) return

                val hasRaw = !savedDngUri.isNullOrBlank()
                onCaptured(
                    CapturedMediaResult(
                        mediaUri = savedJpegUri ?: savedDngUri.orEmpty(),
                        rawDngUri = savedDngUri,
                        fileName = if (savedJpegUri != null) "$baseName.jpg" else "$baseName.dng",
                        mediaType = if (hasRaw) "RAW_PHOTO" else "PHOTO",
                        mimeType = if (savedJpegUri != null) "image/jpeg" else "image/x-adobe-dng",
                        resolution = if (hasRaw && savedJpegUri != null) "RAW DNG + Hi-Res JPG" else "Hi-Res Photo"
                    )
                )
            }

            val safetyTimeout = Runnable { deliverIfReady(force = true) }
            mainHandler.postDelayed(safetyTimeout, 3000L)

            val callback = object : ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(outputFileResults: ImageCapture.OutputFileResults) {
                    val uri = outputFileResults.savedUri?.toString().orEmpty()
                    val isRaw = outputFileResults.imageFormat == ImageFormat.RAW_SENSOR ||
                        uri.endsWith(".dng", ignoreCase = true) ||
                        uri.contains("dng", ignoreCase = true)
                    if (isRaw && savedDngUri == null) {
                        savedDngUri = uri
                    } else if (savedJpegUri == null) {
                        savedJpegUri = uri
                    } else if (savedDngUri == null) {
                        savedDngUri = uri
                    }
                    completedCount++
                    if (completedCount + errorCount >= 2 || (savedJpegUri != null && savedDngUri != null)) {
                        mainHandler.removeCallbacks(safetyTimeout)
                        deliverIfReady(force = true)
                    }
                }

                override fun onError(exception: ImageCaptureException) {
                    errorCount++
                    if (completedCount > 0) {
                        mainHandler.removeCallbacks(safetyTimeout)
                        deliverIfReady(force = true)
                    } else if (errorCount >= 2) {
                        mainHandler.removeCallbacks(safetyTimeout)
                        if (delivered.compareAndSet(false, true)) {
                            onError("RAW+JPG capture error: ${exception.localizedMessage}")
                        }
                    }
                }
            }

            try {
                // CameraX 1.5.0 signature: takePicture(rawOutputFileOptions, jpegOutputFileOptions, executor, callback)
                capture.takePicture(rawOptions, jpegOptions, mainExecutor, callback)
                return
            } catch (_: Exception) {
                mainHandler.removeCallbacks(safetyTimeout)
                // Fallback seamlessly to single JPEG if sensor rejects dual output
            }
        }

        capture.takePicture(
            jpegOptions,
            mainExecutor,
            object : ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(outputFileResults: ImageCapture.OutputFileResults) {
                    onCaptured(
                        CapturedMediaResult(
                            mediaUri = outputFileResults.savedUri?.toString().orEmpty(),
                            fileName = "$baseName.jpg",
                            mediaType = "PHOTO",
                            mimeType = "image/jpeg",
                            resolution = "Hi-Res Photo"
                        )
                    )
                }

                override fun onError(exception: ImageCaptureException) {
                    onError("Capture failed: ${exception.localizedMessage}")
                }
            }
        )
    }

    private fun buildPhotoOutputOptions(
        fileName: String,
        mimeType: String,
        relativeSubPath: String,
        projectFolder: String
    ): ImageCapture.OutputFileOptions {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
                put(MediaStore.Images.Media.RELATIVE_PATH, relativeSubPath)
            }
            ImageCapture.OutputFileOptions.Builder(
                context.contentResolver,
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                values
            ).build()
        } else {
            // API 24-28: save to app-private external DCIM dir (zero WRITE_EXTERNAL_STORAGE required)
            val baseDir = context.getExternalFilesDir(Environment.DIRECTORY_DCIM) ?: context.filesDir
            val folder = File(baseDir, "CineReelPro/$projectFolder").apply { mkdirs() }
            val outFile = File(folder, fileName)
            ImageCapture.OutputFileOptions.Builder(outFile).build()
        }
    }

    @SuppressLint("MissingPermission")
    fun startVideoRecording(
        projectName: String,
        preset: ReelPreset,
        hasAudioPermission: Boolean,
        onStarted: () -> Unit,
        onFinalized: (CapturedMediaResult) -> Unit,
        onError: (String) -> Unit
    ) {
        val capture = videoCapture ?: run {
            onError("Switch to VIDEO or SLOW-MO mode to record.")
            return
        }
        if (activeRecording != null || pendingRecordingStart != null) return

        boundAnalyzer?.let { analyzer ->
            boundAnalyzer = null
            runCatching {
                cameraProvider?.unbind(analyzer)
                analyzerUnboundForPendingTake = true
            }.onFailure { err ->
                Log.w(TAG, "Failed to unbind analyzer before recording: ${err.message}")
            }
        }
        frameAnalyzer.setRecordingActive(true)

        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val fileName = "REEL_${stamp}.mp4"
        val safeProject = InputSanitizer.sanitizeFolderName(projectName, "Reel_Project")

        var pending = try {
            val prepared = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                    put(MediaStore.MediaColumns.MIME_TYPE, "video/mp4")
                    put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/CineReelPro/$safeProject")
                }
                val outputOptions = MediaStoreOutputOptions.Builder(
                    context.contentResolver,
                    MediaStore.Video.Media.EXTERNAL_CONTENT_URI
                ).setContentValues(values).build()
                capture.output.prepareRecording(context, outputOptions)
            } else {
                // API 24-28: save to app-private external Movies dir (zero WRITE_EXTERNAL_STORAGE required)
                val baseDir = context.getExternalFilesDir(Environment.DIRECTORY_MOVIES) ?: context.filesDir
                val folder = File(baseDir, "CineReelPro/$safeProject").apply { mkdirs() }
                val outputOptions = FileOutputOptions.Builder(File(folder, fileName)).build()
                capture.output.prepareRecording(context, outputOptions)
            }
            if (hasAudioPermission) prepared.withAudioEnabled() else prepared
        } catch (t: Throwable) {
            Log.w(TAG, "prepareRecording failed: ${t.message}")
            recoverUnboundAnalyzer("prepareRecording failed")
            onError("Recording failed to start: ${t.localizedMessage ?: "error"}")
            return
        }

        val startPending = Runnable {
            pendingRecordingStart = null
            activeRecording = try {
                pending.start(mainExecutor) { event ->
                    when (event) {
                        is VideoRecordEvent.Start -> {
                            analyzerUnboundForPendingTake = false
                            frameAnalyzer.setRecordingActive(true)
                            _sessionState.update { it.copy(isRecording = true) }
                            onStarted()
                        }
                        is VideoRecordEvent.Status -> {
                            val stats = event.recordingStats
                            onRecordingDuration?.invoke(stats.recordedDurationNanos / 1_000_000L)
                            if (stats.audioStats.hasAudio()) {
                                onRecordingAudioLevel?.invoke(stats.audioStats.audioAmplitude)
                            }
                        }
                        is VideoRecordEvent.Finalize -> {
                            val wasRecording = _sessionState.value.isRecording
                            frameAnalyzer.setRecordingActive(false)
                            activeRecording = null
                            if (!wasRecording && analyzerUnboundForPendingTake) {
                                recoverUnboundAnalyzer("finalized before start")
                            } else {
                                _sessionState.update { it.copy(isRecording = false) }
                            }
                            val outputUri = event.outputResults.outputUri
                            val durationMs = event.recordingStats.recordedDurationNanos / 1_000_000L
                            if (event.hasError()) {
                                val causeMessage = event.cause?.localizedMessage?.takeIf { it.isNotBlank() }
                                val message = if (causeMessage != null) {
                                    "Recording stopped with error (${event.error}): $causeMessage"
                                } else {
                                    "Recording stopped with error (${event.error})."
                                }
                                if (outputUri != Uri.EMPTY && durationMs >= 500L) {
                                    onFinalized(
                                        CapturedMediaResult(
                                            mediaUri = outputUri.toString(),
                                            fileName = fileName,
                                            mediaType = "VIDEO",
                                            mimeType = "video/mp4",
                                            durationMs = durationMs,
                                            resolution = preset.resolutionLabel,
                                            fps = preset.targetFps,
                                            status = "FAILED",
                                            errorCode = event.error.toString(),
                                            errorMessage = message
                                        )
                                    )
                                } else {
                                    onError(message)
                                }
                            } else {
                                onFinalized(
                                    CapturedMediaResult(
                                        mediaUri = outputUri.toString(),
                                        fileName = fileName,
                                        mediaType = "VIDEO",
                                        mimeType = "video/mp4",
                                        durationMs = durationMs,
                                        resolution = preset.resolutionLabel,
                                        fps = preset.targetFps
                                    )
                                )
                            }
                        }
                    }
                }
            } catch (t: Throwable) {
                Log.w(TAG, "pending.start failed: ${t.message}")
                recoverUnboundAnalyzer("pending.start failed")
                onError("Recording failed to start: ${t.localizedMessage ?: "error"}")
                null
            }
        }
        pendingRecordingStart = startPending
        // Best-effort unconditional settle (not a CameraX readiness signal); CameraX exposes no callback for stream reconfiguration completion. If a device needs longer than 250ms, the take proceeds on the shared stream without failing.
        mainHandler.postDelayed(startPending, 250L)
    }

    internal fun recoverUnboundAnalyzer(reason: String) {
        if (!analyzerUnboundForPendingTake) return
        analyzerUnboundForPendingTake = false
        frameAnalyzer.setRecordingActive(false)
        Log.i(TAG, "Recovering unbound analyzer: $reason")
        _sessionState.update { it.copy(isRecording = false, analyzerRebindEpoch = it.analyzerRebindEpoch + 1) }
    }

    fun stopVideoRecording() {
        val cancelledPending = pendingRecordingStart != null
        pendingRecordingStart?.let { mainHandler.removeCallbacks(it) }
        pendingRecordingStart = null
        if (cancelledPending) {
            recoverUnboundAnalyzer("stopped during settle window")
        }
        frameAnalyzer.setRecordingActive(false)
        activeRecording?.stop()
        activeRecording = null
        _sessionState.update { it.copy(isRecording = false) }
    }

    private fun kelvinToRggbGains(kelvin: Int): RggbChannelVector {
        val temp = (kelvin.coerceIn(2500, 9000) / 100.0)
        val red = when {
            temp <= 66 -> 1.0f + ((66 - temp) / 40.0).toFloat() * 0.65f
            else -> (1.0f - ((temp - 66) / 35.0).toFloat() * 0.25f).coerceAtLeast(0.65f)
        }
        val blue = when {
            temp >= 66 -> 1.0f + ((temp - 66) / 30.0).toFloat() * 0.70f
            else -> (1.0f - ((66 - temp) / 45.0).toFloat() * 0.45f).coerceAtLeast(0.55f)
        }
        return RggbChannelVector(red.coerceIn(0.6f, 2.2f), 1.0f, 1.0f, blue.coerceIn(0.5f, 2.2f))
    }

    private fun mapFlashMode(option: FlashOption): Int = when (option) {
        FlashOption.OFF -> ImageCapture.FLASH_MODE_OFF
        FlashOption.AUTO -> ImageCapture.FLASH_MODE_AUTO
        FlashOption.ON, FlashOption.TORCH -> ImageCapture.FLASH_MODE_ON
    }

    fun unbind() {
        pendingRecordingStart?.let { mainHandler.removeCallbacks(it) }
        pendingRecordingStart = null
        analyzerUnboundForPendingTake = false
        cameraProvider?.unbindAll()
        boundAnalyzer = null
        frameAnalyzer.close()
        camera = null
        imageCapture = null
        videoCapture = null
        lastManualOverrideMask = 0
        lastAppliedEvIndex = null
        applySessionState(CameraSessionState())
    }

    fun release() {
        stopVideoRecording()
        stopThermalMonitoring()
        unbind()
        analysisExecutor.shutdown()
    }

    @OptIn(ExperimentalCamera2Interop::class)
    private fun buildPreferredSelector(
        provider: ProcessCameraProvider,
        lensFacing: Int
    ): CameraSelector {
        if (lensFacing != CameraSelector.LENS_FACING_BACK) {
            return CameraSelector.Builder().requireLensFacing(lensFacing).build()
        }
        val logicalBack = provider.availableCameraInfos.firstOrNull { info ->
            val c2 = Camera2CameraInfo.from(info)
            val facing = c2.getCameraCharacteristic(CameraCharacteristics.LENS_FACING)
            val caps = c2.getCameraCharacteristic(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES)
            facing == CameraCharacteristics.LENS_FACING_BACK &&
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.P &&
                caps?.contains(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_LOGICAL_MULTI_CAMERA) == true
        }
        return if (logicalBack != null) {
            CameraSelector.Builder()
                .addCameraFilter { candidates ->
                    candidates.filter { it == logicalBack }.ifEmpty { candidates }
                }
                .requireLensFacing(lensFacing)
                .build()
        } else {
            CameraSelector.Builder().requireLensFacing(lensFacing).build()
        }
    }

    companion object {
        private const val TAG = "CameraEngine"

        internal const val OVERRIDE_AE = 1
        internal const val OVERRIDE_AF = 2
        internal const val OVERRIDE_AWB = 4
        internal const val OVERRIDE_TONEMAP = 8

        internal fun manualOverrideMask(settings: ManualCameraSettings): Int {
            var mask = 0
            if (settings.isManualIso || settings.isManualShutter) mask = mask or OVERRIDE_AE
            if (settings.isManualFocus) mask = mask or OVERRIDE_AF
            if (settings.isManualWb) mask = mask or OVERRIDE_AWB
            if (abs(settings.shadowLift) > 0.04f) mask = mask or OVERRIDE_TONEMAP
            return mask
        }

        internal fun hasAnyManualOverride(settings: ManualCameraSettings): Boolean =
            manualOverrideMask(settings) != 0

        internal fun extensionLabelFor(mode: Int): String = when (mode) {
            ExtensionMode.NIGHT -> "NIGHT"
            ExtensionMode.BOKEH -> "BOKEH"
            ExtensionMode.HDR -> "HDR"
            ExtensionMode.AUTO -> "AUTO"
            else -> "NONE"
        }

        internal fun manualControlsDisabledReasonFor(extensionMode: Int): String? =
            if (extensionMode == ExtensionMode.NONE) {
                null
            } else {
                "Manual dials disabled during ${extensionLabelFor(extensionMode)} extension mode"
            }

        internal fun shouldAttachVideoAnalyzer(
            settings: ManualCameraSettings,
            proHudExpanded: Boolean
        ): Boolean =
            settings.focusPeakingEnabled ||
                settings.zebraEnabled ||
                (settings.histogramEnabled && proHudExpanded)

        internal fun shouldMaximizePhotoQuality(mode: CaptureMode, highResEnabled: Boolean): Boolean =
            mode == CaptureMode.NIGHT || mode == CaptureMode.PORTRAIT || (mode == CaptureMode.PHOTO && highResEnabled)

        internal fun selectBestFpsRange(
            available: List<Range<Int>>,
            targetFps: Int,
            preferSlowMo: Boolean
        ): Range<Int>? {
            if (available.isEmpty()) return null
            val desired = if (preferSlowMo) 60 else targetFps.coerceIn(24, 60)
            return available.firstOrNull { it.lower == desired && it.upper == desired }
                ?: available.firstOrNull { it.upper == desired }
                ?: available.firstOrNull { it.lower <= desired && desired <= it.upper }
                ?: available.minByOrNull { abs(it.lower - desired) + abs(it.upper - desired) }
        }

        internal fun selectDynamicRange(
            snapshot: VideoCapabilitySnapshot,
            requested: HdrProfile
        ): DynamicRange {
            if (!requested.is10Bit || !snapshot.supportsTenBit) return DynamicRange.SDR
            return when (requested) {
                HdrProfile.HDR10_CINEMA -> when {
                    snapshot.supportsHdr10Bit -> DynamicRange.HDR10_10_BIT
                    snapshot.supportsHlg10Bit -> DynamicRange.HLG_10_BIT
                    else -> DynamicRange.SDR
                }
                HdrProfile.HLG_10BIT, HdrProfile.CINE_LOG_FLAT -> when {
                    snapshot.supportsHlg10Bit -> DynamicRange.HLG_10_BIT
                    snapshot.supportsHdr10Bit -> DynamicRange.HDR10_10_BIT
                    else -> DynamicRange.SDR
                }
                else -> DynamicRange.SDR
            }
        }

        internal fun hasUhdSize(sizes: List<Size>): Boolean =
            sizes.any { maxOf(it.width, it.height) >= 3840 && minOf(it.width, it.height) >= 2160 }

        internal fun preferredQualitiesFor(
            resolution: VideoResolution,
            supports4k: Boolean
        ): List<Quality> = when (resolution) {
            VideoResolution.UHD -> if (supports4k) {
                listOf(Quality.UHD, Quality.FHD, Quality.HD, Quality.SD)
            } else {
                listOf(Quality.FHD, Quality.HD, Quality.SD)
            }
            VideoResolution.FHD -> listOf(Quality.FHD, Quality.HD, Quality.SD)
            VideoResolution.HD -> listOf(Quality.HD, Quality.SD)
            VideoResolution.SD -> listOf(Quality.SD)
        }

        // CameraX AspectRatio only defines RATIO_4_3 and RATIO_16_9; both presets encode a 16:9 stream and portrait framing currently depends on display rotation at bind time (no explicit target rotation listener yet).
        internal fun aspectRatioFor(aspect: VideoAspect): Int = when (aspect) {
            VideoAspect.PORTRAIT_9_16, VideoAspect.LANDSCAPE_16_9 -> AspectRatio.RATIO_16_9
        }

        internal fun resolveExtensionMode(
            mode: CaptureMode,
            rawEnabled: Boolean,
            supportedExtensions: List<String>
        ): Int {
            if (rawEnabled) return ExtensionMode.NONE
            return when (mode) {
                CaptureMode.NIGHT -> if ("NIGHT" in supportedExtensions) ExtensionMode.NIGHT else ExtensionMode.NONE
                CaptureMode.PORTRAIT -> if ("BOKEH" in supportedExtensions) ExtensionMode.BOKEH else ExtensionMode.NONE
                else -> ExtensionMode.NONE
            }
        }

        private fun probeSupportedExtensions(
            manager: ExtensionsManager?,
            selector: CameraSelector
        ): List<String> {
            val mgr = manager ?: return emptyList()
            val candidates = listOf(
                "NIGHT" to ExtensionMode.NIGHT,
                "BOKEH" to ExtensionMode.BOKEH,
                "HDR" to ExtensionMode.HDR,
                "AUTO" to ExtensionMode.AUTO
            )
            return candidates.mapNotNull { (label, mode) ->
                val available = runCatching { mgr.isExtensionAvailable(selector, mode) }.getOrDefault(false)
                if (available) label else null
            }
        }

        internal fun buildLensPills(minZoom: Float, maxZoom: Float, isBack: Boolean): List<Float> = buildList {
            if (minZoom <= 0.75f && isBack) add(0.6f)
            add(1.0f)
            if (maxZoom >= 2.0f) add(2.0f)
            if (maxZoom >= 4.0f && isBack) add(4.0f)
        }

        /**
         * Returns interleaved (x, y) pairs for Camera2 TonemapCurve.
         * Positive shadowLift lifts dark midtones smoothly; negative deepens shadows.
         */
        internal fun buildShadowLiftTonemapCurve(shadowLift: Float): FloatArray {
            val lift = shadowLift.coerceIn(-1f, 1f)
            val xs = floatArrayOf(0f, 0.25f, 0.50f, 0.75f, 1f)
            val result = FloatArray(xs.size * 2)
            for (i in xs.indices) {
                val x = xs[i]
                // Smooth bump weighted toward shadows (peaks near x = 0.25..0.33)
                val weight = x * (1f - x) * (1f - x) * 6.75f
                val y = (x + lift * 0.18f * weight).coerceIn(0f, 1f)
                result[i * 2] = x
                result[i * 2 + 1] = y
            }
            return result
        }
    }
}
