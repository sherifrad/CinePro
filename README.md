# CineReel Pro (CinePro+)

Creator-focused Android camera and reel production studio built with Jetpack Compose, CameraX 1.5.0, Camera2 Interop, Room 2.7.0, and WorkManager. Tuned for the **HONOR 400 (`DNY-NX9`)** multi-camera pipeline to bring Google Pixel-style computational controls and cinema-grade tooling to a single viewfinder.

## Features
- **Pixel-Style Viewfinder & Pro Controls**: Manual shutter speed, ISO, focus distance, white balance, EV compensation, and real Camera2 `TONEMAP_CURVE` shadow-lift dual exposure.
- **Honor 400 Multi-Camera Support**: Prefers the logical multi-camera (`0.4x-10.0x`) for seamless ultrawide-to-tele zoom and detects 200MP `MAXIMUM_RESOLUTION` sensor capability (`16256x12192`).
- **Capture Modes**: `NIGHT` (quality-maximized low-light capture), `PORTRAIT` (Camera2 extended scene bokeh when supported + quality fallback), `PHOTO` (RAW DNG + JPEG), `VIDEO` (4K HDR 10-bit HLG/HDR10), and `SLOW-MO`.
- **Optical Overlays**: Real-time RGB histogram, Sobel focus peaking (4 colors, adjustable sensitivity), 95% zebra stripes, rule-of-thirds grid, social safe-zone guides, and rotation-vector horizon leveler.
- **Color Lab & 3D LUTs**: On-device 17x17x17 Adobe `.cube` LUT extraction from reference videos, bounded `.cube` import/export (4 MB cap), and live camera preview application.
- **Audio Monitor & Mic Routing**: 20Hz live dBFS waveform monitor, external USB-C/Bluetooth mic detection, gain boost, wind-cut filter with `NoiseSuppressor` when available, and clean handoff to CameraX video recording.
- **Studio Gallery & Drive Backup**: Room-backed project organization, take inspection, favorites, and optional Wi-Fi-only Google Drive backup with AES-256-GCM encrypted OAuth tokens.

## Requirements
- Android Studio / Gradle 9.3.1
- Android SDK Platform 36.1 (`compileSdk = 36`, `targetSdk = 36`, `minSdk = 24`)
- Java 17 (unit tests use Robolectric SDK 35)

## Quick Start
```bash
# 1. Configure SDK location
echo "sdk.dir=/path/to/Android/sdk" > local.properties

# 2. Run unit & Robolectric tests
./gradlew testDebugUnitTest --no-daemon

# 3. Build debug APK
./gradlew assembleDebug --no-daemon

# 4. Install on connected device
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

## Documentation
- [Architecture Overview](docs/ARCHITECTURE.md)
- [Honor 400 Camera Hardware Guide](docs/HONOR_400_CAMERA_GUIDE.md)
- [MACA Spec & Audit](.agents/SPEC_AND_AUDIT.md)
