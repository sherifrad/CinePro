# Spec and Audit (MACA Full Path)

## Requirement (in user's words)
Study and analyze CinePro (CineReel Pro), ensure every function, class, and feature works properly, prepare formatted documentation, and enhance the app step by step to use Honor 400 camera hardware to compete with Google Pixel Camera. Apply `antislop` rules (`during` mode). Keep Google Drive sync as-is.

## Hardware Baseline (Measured via ADB on HONOR 400 `DNY-NX9`)
- **Device**: HONOR `DNY-NX9`, Android 17 (API 36+), Qualcomm Snapdragon 7 Gen 3 (`qcom`)
- **Camera 0 (Back Main)**: `4064x3048` binned / `16256x12192` (200MP) max-res, `RAW`, `CONSTRAINED_HIGH_SPEED_VIDEO`, `MANUAL_SENSOR`, `1.0x-8.0x`
- **Camera 1 (Front)**: `4096x3072`, `RAW`, `MANUAL_SENSOR`
- **Camera 2 (Back Ultrawide/Macro)**: `3840x2880`, `RAW`, `MANUAL_SENSOR`
- **Camera 3 (Back Logical Multi-Camera)**: `LOGICAL_MULTI_CAMERA`, `0.4x-10.0x` seamless zoom across ultrawide and main sensor

## Audit Findings
1. **Robolectric Test Failure (HIGH)**: `@Config(sdk = [36])` fails under Java 17 (`UnsupportedOperationException: Android SDK 36 requires Java 21`). Fix by targeting `@Config(sdk = [35])`.
2. **Logical Multi-Cam Not Preferred (HIGH)**: `CameraEngine.bindCamera()` uses default `requireLensFacing(BACK)`, which may bind Camera 0 (`1.0x-8.0x`) instead of logical Camera 3 (`0.4x-10.0x`).
3. **200MP Max-Res Not Detected (MEDIUM)**: `inspectCapabilitiesFromInfo()` only reads default `SCALER_STREAM_CONFIGURATION_MAP`, ignoring `SENSOR_INFO_PIXEL_ARRAY_SIZE_MAXIMUM_RESOLUTION`.
4. **Disconnected `shadowLift` Slider (MEDIUM)**: `ManualCameraSettings.shadowLift` is wired in `CameraViewModel`, but `CameraEngine.applyManualControls()` never applies it via Camera2 `TonemapCurve`.
5. **Stubbed `PORTRAIT` and Basic `NIGHT` Modes (HIGH)**: `CaptureMode.PORTRAIT` is ignored in `CameraEngine.bindCamera()`; `NIGHT` only sets `CAPTURE_MODE_MAXIMIZE_QUALITY`.
6. **Horizon Jitter (MEDIUM)**: `HorizonSensorEngine` uses raw `TYPE_ACCELEROMETER` instead of `TYPE_ROTATION_VECTOR`.
7. **Audio Wind-Cut & Dead Monitoring Toggle (MEDIUM)**: `AudioMonitorEngine.setWindCut()` does not restart `AudioRecord` or attach `NoiseSuppressor`; `AudioRackSheet` "Headphone Cue Monitoring" switch has no real audio routing.
8. **Antislop R-02 Em Dashes (LOW)**: 5 em dashes found in UI copy/strings (`StudioGalleryViewModel.kt`, `CameraViewModel.kt`, `StudioGalleryScreen.kt`, `ProHudOverlay.kt`, `StudioRepository.kt`).
9. **Preset Aspect Ratio Mismatch (LOW)**: `ReelPresets.cinema_log_24` has `aspectLabel = "16:9"` with `aspectRatio = 9f / 16f`.

## Call-Chain Map
- `CameraScreen` -> `CameraViewModel.bindCamera` -> `CameraEngine.bindCamera` -> `selectPreferredBackCameraInfo` / `inspectCapabilitiesFromInfo` / `applyCamera2SessionHints` / `applyManualControls`
- `CameraScreen` (dual exposure slider) -> `CameraViewModel.setShadowLift` -> `CameraEngine.applyManualControls` -> `buildShadowLiftTonemapCurve`
- `CameraScreen` -> `HorizonSensorEngine.start` -> `TYPE_ROTATION_VECTOR` (fallback `TYPE_ACCELEROMETER`) -> `rollDegrees`
- `AudioRackSheet` -> `AudioMonitorEngine.setWindCut` -> restart `AudioRecord` + `NoiseSuppressor`
- `ColorLabScreen` -> `ColorLabViewModel` -> `LutColorEngine` -> `StudioRepository` -> `CameraScreen`

## Outcome Oracles
- `ORACLE-01`: `CameraEngine.buildShadowLiftTonemapCurve(0f)` returns an identity linear curve; positive `shadowLift` lifts shadow midpoints monotonically above identity; negative `shadowLift` deepens shadows monotonically below identity.
- `ORACLE-02`: `CameraEngine.buildLensPills(minZoom, maxZoom, isBack)` includes `0.6f` when `minZoom <= 0.75f` (Honor 400 Camera 3), `1.0f`, `2.0f` when `maxZoom >= 2.0f`, and `4.0f` when `maxZoom >= 4.0f`.
- `ORACLE-03`: `CameraHardwareCapabilities` exposes `supportsMaxRes200Mp`, `maxResLabel`, `supportsLogicalMultiCam`, and `supportsBokehSceneMode`.
- `ORACLE-04`: `ReelPresets.all` contains consistent `aspectLabel` and `aspectRatio` values (`cinema_log_24` is `16f / 9f`).
- `ORACLE-05`: `HorizonSensorEngine.smoothAngle()` converges smoothly without NaN or exceeding `[-45f, 45f]`.
- `ORACLE-06`: Zero em dashes (`—`) remain in user-facing UI strings across `app/src/main/java/com/example/`.
- `ORACLE-07`: `./gradlew testDebugUnitTest --no-daemon` passes 100% on Java 17 (including Robolectric tests).
- `ORACLE-08`: `./gradlew assembleDebug --no-daemon` builds a valid debug APK with zero compilation errors.
