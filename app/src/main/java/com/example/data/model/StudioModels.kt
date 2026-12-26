package com.example.data.model

import androidx.compose.ui.graphics.Color

enum class CaptureMode(val label: String, val isVideo: Boolean) {
    NIGHT("NIGHT", false),
    PORTRAIT("PORTRAIT", false),
    PHOTO("PHOTO", false),
    VIDEO("VIDEO", true),
    SLOW_MO("SLOW-MO", true)
}

enum class FlashOption(val label: String) {
    OFF("OFF"),
    AUTO("AUTO"),
    ON("ON"),
    TORCH("TORCH")
}

enum class HdrProfile(
    val label: String,
    val shortBadge: String,
    val description: String,
    val is10Bit: Boolean
) {
    SDR_REC709("Rec.709 Standard", "SDR", "Balanced 8-bit color for fast sharing", false),
    HLG_10BIT("HLG 10-Bit HDR", "HLG 10", "Broadcast-grade 10-bit Hybrid Log-Gamma", true),
    HDR10_CINEMA("HDR10 Cinema", "HDR10", "High dynamic range mastering profile", true),
    CINE_LOG_FLAT(
        "HLG Soft",
        "HLG SOFT",
        "Low-contrast 10-bit HLG baseline for LUT grading (not true camera Log)",
        true
    )
}

enum class VideoResolution(val label: String) {
    SD("480p SD"),
    HD("720p HD"),
    FHD("1080p FHD"),
    UHD("4K UHD")
}

enum class VideoAspect(val label: String, val ratio: Float) {
    PORTRAIT_9_16("9:16 held portrait", 9f / 16f),
    LANDSCAPE_16_9("16:9", 16f / 9f)
}

enum class SafeZoneType(val label: String) {
    NONE("Off"),
    REELS_TIKTOK("Reels / TikTok"),
    YOUTUBE_SHORTS("YT Shorts"),
    CINEMA_239("Cinema 2.39:1")
}

data class ReelPreset(
    val id: String,
    val title: String,
    val badge: String,
    val aspect: VideoAspect,
    val targetFps: Int,
    val resolution: VideoResolution,
    val bitrateBitsPerSecond: Int,
    val hdrProfile: HdrProfile,
    val safeZone: SafeZoneType,
    val shutterAngleRule: String
) {
    val aspectLabel: String get() = aspect.label
    val aspectRatio: Float get() = aspect.ratio // width / height in portrait orientation
    val resolutionLabel: String get() = resolution.label
}

object ReelPresets {
    val all = listOf(
        ReelPreset(
            id = "social_1080p30",
            title = "Social Crisp 1080p30",
            badge = "SOCIAL 30",
            aspect = VideoAspect.PORTRAIT_9_16,
            targetFps = 30,
            resolution = VideoResolution.FHD,
            bitrateBitsPerSecond = 10_000_000,
            hdrProfile = HdrProfile.SDR_REC709,
            safeZone = SafeZoneType.REELS_TIKTOK,
            shutterAngleRule = "1/60s"
        ),
        ReelPreset(
            id = "reels_4k60_hdr",
            title = "Instagram Reels 4K HDR",
            badge = "REELS 4K60",
            aspect = VideoAspect.PORTRAIT_9_16,
            targetFps = 60,
            resolution = VideoResolution.UHD,
            bitrateBitsPerSecond = 32_000_000,
            hdrProfile = HdrProfile.HLG_10BIT,
            safeZone = SafeZoneType.REELS_TIKTOK,
            shutterAngleRule = "1/120s"
        ),
        ReelPreset(
            id = "tiktok_1080p60",
            title = "TikTok Crisp 1080p60",
            badge = "TIKTOK 60",
            aspect = VideoAspect.PORTRAIT_9_16,
            targetFps = 60,
            resolution = VideoResolution.FHD,
            bitrateBitsPerSecond = 14_000_000,
            hdrProfile = HdrProfile.SDR_REC709,
            safeZone = SafeZoneType.REELS_TIKTOK,
            shutterAngleRule = "1/120s"
        ),
        ReelPreset(
            id = "shorts_4k30_cine",
            title = "YouTube Shorts Cinema",
            badge = "SHORTS 4K30",
            aspect = VideoAspect.PORTRAIT_9_16,
            targetFps = 30,
            resolution = VideoResolution.UHD,
            bitrateBitsPerSecond = 24_000_000,
            hdrProfile = HdrProfile.HDR10_CINEMA,
            safeZone = SafeZoneType.YOUTUBE_SHORTS,
            shutterAngleRule = "1/60s"
        ),
        ReelPreset(
            id = "cinema_log_24",
            title = "Cinema 24fps Flat HLG",
            badge = "CINE 24P",
            aspect = VideoAspect.LANDSCAPE_16_9,
            targetFps = 24,
            resolution = VideoResolution.UHD,
            bitrateBitsPerSecond = 24_000_000,
            hdrProfile = HdrProfile.CINE_LOG_FLAT,
            safeZone = SafeZoneType.CINEMA_239,
            shutterAngleRule = "1/48s"
        )
    )
}

