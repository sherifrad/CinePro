package com.example.engine

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.audiofx.NoiseSuppressor
import com.example.data.model.AudioInputDevice
import com.example.data.model.AudioMonitorState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sqrt

class AudioMonitorEngine(private val context: Context) {
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val recordLock = Any()

    private val _state = MutableStateFlow(AudioMonitorState())
    val state: StateFlow<AudioMonitorState> = _state.asStateFlow()

    private var monitorJob: Job? = null
    private var audioRecord: AudioRecord? = null
    private var noiseSuppressor: NoiseSuppressor? = null
    private var activeScope: CoroutineScope? = null
    private var activeHasPermission: Boolean = false

    @Volatile
    private var isExternalRecordingActive = false
    private var peakDecayHold = -60f

    // Fixed ring buffer & 20Hz UI emission throttle to avoid Compose recomposition churn
    private val waveRing = FloatArray(48) { 0.04f }
    private var ringHead = 0
    private var lastUiEmitMs = 0L

    fun refreshInputDevices() {
        val inputs = audioManager.getDevices(AudioManager.GET_DEVICES_INPUTS)
        val mapped = inputs.mapNotNull { info ->
            val (typeLabel, external) = when (info.type) {
                AudioDeviceInfo.TYPE_BUILTIN_MIC -> "Built-in Mic" to false
                AudioDeviceInfo.TYPE_USB_DEVICE,
                AudioDeviceInfo.TYPE_USB_HEADSET -> "USB-C External Mic" to true
                AudioDeviceInfo.TYPE_WIRED_HEADSET -> "3.5mm Wired Mic" to true
                AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
                AudioDeviceInfo.TYPE_BLE_HEADSET -> "Bluetooth Mic" to true
                AudioDeviceInfo.TYPE_LINE_ANALOG -> "Line-In Audio" to true
                else -> return@mapNotNull null
            }
            AudioInputDevice(
                id = info.id,
                name = info.productName?.toString()?.takeIf { it.isNotBlank() } ?: typeLabel,
                typeLabel = typeLabel,
                isExternal = external
            )
        }.distinctBy { "${it.typeLabel}-${it.id}" }
            .ifEmpty {
                listOf(
                    AudioInputDevice(
                        id = -1,
                        name = "Built-in Studio Array",
                        typeLabel = "Built-in Mic",
                        isExternal = false
                    )
                )
            }

        _state.update { current ->
            val stillPresent = mapped.any { it.id == current.selectedDeviceId }
            val preferred = mapped.firstOrNull { it.isExternal } ?: mapped.first()
            current.copy(
                availableDevices = mapped,
                selectedDeviceId = if (stillPresent) current.selectedDeviceId else preferred.id
            )
        }
    }

    fun selectInputDevice(deviceId: Int) {
        _state.update { it.copy(selectedDeviceId = deviceId) }
        val target = audioManager.getDevices(AudioManager.GET_DEVICES_INPUTS)
            .firstOrNull { it.id == deviceId }
        if (target != null) {
            synchronized(recordLock) {
                runCatching { audioRecord?.setPreferredDevice(target) }
            }
        }
    }

    fun setInputGainDb(gainDb: Float) {
        _state.update { it.copy(inputGainDb = gainDb.coerceIn(-12f, 18f)) }
    }

    fun setWindCut(enabled: Boolean) {
        val changed = _state.value.windCutEnabled != enabled
        _state.update { it.copy(windCutEnabled = enabled) }
        if (changed && !isExternalRecordingActive && activeHasPermission) {
            val scope = activeScope
            if (scope != null && monitorJob?.isActive == true) {
                stopMonitoring()
                startMonitoring(scope, true)
            }
        }
    }

    fun setLiveMonitoring(enabled: Boolean) {
        _state.update { it.copy(liveMonitoringEnabled = enabled) }
    }

    fun selectedDeviceLabel(): String {
        val current = _state.value
        return current.availableDevices.firstOrNull { it.id == current.selectedDeviceId }?.typeLabel
            ?: "Built-in Mic"
    }

