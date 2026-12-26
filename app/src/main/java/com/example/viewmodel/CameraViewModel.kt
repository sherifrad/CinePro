package com.example.viewmodel

import androidx.camera.core.CameraSelector
import androidx.camera.view.PreviewView
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.local.LutProfileEntity
import com.example.data.local.MediaTakeEntity
import com.example.data.local.ProjectEntity
import com.example.data.local.StudioSettings
import com.example.data.local.TeleprompterScriptEntity
import com.example.data.model.AudioMonitorState
import com.example.data.model.CameraHardwareCapabilities
import com.example.data.model.CameraSessionState
import com.example.data.model.CaptureMode
import com.example.data.model.FlashOption
import com.example.data.model.FocusPeakingColor
import com.example.data.model.HdrProfile
import com.example.data.model.HistogramData
import com.example.data.model.ManualCameraSettings
import com.example.data.model.PeakingOverlayData
import com.example.data.model.ProParameter
import com.example.data.model.ReelPreset
import com.example.data.model.ReelPresets
import com.example.data.model.SafeZoneType
import com.example.data.model.formatShutterSpeed
import com.example.data.repository.StudioRepository
import androidx.core.net.toUri
import com.example.engine.AudioMonitorEngine
import com.example.engine.CameraEngine
import com.example.engine.CapturedMediaResult
import com.example.engine.HorizonSensorEngine
import com.example.engine.LutColorEngine
import com.example.engine.MediaProbe
import com.example.engine.MediaProbeResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

data class CameraUiState(
    val captureMode: CaptureMode = CaptureMode.PHOTO,
    val lensFacing: Int = CameraSelector.LENS_FACING_BACK,
    val zoomRatio: Float = 1.0f,
    val flashOption: FlashOption = FlashOption.OFF,
    val timerSeconds: Int = 0,
    val countdownRemaining: Int = 0,
    val isProHudExpanded: Boolean = false,
    val selectedProParameter: ProParameter = ProParameter.SHUTTER,
    val manualSettings: ManualCameraSettings = ManualCameraSettings(),
    val activePreset: ReelPreset = ReelPresets.all.first(),
    val hdrProfile: HdrProfile = ReelPresets.all.first().hdrProfile,
    val safeZone: SafeZoneType = ReelPresets.all.first().safeZone,
    val activeLutId: Long? = null,
    val lutIntensity: Float = 0.85f,
    val isRecording: Boolean = false,
    val showTeleprompter: Boolean = false,
    val teleprompterScrolling: Boolean = false,
    val selectedScriptId: Long? = null,
    val showScriptEditorSheet: Boolean = false,
    val showPresetSheet: Boolean = false,
    val showAudioRackSheet: Boolean = false,
    val showHardwareInfoSheet: Boolean = false,
    val hardwareCapabilities: CameraHardwareCapabilities = CameraHardwareCapabilities(),
    val statusToast: String? = null
)