enum class FocusPeakingColor(val label: String, val color: Color) {
    CYAN("Cyan", Color(0xFF38BDF8)),
    AMBER("Amber", Color(0xFFF5A623)),
    CRIMSON("Red", Color(0xFFEF4444)),
    LIME("Green", Color(0xFF22C55E))
}

enum class ProParameter(val shortLabel: String, val fullLabel: String) {
    SHUTTER("SS", "Shutter Speed"),
    ISO("ISO", "ISO Sensitivity"),
    FOCUS("MF", "Manual Focus"),
    WB("WB", "White Balance"),
    PEAKING("PEAK", "Focus Peaking"),
    LUT("LUT", "Color LUT")
}

data class CameraHardwareCapabilities(
    val deviceModel: String = android.os.Build.MODEL ?: "Android Device",
    val sensorLabel: String = "Main Sensor",
    val supportsRawDng: Boolean = false,
    val supports10BitHdr: Boolean = false,
    val supportsOis: Boolean = false,
    val supports4kVideo: Boolean = true,
    val supportsMaxRes200Mp: Boolean = false,
    val maxResLabel: String? = null,
    val supportsLogicalMultiCam: Boolean = false,
    val supportsBokehSceneMode: Boolean = false,
    val supportedExtensions: List<String> = emptyList(),
    val isoRange: IntRange = 50..3200,
    val shutterNsRange: LongRange = 125_000L..1_000_000_000L, // 1/8000s to 1s
    val minFocusDistance: Float = 10f,
    val minZoomRatio: Float = 0.6f,
    val maxZoomRatio: Float = 10f,
    val availableLensPills: List<Float> = listOf(0.6f, 1.0f, 2.0f)
)

data class VideoCapabilitySnapshot(
    val videoSizes: List<android.util.Size> = emptyList(),
    val fpsRanges: List<android.util.Range<Int>> = emptyList(),
    val supportsHlg10Bit: Boolean = false,
    val supportsHdr10Bit: Boolean = false,
    val supportsTenBit: Boolean = false
)

data class CameraSessionState(
    val isBound: Boolean = false,
    val isRecording: Boolean = false,
    val extensionMode: Int = 0,
    val extensionLabel: String = "NONE",
    val dynamicRangeLabel: String = "SDR",
    val fpsRangeLabel: String = "",
    val analyzerAttached: Boolean = false,
    val manualControlsDisabledReason: String? = null
)

data class ManualCameraSettings(
    val isManualShutter: Boolean = false,
    val shutterSpeedNs: Long = 8_333_333L, // 1/120s
    val isManualIso: Boolean = false,
    val isoValue: Int = 200,
    val isManualFocus: Boolean = false,
    val focusDistanceNormalized: Float = 0.5f, // 0 = infinity, 1 = macro
    val isManualWb: Boolean = false,
    val whiteBalanceKelvin: Int = 5600,
    val exposureCompensationIndex: Int = 0,
    val shadowLift: Float = 0f, // -1f..1f Pixel dual-slider feel
    val focusPeakingEnabled: Boolean = false,
    val focusPeakingColor: FocusPeakingColor = FocusPeakingColor.CYAN,
    val focusPeakingSensitivity: Float = 0.55f,
    val zebraEnabled: Boolean = false,
    val histogramEnabled: Boolean = true
)

data class AudioInputDevice(
    val id: Int,
    val name: String,
    val typeLabel: String,
    val isExternal: Boolean
)

data class AudioMonitorState(
    val availableDevices: List<AudioInputDevice> = emptyList(),
    val selectedDeviceId: Int = -1,
    val currentDbFs: Float = -60f,
    val peakDbFs: Float = -60f,
    val isClipping: Boolean = false,
    val waveformSamples: List<Float> = List(48) { 0.04f },
    val inputGainDb: Float = 0f,
    val windCutEnabled: Boolean = true,
    val liveMonitoringEnabled: Boolean = false,
    val isActive: Boolean = false
)

data class HistogramData(
    val red: List<Float> = List(32) { 0f },
    val green: List<Float> = List(32) { 0f },
    val blue: List<Float> = List(32) { 0f },
    val luma: List<Float> = List(32) { 0f },
    val overexposedPercent: Float = 0f
)

data class PeakingOverlayData(
    val width: Int = 1,
    val height: Int = 1,
    val edgePoints: FloatArray = FloatArray(0), // normalized x,y pairs
    val zebraBlocks: FloatArray = FloatArray(0) // normalized x,y pairs
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is PeakingOverlayData) return false
        return width == other.width && height == other.height &&
            edgePoints.contentEquals(other.edgePoints) &&
            zebraBlocks.contentEquals(other.zebraBlocks)
    }

    override fun hashCode(): Int {
        var result = width
        result = 31 * result + height
        result = 31 * result + edgePoints.contentHashCode()
        result = 31 * result + zebraBlocks.contentHashCode()
        return result
    }
}

fun formatShutterSpeed(ns: Long): String {
    if (ns <= 0L) return "AUTO"
    val seconds = ns / 1_000_000_000.0
    return if (seconds >= 0.5) {
        String.format(java.util.Locale.US, "%.1fs", seconds)
    } else {
        val denom = (1_000_000_000.0 / ns).toInt().coerceAtLeast(1)
        "1/${denom}s"
    }
}
