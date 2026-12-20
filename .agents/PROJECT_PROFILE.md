# Project Profile

- **Project Name**: CineReel Pro (CinePro+)
- **Target Platform**: Android (Kotlin, Jetpack Compose, Material 3, CameraX 1.5.0 + Camera2 Interop, Room 2.7.0, WorkManager)
- **Target Hardware**: HONOR 400 (`DNY-NX9`, Android 17 / API 36+, Qualcomm Snapdragon 7 Gen 3)
  - Camera 0 (Back Main): `4064x3048` binned / `16256x12192` (200MP) max-res, RAW, OIS+EIS, `CONSTRAINED_HIGH_SPEED_VIDEO`, `1.0x-8.0x`
  - Camera 1 (Front): `4096x3072`, RAW, `MANUAL_SENSOR`
  - Camera 2 (Back Ultrawide/Macro): `3840x2880`, RAW, `MANUAL_SENSOR`
  - Camera 3 (Back Logical Multi-Camera): `LOGICAL_MULTI_CAMERA`, `0.4x-10.0x` seamless ultrawide-to-tele zoom
- **Purpose**: Creator-focused pro camera and reel production studio competing with Google Pixel Camera on Honor 400 hardware.
- **Risk Level**: Medium-High (hardware Camera2/MediaStore/AudioRecord pipelines, AES-256-GCM token storage, multi-screen Compose UI).
- **Domains / Packs**: `core`, `android-camera2`, `ui-compose`
- **Build & Test Commands**:
  - Unit tests: `./gradlew testDebugUnitTest --no-daemon`
  - Lint: `./gradlew lintDebug --no-daemon`
  - Build APK: `./gradlew assembleDebug --no-daemon`
  - On-device install/verify: `adb install -r app/build/outputs/apk/debug/app-debug.apk`
- **Approved Vendors**: Local subagents (`research`, `self`) — no external third-party CLI vendors required.
- **Write-Lane Permissions**: Local orchestrator & workspace subagents.
- **Antislop Mode**: `during` (global preference).
