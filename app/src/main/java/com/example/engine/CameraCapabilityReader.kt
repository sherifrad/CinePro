package com.example.engine

import android.graphics.ImageFormat
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CaptureRequest
import android.media.MediaRecorder
import android.os.Build
import android.util.Range
import android.util.Size
import androidx.annotation.OptIn
import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.core.CameraInfo
import androidx.camera.core.CameraSelector
import androidx.camera.core.DynamicRange
import com.example.data.model.CameraHardwareCapabilities
import com.example.data.model.VideoCapabilitySnapshot
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

class CameraCapabilityReader {
    private val videoCache = ConcurrentHashMap<String, VideoCapabilitySnapshot>()

    @OptIn(ExperimentalCamera2Interop::class)
    fun read(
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

        val pills = CameraEngine.buildLensPills(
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
    fun readVideo(cameraInfo: CameraInfo): VideoCapabilitySnapshot {
        val c2Info = Camera2CameraInfo.from(cameraInfo)
        return videoCache.getOrPut(c2Info.cameraId) {
            val streamMap = c2Info.getCameraCharacteristic(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
            val videoSizes = streamMap?.getOutputSizes(MediaRecorder::class.java)?.toList() ?: emptyList()
            val fpsRanges = cameraInfo.supportedFrameRateRanges.toList()
            val supportedDynamicRanges = runCatching {
                cameraInfo.querySupportedDynamicRanges(
                    setOf(DynamicRange.HLG_10_BIT, DynamicRange.HDR10_10_BIT, DynamicRange.SDR)
                )
            }.getOrDefault(emptySet())
            val capsArray = c2Info.getCameraCharacteristic(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES)
            val hardwareTenBit = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                capsArray?.contains(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_DYNAMIC_RANGE_TEN_BIT) == true

            buildVideoSnapshot(
                videoSizes = videoSizes,
                fpsRanges = fpsRanges,
                supportsHlg = supportedDynamicRanges.contains(DynamicRange.HLG_10_BIT),
                supportsHdr10 = supportedDynamicRanges.contains(DynamicRange.HDR10_10_BIT),
                hardwareTenBit = hardwareTenBit
            )
        }
    }

    companion object {
        internal fun buildVideoSnapshot(
            videoSizes: List<Size>,
            fpsRanges: List<Range<Int>>,
            supportsHlg: Boolean,
            supportsHdr10: Boolean,
            hardwareTenBit: Boolean
        ): VideoCapabilitySnapshot {
            val supportsTenBit = hardwareTenBit && (supportsHlg || supportsHdr10)
            val sortedFpsRanges = fpsRanges.sortedWith(compareBy<Range<Int>>({ it.lower }, { it.upper }))
            return VideoCapabilitySnapshot(
                videoSizes = videoSizes,
                fpsRanges = sortedFpsRanges,
                supportsHlg10Bit = supportsHlg,
                supportsHdr10Bit = supportsHdr10,
                supportsTenBit = supportsTenBit
            )
        }
    }
}