class CameraViewModel(
    private val repository: StudioRepository,
    val cameraEngine: CameraEngine,
    val audioMonitorEngine: AudioMonitorEngine,
    val horizonSensorEngine: HorizonSensorEngine,
    private val lutColorEngine: LutColorEngine? = null,
    private val mediaProbe: MediaProbe? = null
) : ViewModel() {

    private val _uiState = MutableStateFlow(CameraUiState())
    val uiState: StateFlow<CameraUiState> = _uiState.asStateFlow()

    val settings: StateFlow<StudioSettings> = repository.settings.stateIn(
        viewModelScope, SharingStarted.WhileSubscribed(5000), StudioSettings()
    )

    val activeProject: StateFlow<ProjectEntity?> = repository.activeProject.stateIn(
        viewModelScope, SharingStarted.WhileSubscribed(5000), null
    )

    val latestTake: StateFlow<MediaTakeEntity?> = repository.latestTake.stateIn(
        viewModelScope, SharingStarted.WhileSubscribed(5000), null
    )

    val lutProfiles: StateFlow<List<LutProfileEntity>> = repository.lutProfiles.stateIn(
        viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList()
    )

    val scripts: StateFlow<List<TeleprompterScriptEntity>> = repository.scripts.stateIn(
        viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList()
    )

    // Isolated high-frequency / transient leaf flows to avoid root viewfinder recompositions
    private val _histogramFlow = MutableStateFlow(HistogramData())
    val histogramFlow: StateFlow<HistogramData> = _histogramFlow.asStateFlow()

    private val _peakingFlow = MutableStateFlow(PeakingOverlayData())
    val peakingFlow: StateFlow<PeakingOverlayData> = _peakingFlow.asStateFlow()

    private val _recordingDurationMs = MutableStateFlow(0L)
    val recordingDurationMs: StateFlow<Long> = _recordingDurationMs.asStateFlow()

    private val _shutterFlashPulse = MutableStateFlow(false)
    val shutterFlashPulse: StateFlow<Boolean> = _shutterFlashPulse.asStateFlow()

    val audioState: StateFlow<AudioMonitorState> = audioMonitorEngine.state
    val rollDegrees: StateFlow<Float> = horizonSensorEngine.rollDegrees
    val thermalWarning: StateFlow<String?> = cameraEngine.thermalWarning
    val sessionState: StateFlow<CameraSessionState> = cameraEngine.sessionState

    private var countdownJob: Job? = null

    init {
        cameraEngine.setCallbacks(
            onTelemetry = { hist, peaking ->
                _histogramFlow.value = hist
                _peakingFlow.value = peaking
            },
            onCapabilities = { caps ->
                _uiState.update { it.copy(hardwareCapabilities = caps) }
            },
            onAudioAmplitude = { amp ->
                audioMonitorEngine.feedRecordingAmplitude(amp)
            },
            onDurationUpdate = { durationMs ->
                _recordingDurationMs.value = durationMs
            }
        )
        viewModelScope.launch {
            cameraEngine.sessionState.collect { session ->
                _uiState.update { it.copy(isRecording = session.isRecording) }
            }
        }
    }

    fun unbindCamera() {
        cameraEngine.unbind()
    }

    fun bindCamera(lifecycleOwner: LifecycleOwner, previewView: PreviewView) {
        val state = _uiState.value
        val curSettings = settings.value
        cameraEngine.bindCamera(
            lifecycleOwner = lifecycleOwner,
            previewView = previewView,
            lensFacing = state.lensFacing,
            mode = state.captureMode,
            preset = state.activePreset,
            hdrProfile = state.hdrProfile,
            rawEnabled = curSettings.rawDngEnabled,
            flashOption = state.flashOption,
            manualSettings = state.manualSettings,
            highResEnabled = curSettings.highResPhotoEnabled,
            proHudExpanded = state.isProHudExpanded,
            onError = { msg -> postToast(msg) }
        )
    }

    fun startSensorsAndAudio(hasAudioPermission: Boolean) {
        horizonSensorEngine.start()
        cameraEngine.startThermalMonitoring()
        audioMonitorEngine.startMonitoring(viewModelScope, hasAudioPermission)
    }

    fun stopSensorsAndAudio() {
        horizonSensorEngine.stop()
        cameraEngine.stopThermalMonitoring()
        audioMonitorEngine.stopMonitoring()
    }

    fun setCaptureMode(mode: CaptureMode) {
        if (_uiState.value.isRecording) return
        _uiState.update { it.copy(captureMode = mode) }
    }

    fun toggleLensFacing() {
        if (_uiState.value.isRecording) return
        _uiState.update { state ->
            val next = if (state.lensFacing == CameraSelector.LENS_FACING_BACK) {
                CameraSelector.LENS_FACING_FRONT
            } else {
                CameraSelector.LENS_FACING_BACK
            }
            state.copy(lensFacing = next, zoomRatio = 1.0f)
        }
    }

    fun setZoomRatio(ratio: Float) {
        val caps = _uiState.value.hardwareCapabilities
        val clamped = ratio.coerceIn(caps.minZoomRatio, caps.maxZoomRatio)
        _uiState.update { it.copy(zoomRatio = clamped) }
        cameraEngine.setZoomRatio(clamped)
    }

    fun scaleZoomBy(zoomFactor: Float) {
        if (zoomFactor == 1f || zoomFactor.isNaN() || zoomFactor.isInfinite()) return
        val state = _uiState.value
        val caps = state.hardwareCapabilities
        val next = (state.zoomRatio * zoomFactor).coerceIn(caps.minZoomRatio, caps.maxZoomRatio)
        _uiState.update { it.copy(zoomRatio = next) }
        cameraEngine.setZoomRatio(next)
    }

    fun cycleFlashOption() {
        val updated = _uiState.updateAndGet { state ->
            val values = FlashOption.entries
            val nextFlash = values[(values.indexOf(state.flashOption) + 1) % values.size]
            state.copy(flashOption = nextFlash)
        }
        // Apply side-effect cleanly outside StateFlow.update CAS loop
        cameraEngine.applyFlashModeInPlace(updated.flashOption)
    }

    fun cycleTimer() {
        _uiState.update { state ->
            val next = when (state.timerSeconds) {
                0 -> 3
                3 -> 10
                else -> 0
            }
            state.copy(timerSeconds = next)
        }
    }

    fun toggleProHud() {
        val updated = _uiState.updateAndGet { state ->
            state.copy(isProHudExpanded = !state.isProHudExpanded)
        }
        cameraEngine.updateAnalyzerFlags(updated.manualSettings, updated.isProHudExpanded)
    }

    fun selectProParameter(param: ProParameter) {
        val updated = _uiState.updateAndGet { state ->
            state.copy(selectedProParameter = param, isProHudExpanded = true)
        }
        cameraEngine.updateAnalyzerFlags(updated.manualSettings, true)
    }

    fun updateManualShutter(shutterNs: Long) {
        updateManual { it.copy(isManualShutter = true, shutterSpeedNs = shutterNs) }
    }

    fun updateManualIso(iso: Int) {
        updateManual { it.copy(isManualIso = true, isoValue = iso) }
    }

    fun updateManualFocus(normalized: Float) {
        updateManual { it.copy(isManualFocus = true, focusDistanceNormalized = normalized) }
    }

    fun updateManualWb(kelvin: Int) {
        updateManual { it.copy(isManualWb = true, whiteBalanceKelvin = kelvin) }
    }

    fun resetParameterToAuto(param: ProParameter) {
        updateManual { cur ->
            when (param) {
                ProParameter.SHUTTER -> cur.copy(isManualShutter = false)
                ProParameter.ISO -> cur.copy(isManualIso = false)
                ProParameter.FOCUS -> cur.copy(isManualFocus = false)
                ProParameter.WB -> cur.copy(isManualWb = false)
                ProParameter.PEAKING -> cur.copy(focusPeakingEnabled = false)
                ProParameter.LUT -> cur
            }
        }
        if (param == ProParameter.LUT) {
            _uiState.update { it.copy(activeLutId = null) }
        }
    }

    fun setExposureCompensation(index: Int) {
        val current = _uiState.value.manualSettings
        if (index == current.exposureCompensationIndex) return
        val hadManualExposure = current.isManualIso || current.isManualShutter
        updateManual { it.copy(exposureCompensationIndex = index, isManualIso = false, isManualShutter = false) }
        if (hadManualExposure) {
            postToast("Switched ISO/Shutter to AUTO for EV adjustment")
        }
    }

    fun setShadowLift(lift: Float) {
        updateManual { it.copy(shadowLift = lift.coerceIn(-1f, 1f)) }
    }

    fun toggleFocusPeaking() {
        updateManual { it.copy(focusPeakingEnabled = !it.focusPeakingEnabled) }
    }

    fun setFocusPeakingColor(color: FocusPeakingColor) {
        updateManual { it.copy(focusPeakingColor = color, focusPeakingEnabled = true) }
    }

    fun setFocusPeakingSensitivity(sensitivity: Float) {
        updateManual { it.copy(focusPeakingSensitivity = sensitivity.coerceIn(0.15f, 0.95f), focusPeakingEnabled = true) }
    }

    fun toggleZebra() {
        updateManual { it.copy(zebraEnabled = !it.zebraEnabled) }
    }

    fun toggleHistogram() {
        updateManual { it.copy(histogramEnabled = !it.histogramEnabled) }
    }

    private fun updateManual(transform: (ManualCameraSettings) -> ManualCameraSettings) {
        val committed = _uiState.updateAndGet { state ->
            state.copy(manualSettings = transform(state.manualSettings))
        }
        // Apply Camera2 manual controls strictly outside the CAS retry loop
        cameraEngine.applyManualControls(committed.manualSettings, committed.hardwareCapabilities)
    }

    fun applyReelPreset(preset: ReelPreset) {
        _uiState.update {
            it.copy(
                activePreset = preset,
                hdrProfile = preset.hdrProfile,
                safeZone = preset.safeZone,
                captureMode = CaptureMode.VIDEO,
                showPresetSheet = false
            )
        }
        postToast("Preset active: ${preset.title}")
    }

    fun setHdrProfile(profile: HdrProfile) {
        _uiState.update { it.copy(hdrProfile = profile) }
    }

    fun setSafeZone(zone: SafeZoneType) {
        _uiState.update { it.copy(safeZone = zone) }
    }

    fun applyLut(lutId: Long?, intensity: Float? = null) {
        _uiState.update { state ->
            state.copy(
                activeLutId = lutId,
                lutIntensity = intensity ?: state.lutIntensity
            )
        }
    }

    fun setLutIntensity(intensity: Float) {
        _uiState.update { it.copy(lutIntensity = intensity.coerceIn(0f, 1f)) }
    }

    fun toggleRawDng() {
        viewModelScope.launch {
            val next = !settings.value.rawDngEnabled
            repository.preferences.setRawDng(next)
            postToast(if (next) "RAW DNG + JPEG capture enabled" else "JPEG-only photo mode")
        }
    }

    fun toggleHighResPhoto() {
        viewModelScope.launch {
            val next = repository.preferences.toggleHighResPhoto()
            postToast(if (next) "High-res photo capture enabled" else "Standard photo resolution")
        }
    }

    fun toggleGridOverlay() {
        viewModelScope.launch {
            repository.preferences.setGridOverlay(!settings.value.gridOverlayEnabled)
        }
    }

    fun toggleHorizonLeveler() {
        viewModelScope.launch {
            repository.preferences.setHorizonLeveler(!settings.value.horizonLevelerEnabled)
        }
    }

    // Teleprompter controls
    fun toggleTeleprompter() {
        _uiState.update { state ->
            val defaultId = state.selectedScriptId ?: scripts.value.firstOrNull()?.id
            state.copy(
                showTeleprompter = !state.showTeleprompter,
                selectedScriptId = defaultId,
                teleprompterScrolling = false
            )
        }
    }

    fun toggleTeleprompterScrolling() {
        _uiState.update { it.copy(teleprompterScrolling = !it.teleprompterScrolling) }
    }

    fun selectScript(scriptId: Long) {
        _uiState.update { it.copy(selectedScriptId = scriptId, showTeleprompter = true) }
    }

    fun saveScript(script: TeleprompterScriptEntity) {
        viewModelScope.launch {
            val id = repository.saveScript(script.copy(updatedAt = System.currentTimeMillis()))
            _uiState.update { it.copy(selectedScriptId = id, showScriptEditorSheet = false, showTeleprompter = true) }
        }
    }

    fun deleteScript(scriptId: Long) {
        viewModelScope.launch { repository.deleteScript(scriptId) }
    }

    fun setShowScriptEditorSheet(show: Boolean) = _uiState.update { it.copy(showScriptEditorSheet = show) }
    fun setShowPresetSheet(show: Boolean) = _uiState.update { it.copy(showPresetSheet = show) }
    fun setShowAudioRackSheet(show: Boolean) {
        if (show) audioMonitorEngine.refreshInputDevices()
        _uiState.update { it.copy(showAudioRackSheet = show) }
    }
    fun setShowHardwareInfoSheet(show: Boolean) = _uiState.update { it.copy(showHardwareInfoSheet = show) }

    // Capture trigger (tapping shutter during countdown cancels timer instead of double-shooting)
    fun onPrimaryCaptureClick(hasAudioPermission: Boolean) {
        val state = _uiState.value
        if (state.isRecording) {
            stopVideoRecording(hasAudioPermission)
            return
        }
        if (countdownJob?.isActive == true || state.countdownRemaining > 0) {
            countdownJob?.cancel()
            countdownJob = null
            _uiState.update { it.copy(countdownRemaining = 0) }
            postToast("Timer cancelled")
            return
        }
        if (state.timerSeconds > 0) {
            countdownJob = viewModelScope.launch {
                try {
                    for (sec in state.timerSeconds downTo 1) {
                        _uiState.update { it.copy(countdownRemaining = sec) }
                        delay(1000L)
                    }
                    _uiState.update { it.copy(countdownRemaining = 0) }
                    countdownJob = null
                    executeCaptureNow(hasAudioPermission)
                } finally {
                    _uiState.update { it.copy(countdownRemaining = 0) }
                }
            }
        } else {
            executeCaptureNow(hasAudioPermission)
        }
    }

    private fun executeCaptureNow(hasAudioPermission: Boolean) {
        val state = _uiState.value
        val project = activeProject.value
        val projectId = project?.id ?: 1L
        val projectName = project?.name ?: "Reel Production 01"
        val activeLutName = lutProfiles.value.firstOrNull { it.id == state.activeLutId }?.name ?: "Rec.709 Natural"
        val lensLabel = String.format(java.util.Locale.US, "%.1f×", state.zoomRatio)
        val shutterLabel = if (state.manualSettings.isManualShutter) {
            formatShutterSpeed(state.manualSettings.shutterSpeedNs)
        } else "AUTO"
        val isoVal = if (state.manualSettings.isManualIso) state.manualSettings.isoValue else 0

        if (state.captureMode.isVideo) {
            audioMonitorEngine.pauseForVideoRecording()
            _recordingDurationMs.value = 0L
            cameraEngine.startVideoRecording(
                projectName = projectName,
                preset = state.activePreset,
                hasAudioPermission = hasAudioPermission,
                onStarted = {
                    val activeScript = scripts.value.firstOrNull { it.id == _uiState.value.selectedScriptId }
                    val autoScroll = _uiState.value.showTeleprompter && (activeScript?.autoStartOnRecord == true)
                    _uiState.update {
                        it.copy(
                            teleprompterScrolling = if (autoScroll) true else it.teleprompterScrolling
                        )
                    }
                },
                onFinalized = { result ->
                    _uiState.update { it.copy(teleprompterScrolling = false) }
                    _recordingDurationMs.value = 0L
                    audioMonitorEngine.resumeAfterVideoRecording(viewModelScope, hasAudioPermission)
                    viewModelScope.launch {
                        val baseEntity = mapCapturedResultToTakeEntity(
                            result = result,
                            projectId = projectId,
                            requestedResolution = state.activePreset.resolutionLabel,
                            requestedFps = state.activePreset.targetFps,
                            requestedHdr = state.hdrProfile.shortBadge,
                            iso = isoVal,
                            shutterDisplay = shutterLabel,
                            lensLabel = lensLabel,
                            lutName = activeLutName,
                            audioSource = audioMonitorEngine.selectedDeviceLabel()
                        )
                        val probeEngine = mediaProbe
                        val shouldProbe = result.status == "OK" && probeEngine != null
                        val toastMessage = if (result.status == "FAILED") {
                            "Recording error saved: ${result.errorMessage ?: "error"}"
                        } else if (settings.value.autoBackupEnabled) {
                            "Reel saved to $projectName & queued for Drive backup"
                        } else {
                            "Reel saved to $projectName"
                        }
                        persistAndProbeTake(
                            baseEntity = baseEntity,
                            shouldProbe = shouldProbe,
                            record = { repository.recordCapturedTake(it) },
                            onPersisted = { postToast(toastMessage) },
                            probe = if (shouldProbe) {
                                {
                                    withContext(Dispatchers.IO) {
                                        probeEngine.probeVideo(result.mediaUri.toUri())
                                    }
                                }
                            } else {
                                null
                            },
                            updateProbe = { repository.updateTakeProbeMetadata(it) }
                        )
                    }
                },
                onError = { err ->
                    _uiState.update { it.copy(teleprompterScrolling = false) }
                    _recordingDurationMs.value = 0L
                    audioMonitorEngine.resumeAfterVideoRecording(viewModelScope, hasAudioPermission)
                    postToast(err)
                    if (!isPreconditionError(err)) {
                        viewModelScope.launch {
                            repository.recordCapturedTake(
                                buildFailedTakeEntity(
                                    projectId = projectId,
                                    mediaType = "VIDEO",
                                    mimeType = "video/mp4",
                                    requestedResolution = state.activePreset.resolutionLabel,
                                    requestedFps = state.activePreset.targetFps,
                                    requestedHdr = state.hdrProfile.shortBadge,
                                    iso = isoVal,
                                    shutterDisplay = shutterLabel,
                                    lensLabel = lensLabel,
                                    lutName = activeLutName,
                                    errorMessage = err
                                )
                            )
                        }
                    }
                }
            )
        } else {
            triggerShutterFlash()
            cameraEngine.capturePhoto(
                projectName = projectName,
                rawEnabled = settings.value.rawDngEnabled,
                supportsRaw = state.hardwareCapabilities.supportsRawDng,
                onCaptured = { result ->
                    viewModelScope.launch {
                        val activeLut = lutProfiles.value.firstOrNull { it.id == state.activeLutId }
                        val bakeResult = if (result.status != "FAILED" && activeLut != null && lutColorEngine != null &&
                            state.lutIntensity > 0.02f && result.mimeType == "image/jpeg"
                        ) {
                            runCatching {
                                lutColorEngine.bakeLutIntoImageUriDetailed(
                                    imageUri = result.mediaUri.toUri(),
                                    colorMatrixCsv = activeLut.colorMatrixCsv,
                                    intensity = state.lutIntensity
                                )
                            }.getOrDefault(LutColorEngine.BakeResult.FAILED)
                        } else {
                            LutColorEngine.BakeResult.NO_OP
                        }
                        val baked = bakeResult == LutColorEngine.BakeResult.APPLIED
                        val baseEntity = mapCapturedResultToTakeEntity(
                            result = result,
                            projectId = projectId,
                            requestedResolution = state.activePreset.resolutionLabel,
                            requestedFps = state.activePreset.targetFps,
                            requestedHdr = state.hdrProfile.shortBadge,
                            iso = isoVal,
                            shutterDisplay = shutterLabel,
                            lensLabel = lensLabel,
                            lutName = if (baked) activeLutName else "Rec.709 Natural",
                            audioSource = "None"
                        )
                        val probeEngine = mediaProbe
                        val shouldProbe = result.status == "OK" && probeEngine != null
                        val toastMessage = if (result.status == "FAILED") {
                            "Recording error saved: ${result.errorMessage ?: "error"}"
                        } else {
                            val label = when {
                                bakeResult == LutColorEngine.BakeResult.FAILED && result.rawDngUri != null -> "RAW DNG + JPG saved (LUT bake failed)"
                                bakeResult == LutColorEngine.BakeResult.FAILED -> "Photo saved (LUT bake failed)"
                                bakeResult == LutColorEngine.BakeResult.SKIPPED_RESOLUTION && result.rawDngUri != null -> "RAW DNG + JPG saved (LUT not baked at this resolution)"
                                bakeResult == LutColorEngine.BakeResult.SKIPPED_RESOLUTION -> "Photo saved (LUT not baked at this resolution)"
                                result.rawDngUri != null && baked -> "RAW DNG + LUT JPG saved"
                                result.rawDngUri != null -> "RAW DNG + JPG saved"
                                baked -> "LUT JPG saved"
                                else -> "Photo saved"
                            }
                            "$label to $projectName"
                        }
                        persistAndProbeTake(
                            baseEntity = baseEntity,
                            shouldProbe = shouldProbe,
                            record = { repository.recordCapturedTake(it) },
                            onPersisted = { postToast(toastMessage) },
                            probe = if (shouldProbe) {
                                {
                                    withContext(Dispatchers.IO) {
                                        probeEngine.probePhoto(result.mediaUri.toUri())
                                    }
                                }
                            } else {
                                null
                            },
                            updateProbe = { repository.updateTakeProbeMetadata(it) }
                        )
                    }
                },
                onError = { err ->
                    postToast(err)
                    if (!isPreconditionError(err)) {
                        viewModelScope.launch {
                            repository.recordCapturedTake(
                                buildFailedTakeEntity(
                                    projectId = projectId,
                                    mediaType = "PHOTO",
                                    mimeType = "image/jpeg",
                                    requestedResolution = state.activePreset.resolutionLabel,
                                    requestedFps = state.activePreset.targetFps,
                                    requestedHdr = state.hdrProfile.shortBadge,
                                    iso = isoVal,
                                    shutterDisplay = shutterLabel,
                                    lensLabel = lensLabel,
                                    lutName = activeLutName,
                                    errorMessage = err
                                )
                            )
                        }
                    }
                }
            )
        }
    }

    private fun stopVideoRecording(hasAudioPermission: Boolean) {
        cameraEngine.stopVideoRecording()
        _uiState.update { it.copy(teleprompterScrolling = false) }
        audioMonitorEngine.resumeAfterVideoRecording(viewModelScope, hasAudioPermission)
    }

    private fun triggerShutterFlash() {
        viewModelScope.launch {
            _shutterFlashPulse.value = true
            delay(130L)
            _shutterFlashPulse.value = false
        }
    }

    fun postToast(message: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(statusToast = message) }
            delay(2800L)
            _uiState.update { cur -> if (cur.statusToast == message) cur.copy(statusToast = null) else cur }
        }
    }

    override fun onCleared() {
        countdownJob?.cancel()
        super.onCleared()
    }

    companion object {
        internal fun mapCapturedResultToTakeEntity(
            result: CapturedMediaResult,
            projectId: Long,
            requestedResolution: String,
            requestedFps: Int,
            requestedHdr: String,
            iso: Int,
            shutterDisplay: String,
            lensLabel: String,
            lutName: String,
            audioSource: String
        ): MediaTakeEntity {
            val isVideo = result.mediaType == "VIDEO"
            return MediaTakeEntity(
                projectId = projectId,
                mediaStoreUri = result.mediaUri,
                rawDngUri = result.rawDngUri,
                fileName = result.fileName,
                mediaType = result.mediaType,
                mimeType = result.mimeType,
                durationMs = result.durationMs,
                resolution = result.resolution,
                fps = result.fps,
                hdrProfile = requestedHdr,
                iso = iso,
                shutterDisplay = shutterDisplay,
                lensLabel = lensLabel,
                lutName = lutName,
                audioSource = audioSource,
                status = result.status,
                errorCode = result.errorCode,
                errorMessage = result.errorMessage,
                requestedResolution = if (isVideo) requestedResolution else "",
                requestedFps = if (isVideo) requestedFps else 0,
                requestedHdr = if (isVideo) requestedHdr else ""
            )
        }

        internal fun buildFailedTakeEntity(
            projectId: Long,
            mediaType: String,
            mimeType: String,
            requestedResolution: String,
            requestedFps: Int,
            requestedHdr: String,
            iso: Int,
            shutterDisplay: String,
            lensLabel: String,
            lutName: String,
            errorMessage: String,
            timestampMs: Long = System.currentTimeMillis()
        ): MediaTakeEntity {
            val isVideo = mediaType == "VIDEO"
            return MediaTakeEntity(
                projectId = projectId,
                mediaStoreUri = "",
                fileName = "FAILED_$timestampMs",
                mediaType = mediaType,
                mimeType = mimeType,
                resolution = "Unverified",
                fps = 0,
                hdrProfile = "Unverified",
                iso = iso,
                shutterDisplay = shutterDisplay,
                lensLabel = lensLabel,
                lutName = lutName,
                audioSource = if (mediaType == "VIDEO") "Unverified" else "None",
                status = "FAILED",
                errorMessage = errorMessage,
                requestedResolution = if (isVideo) requestedResolution else "",
                requestedFps = if (isVideo) requestedFps else 0,
                requestedHdr = if (isVideo) requestedHdr else ""
            )
        }

        internal suspend fun persistAndProbeTake(
            baseEntity: MediaTakeEntity,
            shouldProbe: Boolean,
            record: suspend (MediaTakeEntity) -> Long,
            onPersisted: () -> Unit,
            probe: (suspend () -> MediaProbeResult)?,
            updateProbe: suspend (MediaTakeEntity) -> Unit
        ): Long {
            val initialEntity = baseEntity.copy(
                resolution = "Unverified",
                fps = 0,
                hdrProfile = "Unverified",
                audioSource = if (baseEntity.mediaType == "VIDEO") "Unverified" else "None"
            )
            val takeId = record(initialEntity)
            onPersisted()
            if (shouldProbe && probe != null) {
                val probeResult = runCatching { probe() }
                    .getOrElse { err ->
                        MediaProbeResult(
                            measured = false,
                            errorMessage = err.message ?: "Probe failed"
                        )
                    }
                val persisted = initialEntity.copy(id = takeId)
                updateProbe(applyProbeToTakeEntity(persisted, probeResult))
            }
            return takeId
        }

        internal fun applyProbeToTakeEntity(
            base: MediaTakeEntity,
            probe: MediaProbeResult
        ): MediaTakeEntity {
            if (!probe.measured) {
                return base.copy(
                    resolution = "Unverified",
                    fps = 0,
                    hdrProfile = "Unverified",
                    audioSource = if (base.mediaType == "VIDEO") "Unverified" else "None",
                    fileSizeBytes = probe.byteSize.coerceAtLeast(0L)
                )
            }
            return base.copy(
                resolution = "${probe.width}x${probe.height}",
                fps = if (probe.frameRate > 0f) probe.frameRate.roundToInt() else 0,
                hdrProfile = MediaProbe.hdrLabelFor(probe.colourTransfer),
                audioSource = if (base.mediaType == "VIDEO") {
                    MediaProbe.formatAudioSummary(
                        probe.audioChannelCount,
                        probe.audioSampleRate,
                        probe.audioTrackPresent
                    )
                } else {
                    "None"
                },
                fileSizeBytes = probe.byteSize.coerceAtLeast(0L)
            )
        }

        internal fun isPreconditionError(message: String): Boolean {
            return message.startsWith("Camera is still initializing.") ||
                message.startsWith("Switch to VIDEO or SLOW-MO mode to record.")
        }
    }

    class Factory(
        private val repository: StudioRepository,
        private val cameraEngine: CameraEngine,
        private val audioMonitorEngine: AudioMonitorEngine,
        private val horizonSensorEngine: HorizonSensorEngine,
        private val lutColorEngine: LutColorEngine? = null,
        private val mediaProbe: MediaProbe? = null
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return CameraViewModel(
                repository,
                cameraEngine,
                audioMonitorEngine,
                horizonSensorEngine,
                lutColorEngine,
                mediaProbe
            ) as T
        }
    }
}