    @SuppressLint("MissingPermission")
    fun startMonitoring(scope: CoroutineScope, hasAudioPermission: Boolean) {
        activeScope = scope
        activeHasPermission = hasAudioPermission
        refreshInputDevices()
        if (!hasAudioPermission || isExternalRecordingActive || monitorJob?.isActive == true) return

        monitorJob = scope.launch(Dispatchers.IO) {
            val sampleRate = 44100
            val minBuf = AudioRecord.getMinBufferSize(
                sampleRate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            )
            if (minBuf <= 0) return@launch

            val source = if (_state.value.windCutEnabled) {
                MediaRecorder.AudioSource.CAMCORDER
            } else {
                MediaRecorder.AudioSource.UNPROCESSED
            }

            val recorder = runCatching {
                AudioRecord(
                    source,
                    sampleRate,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    minBuf * 2
                )
            }.getOrNull() ?: runCatching {
                AudioRecord(
                    MediaRecorder.AudioSource.MIC,
                    sampleRate,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    minBuf * 2
                )
            }.getOrNull()

            if (recorder == null || recorder.state != AudioRecord.STATE_INITIALIZED) {
                recorder?.release()
                return@launch
            }

            synchronized(recordLock) {
                if (isExternalRecordingActive) {
                    runCatching { recorder.release() }
                    return@launch
                }
                audioRecord = recorder
                if (_state.value.windCutEnabled && NoiseSuppressor.isAvailable()) {
                    noiseSuppressor = runCatching {
                        NoiseSuppressor.create(recorder.audioSessionId)?.apply { enabled = true }
                    }.getOrNull()
                }
            }

            val selectedId = _state.value.selectedDeviceId
            audioManager.getDevices(AudioManager.GET_DEVICES_INPUTS)
                .firstOrNull { it.id == selectedId }
                ?.let { runCatching { recorder.setPreferredDevice(it) } }

            val buffer = ShortArray(1024)
            var accumulatedPeakDb = -60f
            try {
                recorder.startRecording()
                _state.update { it.copy(isActive = true) }

                while (isActive && !isExternalRecordingActive) {
                    val read = recorder.read(buffer, 0, buffer.size)
                    if (read > 0) {
                        var sumSq = 0.0
                        for (i in 0 until read) {
                            val norm = buffer[i] / 32768.0
                            sumSq += norm * norm
                        }
                        val rms = sqrt(sumSq / read).coerceAtLeast(1e-5)
                        val gainMult = 10.0.pow(_state.value.inputGainDb / 20.0)
                        val adjustedRms = (rms * gainMult).coerceIn(1e-5, 1.0)
                        val dbFs = (20.0 * log10(adjustedRms)).toFloat().coerceIn(-60f, 0f)
                        accumulatedPeakDb = max(accumulatedPeakDb, dbFs)

                        val now = System.currentTimeMillis()
                        if (now - lastUiEmitMs >= UI_EMIT_INTERVAL_MS) {
                            lastUiEmitMs = now
                            pushAudioReading(accumulatedPeakDb)
                            accumulatedPeakDb = -60f
                        }
                    } else if (read < 0) {
                        break
                    }
                }
            } catch (_: Exception) {
                // Gracefully release if hardware audio channel is preempted
            } finally {
                synchronized(recordLock) {
                    if (audioRecord === recorder) {
                        runCatching { noiseSuppressor?.release() }
                        noiseSuppressor = null
                        runCatching { recorder.stop() }
                        runCatching { recorder.release() }
                        audioRecord = null
                    }
                }
                if (!isExternalRecordingActive) {
                    _state.update { it.copy(isActive = false) }
                }
            }
        }
    }

    /**
     * Synchronously stops and releases AudioRecord before CameraX Recorder starts withAudioEnabled()
     * so the hardware microphone input is never contended.
     */
    fun pauseForVideoRecording() {
        isExternalRecordingActive = true
        monitorJob?.cancel()
        monitorJob = null
        synchronized(recordLock) {
            runCatching { noiseSuppressor?.release() }
            noiseSuppressor = null
            audioRecord?.let { rec ->
                runCatching { rec.stop() }
                runCatching { rec.release() }
            }
            audioRecord = null
        }
    }

    fun resumeAfterVideoRecording(scope: CoroutineScope, hasAudioPermission: Boolean) {
        isExternalRecordingActive = false
        startMonitoring(scope, hasAudioPermission)
    }

    fun feedRecordingAmplitude(rawAmplitude: Double) {
        val now = System.currentTimeMillis()
        if (now - lastUiEmitMs < UI_EMIT_INTERVAL_MS) return
        lastUiEmitMs = now
        val dbFs = convertAmplitudeToDbFs(rawAmplitude, _state.value.inputGainDb)
        pushAudioReading(dbFs)
    }

    private fun pushAudioReading(dbFs: Float) {
        peakDecayHold = max(dbFs, peakDecayHold - 0.8f).coerceIn(-60f, 0f)
        val normalizedBar = ((dbFs + 60f) / 60f).coerceIn(0.04f, 1.0f)

        waveRing[ringHead] = normalizedBar
        ringHead = (ringHead + 1) % waveRing.size

        val orderedWave = ArrayList<Float>(waveRing.size)
        for (i in 0 until waveRing.size) {
            orderedWave.add(waveRing[(ringHead + i) % waveRing.size])
        }

        _state.update { current ->
            current.copy(
                currentDbFs = dbFs,
                peakDbFs = peakDecayHold,
                isClipping = dbFs > -0.5f,
                waveformSamples = orderedWave,
                isActive = true
            )
        }
    }

    fun stopMonitoring() {
        monitorJob?.cancel()
        monitorJob = null
        synchronized(recordLock) {
            runCatching { noiseSuppressor?.release() }
            noiseSuppressor = null
            audioRecord?.let { rec ->
                runCatching { rec.stop() }
                runCatching { rec.release() }
            }
            audioRecord = null
        }
        _state.update { it.copy(isActive = false) }
    }

    companion object {
        const val UI_EMIT_INTERVAL_MS = 50L // 20Hz smooth UI cadence

        /**
         * Handles both CameraX linear amplitude (0.0..1.0) and negative dBFS readings safely.
         */
        internal fun convertAmplitudeToDbFs(rawAmplitude: Double, inputGainDb: Float): Float {
            if (rawAmplitude.isNaN() || rawAmplitude.isInfinite()) return -60f
            return if (rawAmplitude < 0.0) {
                (rawAmplitude.toFloat() + inputGainDb).coerceIn(-60f, 0f)
            } else if (rawAmplitude <= 0.0) {
                -60f
            } else {
                val gainMult = 10.0.pow(inputGainDb / 20.0)
                val clamped = (rawAmplitude * gainMult).coerceIn(1e-4, 1.0)
                (20.0 * log10(clamped)).toFloat().coerceIn(-60f, 0f)
            }
        }
    }
}
