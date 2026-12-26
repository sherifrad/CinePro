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
import androidx.annotation.OptIn
import androidx.camera.camera2.interop.Camera2CameraControl
import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.camera2.interop.Camera2Interop
import androidx.camera.camera2.interop.CaptureRequestOptions
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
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
import com.example.data.model.CaptureMode
import com.example.data.model.FlashOption
import com.example.data.model.HdrProfile
import com.example.data.model.HistogramData
import com.example.data.model.ManualCameraSettings
import com.example.data.model.PeakingOverlayData
import com.example.data.model.ReelPreset
import com.example.security.InputSanitizer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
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
    private val analysisExecutor = Executors.newSingleThreadExecutor()
    private val mainExecutor = ContextCompat.getMainExecutor(context)
    private val mainHandler = Handler(Looper.getMainLooper())

    private var cameraProvider: ProcessCameraProvider? = null
    private var extensionsManager: ExtensionsManager? = null
    private val extensionsLoading = AtomicBoolean(false)
    private var camera: Camera? = null
    private var imageCapture: ImageCapture? = null
    private var videoCapture: VideoCapture<Recorder>? = null
    private var activeRecording: Recording? = null

    @Volatile
    private var peakingEnabledFlag = false
    @Volatile
    private var peakingSensitivityFlag = 0.55f
    @Volatile
    private var zebraEnabledFlag = false
    @Volatile
    private var histogramEnabledFlag = true
    @Volatile
    private var proHudExpandedFlag = false
    @Volatile
    private var recordingActiveFlag = false
    @Volatile
    private var thermalThrottledFlag = false
    @Volatile
    private var lastAnalysisTimestamp = 0L

    // Reusable scratch buffers to avoid per-frame GC allocation churn on 4K60 shoots
    private val lumaBinsScratch = IntArray(32)
    private val rBinsScratch = IntArray(32)
    private val gBinsScratch = IntArray(32)
    private val bBinsScratch = IntArray(32)
    private val edgeScratch = FloatArray(900)
    private val zebraScratch = FloatArray(400)

    private val _thermalWarning = MutableStateFlow<String?>(null)
    val thermalWarning: StateFlow<String?> = _thermalWarning.asStateFlow()

    private val powerManager = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
    private var thermalListenerRegistered = false
    private val thermalListener: Any? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        PowerManager.OnThermalStatusChangedListener { status ->
            val severe = status >= PowerManager.THERMAL_STATUS_SEVERE
            val moderate = status >= PowerManager.THERMAL_STATUS_MODERATE
            thermalThrottledFlag = moderate
            _thermalWarning.value = when {
                severe -> "THERMAL HIGH • Analysis Paused"
                moderate -> "WARM • Eco Telemetry"
                else -> null
            }
        }
    } else null

    private var onTelemetryUpdate: ((HistogramData, PeakingOverlayData) -> Unit)? = null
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

    fun updateAnalyzerFlags(settings: ManualCameraSettings, proHudExpanded: Boolean = proHudExpandedFlag) {
        peakingEnabledFlag = settings.focusPeakingEnabled
        peakingSensitivityFlag = settings.focusPeakingSensitivity
        zebraEnabledFlag = settings.zebraEnabled
        histogramEnabledFlag = settings.histogramEnabled
        proHudExpandedFlag = proHudExpanded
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
                applyCamera2SessionHints(previewBuilder, selectedCameraInfo, preset, mode)
                val preview = previewBuilder.build().apply {
                    surfaceProvider = previewView.surfaceProvider
                }

                val analyzer = ImageAnalysis.Builder()
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .build()
                    .apply {
                        setAnalyzer(analysisExecutor) { proxy ->
                            analyzeFrame(proxy)
                        }
                    }

                provider.unbindAll()

                if (mode.isVideo) {
                    val preferredQualities = if (preset.resolutionLabel.contains("4K") && preBindCaps.supports4kVideo) {
                        listOf(Quality.UHD, Quality.FHD, Quality.HD, Quality.SD)
                    } else {
                        listOf(Quality.FHD, Quality.HD, Quality.SD)
                    }
                    val qualitySelector = QualitySelector.fromOrderedList(
                        preferredQualities,
                        FallbackStrategy.lowerQualityOrHigherThan(Quality.HD)
                    )
                    val recorder = Recorder.Builder()
                        .setQualitySelector(qualitySelector)
                        .build()

                    val targetDynamicRange = resolveDynamicRange(selectedCameraInfo, hdrProfile, preBindCaps.supports10BitHdr)
                    val videoBuilder = VideoCapture.Builder(recorder)
                        .setDynamicRange(targetDynamicRange)

                    findBestFpsRange(selectedCameraInfo, preset.targetFps, mode == CaptureMode.SLOW_MO)?.let { fpsRange ->
                        videoBuilder.setTargetFrameRate(fpsRange)
                    }

                    videoCapture = videoBuilder.build()
                    imageCapture = null

                    camera = try {
                        provider.bindToLifecycle(
                            lifecycleOwner,
                            selector,
                            preview,
                            videoCapture,
                            analyzer
                        )
                    } catch (videoErr: Exception) {
                        Log.w(TAG, "VideoCapture+Analyzer bind fallback to Preview+VideoCapture: ${videoErr.message}")
                        provider.unbindAll()
                        try {
                            provider.bindToLifecycle(lifecycleOwner, selector, preview, videoCapture)
                        } catch (videoOnlyErr: Exception) {
                            Log.w(TAG, "VideoCapture unavailable; fallback to Preview+Analyzer: ${videoOnlyErr.message}")
                            videoCapture = null
                            provider.unbindAll()
                            provider.bindToLifecycle(lifecycleOwner, selector, preview, analyzer)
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
                            )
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
                        )
                    }
                }

                camera?.let { bound ->
                    val caps = inspectCapabilitiesFromInfo(bound.cameraInfo, lensFacing, supportedExts)
                    onCapabilitiesReady?.invoke(caps)
                    bound.cameraControl.enableTorch(flashOption == FlashOption.TORCH)
                    if (activeExtMode == ExtensionMode.NONE) {
                        applyManualControls(manualSettings, caps)
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "Camera bind failed", e)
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

        val videoStabModes = c2Info.getCameraCharacteristic(
            CameraCharacteristics.CONTROL_AVAILABLE_VIDEO_STABILIZATION_MODES
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            videoStabModes?.contains(CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE_PREVIEW_STABILIZATION) == true
        ) {
            ext.setCaptureRequestOption(
                CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE,
                CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE_PREVIEW_STABILIZATION
            )
        } else if (videoStabModes?.contains(CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE_ON) == true) {
            ext.setCaptureRequestOption(
                CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE,
                CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE_ON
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
        val available = Camera2CameraInfo.from(info)
            .getCameraCharacteristic(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES)
            ?: return null
        if (available.isEmpty()) return null
        val desired = if (preferSlowMo) 60 else targetFps.coerceIn(24, 60)
        return available.firstOrNull { it.lower == desired && it.upper == desired }
            ?: available.firstOrNull { it.upper == desired }
            ?: available.minByOrNull { abs(it.lower - desired) + abs(it.upper - desired) }
    }

    private fun resolveDynamicRange(
        cameraInfo: CameraInfo?,
        requested: HdrProfile,
        hardwareSupports10Bit: Boolean
    ): DynamicRange {
        if (!requested.is10Bit || !hardwareSupports10Bit || cameraInfo == null) {
            return DynamicRange.SDR
        }
        return try {
            val supported = cameraInfo.querySupportedDynamicRanges(
                setOf(DynamicRange.HLG_10_BIT, DynamicRange.HDR10_10_BIT, DynamicRange.SDR)
            )
            when (requested) {
                HdrProfile.HDR10_CINEMA -> when {
                    supported.contains(DynamicRange.HDR10_10_BIT) -> DynamicRange.HDR10_10_BIT
                    supported.contains(DynamicRange.HLG_10_BIT) -> DynamicRange.HLG_10_BIT
                    else -> DynamicRange.SDR
                }
                HdrProfile.HLG_10BIT, HdrProfile.CINE_LOG_FLAT -> when {
                    supported.contains(DynamicRange.HLG_10_BIT) -> DynamicRange.HLG_10_BIT
                    supported.contains(DynamicRange.HDR10_10_BIT) -> DynamicRange.HDR10_10_BIT
                    else -> DynamicRange.SDR
                }
                else -> DynamicRange.SDR
            }
        } catch (_: Exception) {
            DynamicRange.SDR
        }
    }

    @OptIn(ExperimentalCamera2Interop::class)
    private fun inspectCapabilitiesFromInfo(
        cameraInfo: CameraInfo,
        lensFacing: Int,
        supportedExtensions: List<String> = emptyList()
    ): CameraHardwareCapabilities {
        val c2Info = Camera2CameraInfo.from(cameraInfo)
        val capsArray = c2Info.getCameraCharacteristic(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES)
        val supportsRaw = capsArray?.contains(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_RAW) == true

        val supportsTenBitHardware = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            capsArray?.contains(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_DYNAMIC_RANGE_TEN_BIT) == true
        } else {
            false
        }

        val isoRangeObj = c2Info.getCameraCharacteristic(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE)
        val isoRange = if (isoRangeObj != null) {
            isoRangeObj.lower.coerceAtLeast(50)..isoRangeObj.upper.coerceAtMost(12800)
        } else {
            50..3200
        }

        val exposureRangeObj = c2Info.getCameraCharacteristic(CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE)
        val shutterRange = if (exposureRangeObj != null) {
            exposureRangeObj.lower.coerceAtLeast(100_000L)..exposureRangeObj.upper.coerceAtMost(2_000_000_000L)
        } else {
            125_000L..1_000_000_000L
        }

        val minFocus = c2Info.getCameraCharacteristic(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE) ?: 10f
        val oisModes = c2Info.getCameraCharacteristic(CameraCharacteristics.LENS_INFO_AVAILABLE_OPTICAL_STABILIZATION)
        val supportsOis = oisModes?.contains(CameraCharacteristics.LENS_OPTICAL_STABILIZATION_MODE_ON) == true

        // Read real sensor resolution, aperture, and 4K video support from CameraCharacteristics
        val streamMap = c2Info.getCameraCharacteristic(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
        val maxJpegSize = streamMap?.getOutputSizes(ImageFormat.JPEG)
            ?.maxByOrNull { it.width.toLong() * it.height.toLong() }
        val maxMp = maxJpegSize?.let {
            ((it.width.toLong() * it.height.toLong()) / 1_000_000.0).roundToInt()
        }
        val videoSizes = streamMap?.getOutputSizes(MediaRecorder::class.java)
        val supports4kVideo = videoSizes?.any {
            max(it.width, it.height) >= 3840 && min(it.width, it.height) >= 2160
        } ?: false

        val supportsLogicalMultiCam = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            capsArray?.contains(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_LOGICAL_MULTI_CAMERA) == true
        } else {
            false
        }

        val maxResSize = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            c2Info.getCameraCharacteristic(CameraCharacteristics.SENSOR_INFO_PIXEL_ARRAY_SIZE_MAXIMUM_RESOLUTION)
        } else {
            null
        }
        val maxResMp = maxResSize?.let {
            ((it.width.toLong() * it.height.toLong()) / 1_000_000.0).roundToInt()
        }
        val supportsMaxRes200Mp = (maxResMp ?: 0) >= 150
        val maxResLabel = maxResMp?.takeIf { it > 0 }?.let { "${it}MP Max-Res" }

        val supportsBokehSceneMode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            c2Info.getCameraCharacteristic(CameraCharacteristics.CONTROL_AVAILABLE_EXTENDED_SCENE_MODE_CAPABILITIES)
                ?.any { it.mode == CaptureRequest.CONTROL_EXTENDED_SCENE_MODE_BOKEH_STILL_CAPTURE } == true
        } else {
            false
        }

        val apertures = c2Info.getCameraCharacteristic(CameraCharacteristics.LENS_INFO_AVAILABLE_APERTURES)
        val apertureLabel = apertures?.firstOrNull()?.let { String.format(Locale.US, "f/%.1f", it) }

        val zoomState = cameraInfo.zoomState.value
        val minZoom = zoomState?.minZoomRatio ?: 1.0f
        val maxZoom = zoomState?.maxZoomRatio ?: 8.0f

        val pills = buildLensPills(
            minZoom = minZoom,
            maxZoom = maxZoom,
            isBack = lensFacing == CameraSelector.LENS_FACING_BACK
        )

        val modelName = Build.MODEL ?: "Android"
        val facingText = if (lensFacing == CameraSelector.LENS_FACING_FRONT) "Front" else "Main"
        val sensorLabel = buildList {
            if (maxResMp != null && maxResMp > 0) add("${maxResMp}MP")
            else if (maxMp != null && maxMp > 0) add("${maxMp}MP")
            add(facingText)
            if (apertureLabel != null) add(apertureLabel)
            if (supportsOis) add("OIS")
            if (supportsLogicalMultiCam) add("Multi-Cam")
        }.joinToString(" ").ifBlank { "$modelName Camera2" }

        return CameraHardwareCapabilities(
            deviceModel = modelName,
            sensorLabel = sensorLabel,
            supportsRawDng = supportsRaw,
            supports10BitHdr = supportsTenBitHardware,
            supportsOis = supportsOis,
            supports4kVideo = supports4kVideo,
            supportsMaxRes200Mp = supportsMaxRes200Mp,
            maxResLabel = maxResLabel,
            supportsLogicalMultiCam = supportsLogicalMultiCam,
            supportsBokehSceneMode = supportsBokehSceneMode,
            supportedExtensions = supportedExtensions,
            isoRange = isoRange,
            shutterNsRange = shutterRange,
            minFocusDistance = minFocus.coerceAtLeast(1f),
            minZoomRatio = minZoom,
            maxZoomRatio = maxZoom,
            availableLensPills = pills
        )
    }

    @OptIn(ExperimentalCamera2Interop::class)
    fun applyManualControls(settings: ManualCameraSettings, caps: CameraHardwareCapabilities) {
        updateAnalyzerFlags(settings)
        val boundCamera = camera ?: return
        try {
            val c2Control = Camera2CameraControl.from(boundCamera.cameraControl)
            val optionsBuilder = CaptureRequestOptions.Builder()

            if (settings.isManualIso || settings.isManualShutter) {
                optionsBuilder.setCaptureRequestOption(
                    CaptureRequest.CONTROL_AE_MODE,
                    CaptureRequest.CONTROL_AE_MODE_OFF
                )
                val safeIso = settings.isoValue.coerceIn(caps.isoRange.first, caps.isoRange.last)
                val safeShutter = settings.shutterSpeedNs.coerceIn(caps.shutterNsRange.first, caps.shutterNsRange.last)
                optionsBuilder.setCaptureRequestOption(CaptureRequest.SENSOR_SENSITIVITY, safeIso)
                optionsBuilder.setCaptureRequestOption(CaptureRequest.SENSOR_EXPOSURE_TIME, safeShutter)
            } else {
                optionsBuilder.setCaptureRequestOption(
                    CaptureRequest.CONTROL_AE_MODE,
                    CaptureRequest.CONTROL_AE_MODE_ON
                )
                val evRange = boundCamera.cameraInfo.exposureState.exposureCompensationRange
                val clampedEv = settings.exposureCompensationIndex.coerceIn(evRange.lower, evRange.upper)
                boundCamera.cameraControl.setExposureCompensationIndex(clampedEv)
            }

            if (settings.isManualFocus) {
                optionsBuilder.setCaptureRequestOption(
                    CaptureRequest.CONTROL_AF_MODE,
                    CaptureRequest.CONTROL_AF_MODE_OFF
                )
                val diopters = (settings.focusDistanceNormalized.coerceIn(0f, 1f)) * caps.minFocusDistance
                optionsBuilder.setCaptureRequestOption(CaptureRequest.LENS_FOCUS_DISTANCE, diopters)
            } else {
                optionsBuilder.setCaptureRequestOption(
                    CaptureRequest.CONTROL_AF_MODE,
                    CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_VIDEO
                )
            }

            if (settings.isManualWb) {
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
            } else {
                optionsBuilder.setCaptureRequestOption(
                    CaptureRequest.CONTROL_AWB_MODE,
                    CaptureRequest.CONTROL_AWB_MODE_AUTO
                )
                optionsBuilder.setCaptureRequestOption(
                    CaptureRequest.COLOR_CORRECTION_MODE,
                    CaptureRequest.COLOR_CORRECTION_MODE_FAST
                )
            }

            // Pixel-style dual exposure shadow lift mapped via Camera2 contrast tone curve
            if (abs(settings.shadowLift) > 0.04f) {
                val points = buildShadowLiftTonemapCurve(settings.shadowLift)
                val curve = TonemapCurve(points, points, points)
                optionsBuilder.setCaptureRequestOption(
                    CaptureRequest.TONEMAP_MODE,
                    CaptureRequest.TONEMAP_MODE_CONTRAST_CURVE
                )
                optionsBuilder.setCaptureRequestOption(CaptureRequest.TONEMAP_CURVE, curve)
            } else {
                optionsBuilder.setCaptureRequestOption(
                    CaptureRequest.TONEMAP_MODE,
                    CaptureRequest.TONEMAP_MODE_FAST
                )
            }

            // Clear stale manual keys (gains, exposure time, sensitivity) before applying fresh options
            c2Control.clearCaptureRequestOptions()
            c2Control.setCaptureRequestOptions(optionsBuilder.build())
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
        if (activeRecording != null) return

        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val fileName = "REEL_${stamp}.mp4"
        val safeProject = InputSanitizer.sanitizeFolderName(projectName, "Reel_Project")

        var pending = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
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

        if (hasAudioPermission) {
            pending = pending.withAudioEnabled()
        }

        activeRecording = pending.start(mainExecutor) { event ->
            when (event) {
                is VideoRecordEvent.Start -> {
                    recordingActiveFlag = true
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
                    recordingActiveFlag = false
                    activeRecording = null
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
    }

    fun stopVideoRecording() {
        recordingActiveFlag = false
        activeRecording?.stop()
        activeRecording = null
    }

    private fun analyzeFrame(image: ImageProxy) {
        val wantHistogram = histogramEnabledFlag && proHudExpandedFlag && !recordingActiveFlag
        val wantPeaking = peakingEnabledFlag
        val wantZebra = zebraEnabledFlag
        if (!wantHistogram && !wantPeaking && !wantZebra) {
            image.close()
            return
        }

        val minIntervalMs = when {
            thermalThrottledFlag -> 240L
            recordingActiveFlag -> 160L
            else -> 95L
        }
        val now = System.currentTimeMillis()
        if (now - lastAnalysisTimestamp < minIntervalMs) {
            image.close()
            return
        }
        lastAnalysisTimestamp = now

        try {
            val yPlane = image.planes[0]
            val uPlane = image.planes.getOrNull(1)
            val vPlane = image.planes.getOrNull(2)
            val yBuffer = yPlane.buffer
            val yRowStride = yPlane.rowStride
            val width = image.width
            val height = image.height

            val stepX = max(8, width / 60)
            val stepY = max(8, height / 60)

            lumaBinsScratch.fill(0)
            rBinsScratch.fill(0)
            gBinsScratch.fill(0)
            bBinsScratch.fill(0)
            var totalSamples = 0
            var overexposedSamples = 0
            var edgeCount = 0
            var zebraCount = 0

            val edgeThreshold = ((1.15f - peakingSensitivityFlag) * 95f).toInt().coerceIn(22, 95)
            val uBuffer = uPlane?.buffer
            val vBuffer = vPlane?.buffer
            val uvRowStride = uPlane?.rowStride ?: 0
            val uvPixelStride = uPlane?.pixelStride ?: 1
            val isRotatedPortrait = image.imageInfo.rotationDegrees == 90 || image.imageInfo.rotationDegrees == 270

            var y = stepY
            while (y < height - stepY) {
                var x = stepX
                while (x < width - stepX) {
                    val idx = y * yRowStride + x
                    if (idx < yBuffer.limit()) {
                        val luma = yBuffer.get(idx).toInt() and 0xFF
                        totalSamples++
                        if (luma >= 242) {
                            overexposedSamples++
                            if (wantZebra && zebraCount + 1 < zebraScratch.size) {
                                zebraScratch[zebraCount++] = if (isRotatedPortrait) 1f - (y.toFloat() / height) else x.toFloat() / width
                                zebraScratch[zebraCount++] = if (isRotatedPortrait) x.toFloat() / width else y.toFloat() / height
                            }
                        }

                        if (wantHistogram) {
                            lumaBinsScratch[min(31, luma / 8)]++
                            if (uBuffer != null && vBuffer != null) {
                                val uvIdx = (y / 2) * uvRowStride + (x / 2) * uvPixelStride
                                if (uvIdx < uBuffer.limit() && uvIdx < vBuffer.limit()) {
                                    val u = (uBuffer.get(uvIdx).toInt() and 0xFF) - 128
                                    val v = (vBuffer.get(uvIdx).toInt() and 0xFF) - 128
                                    val r = (luma + (1.402f * v)).toInt().coerceIn(0, 255)
                                    val g = (luma - (0.344f * u) - (0.714f * v)).toInt().coerceIn(0, 255)
                                    val b = (luma + (1.772f * u)).toInt().coerceIn(0, 255)
                                    rBinsScratch[min(31, r / 8)]++
                                    gBinsScratch[min(31, g / 8)]++
                                    bBinsScratch[min(31, b / 8)]++
                                }
                            }
                        }

                        if (wantPeaking && edgeCount + 1 < edgeScratch.size) {
                            val leftIdx = y * yRowStride + (x - stepX)
                            val rightIdx = y * yRowStride + (x + stepX)
                            val topIdx = (y - stepY) * yRowStride + x
                            val botIdx = (y + stepY) * yRowStride + x
                            if (leftIdx >= 0 && rightIdx < yBuffer.limit() && topIdx >= 0 && botIdx < yBuffer.limit()) {
                                val gx = abs((yBuffer.get(rightIdx).toInt() and 0xFF) - (yBuffer.get(leftIdx).toInt() and 0xFF))
                                val gy = abs((yBuffer.get(botIdx).toInt() and 0xFF) - (yBuffer.get(topIdx).toInt() and 0xFF))
                                if (gx + gy > edgeThreshold) {
                                    val normX = if (isRotatedPortrait) 1f - (y.toFloat() / height) else x.toFloat() / width
                                    val normY = if (isRotatedPortrait) x.toFloat() / width else y.toFloat() / height
                                    edgeScratch[edgeCount++] = normX.coerceIn(0f, 1f)
                                    edgeScratch[edgeCount++] = normY.coerceIn(0f, 1f)
                                }
                            }
                        }
                    }
                    x += stepX
                }
                y += stepY
            }

            // Normalize RGB channels together and Luma independently so bright luma spikes don't crush RGB curves
            val maxLumaBin = max(1, lumaBinsScratch.maxOrNull() ?: 1)
            val maxRgbBin = max(
                1,
                maxOf(
                    rBinsScratch.maxOrNull() ?: 1,
                    gBinsScratch.maxOrNull() ?: 1,
                    bBinsScratch.maxOrNull() ?: 1
                )
            )
            val histogram = if (wantHistogram) {
                HistogramData(
                    red = List(32) { (rBinsScratch[it].toFloat() / maxRgbBin).coerceIn(0f, 1f) },
                    green = List(32) { (gBinsScratch[it].toFloat() / maxRgbBin).coerceIn(0f, 1f) },
                    blue = List(32) { (bBinsScratch[it].toFloat() / maxRgbBin).coerceIn(0f, 1f) },
                    luma = List(32) { (lumaBinsScratch[it].toFloat() / maxLumaBin).coerceIn(0f, 1f) },
                    overexposedPercent = if (totalSamples > 0) (overexposedSamples * 100f / totalSamples) else 0f
                )
            } else {
                HistogramData()
            }

            val peakingData = PeakingOverlayData(
                width = width,
                height = height,
                edgePoints = edgeScratch.copyOf(edgeCount),
                zebraBlocks = zebraScratch.copyOf(zebraCount)
            )
            onTelemetryUpdate?.invoke(histogram, peakingData)
        } catch (_: Exception) {
            // Skip dropped frame safely
        } finally {
            image.close()
        }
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

    fun release() {
        stopVideoRecording()
        stopThermalMonitoring()
        cameraProvider?.unbindAll()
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

        internal fun shouldMaximizePhotoQuality(mode: CaptureMode, highResEnabled: Boolean): Boolean =
            mode == CaptureMode.NIGHT || mode == CaptureMode.PORTRAIT || (mode == CaptureMode.PHOTO && highResEnabled)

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
