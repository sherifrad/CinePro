package com.example.engine

import androidx.camera.core.ImageProxy
import com.example.data.model.HistogramData
import com.example.data.model.ManualCameraSettings
import com.example.data.model.PeakingOverlayData
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

class FrameAnalyzer {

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

    val proHudExpanded: Boolean
        get() = proHudExpandedFlag

    fun updateFlags(settings: ManualCameraSettings, proHudExpanded: Boolean) {
        peakingEnabledFlag = settings.focusPeakingEnabled
        peakingSensitivityFlag = settings.focusPeakingSensitivity
        zebraEnabledFlag = settings.zebraEnabled
        histogramEnabledFlag = settings.histogramEnabled
        proHudExpandedFlag = proHudExpanded
    }

    fun setRecordingActive(active: Boolean) {
        recordingActiveFlag = active
    }

    fun setThermalThrottled(throttled: Boolean) {
        thermalThrottledFlag = throttled
    }

    fun analyze(image: ImageProxy, onTelemetry: (HistogramData, PeakingOverlayData) -> Unit) {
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

            val edgeThreshold = edgeThresholdFor(peakingSensitivityFlag)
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
                    red = normaliseBins(rBinsScratch, maxRgbBin),
                    green = normaliseBins(gBinsScratch, maxRgbBin),
                    blue = normaliseBins(bBinsScratch, maxRgbBin),
                    luma = normaliseBins(lumaBinsScratch, maxLumaBin),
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
            onTelemetry(histogram, peakingData)
        } catch (_: Exception) {
            // Skip dropped frame safely
        } finally {
            image.close()
        }
    }

    /**
     * Resets transient runtime state: 5 state fields (`lastAnalysisTimestamp`,
     * `recordingActiveFlag`, `thermalThrottledFlag`, `peakingEnabledFlag`,
     * `zebraEnabledFlag`) and all 6 scratch arrays. The 3 UI-owned flags
     * (`peakingSensitivityFlag`, `histogramEnabledFlag`, `proHudExpandedFlag`)
     * are intentionally left for `updateFlags`.
     */
    fun close() {
        lastAnalysisTimestamp = 0L
        recordingActiveFlag = false
        thermalThrottledFlag = false
        peakingEnabledFlag = false
        zebraEnabledFlag = false
        lumaBinsScratch.fill(0)
        rBinsScratch.fill(0)
        gBinsScratch.fill(0)
        bBinsScratch.fill(0)
        edgeScratch.fill(0f)
        zebraScratch.fill(0f)
    }

    companion object {
        internal fun normaliseBins(bins: IntArray, maxBin: Int): List<Float> =
            List(bins.size) { (bins[it].toFloat() / max(1, maxBin)).coerceIn(0f, 1f) }

        internal fun edgeThresholdFor(sensitivity: Float): Int =
            ((1.15f - sensitivity) * 95f).toInt().coerceIn(22, 95)
    }
}
