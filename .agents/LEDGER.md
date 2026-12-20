# MACA Execution Ledger

- `PHASE_0`: 2026-12-21. Honor 400 (`DNY-NX9`, Android 17, `qcom`) connected and probed via `adb shell dumpsys media.camera`.
- `APPROVAL`: what=plan_and_scope by=user date=2026-12-21 (Honor 400 ADB connected, study via ADB+web, keep Google Drive sync as-is).
- `PHASE_1`: Wrote `.agents/SPEC_AND_AUDIT.md`, `README.md`, `docs/ARCHITECTURE.md`, and `docs/HONOR_400_CAMERA_GUIDE.md`.
- `PHASE_2`: Applied Honor 400 multi-cam, 200MP detection, Camera2 `TonemapCurve` shadow lift, Portrait bokeh scene mode, Preview stabilization, Rotation-Vector horizon leveler, Audio `NoiseSuppressor` + live wind-cut restart, `cinema_log_24` aspect fix, and `antislop` em-dash/honest-label fixes.
- `PHASE_3`: Review performed as same-model diff audit (prior `research` subagent hit HTTP 402 credit limit and was not re-dispatched). Verified via `git status` and automated tests.
- `PHASE_4`: `./gradlew testDebugUnitTest assembleDebug --no-daemon` passed (exit 0). **17 tests run, 0 failed, 0 skipped.**
- `DEVICE_INSTALL`: Passed 2026-12-21 after user approved uninstall/reinstall. App launched cleanly on HONOR 400 (`DNY-NX9`, PID `11667`), zero crashes or `CameraEngine` errors in `logcat`, user confirmed pass.

## Findings & Debt Table
| ID | Area | Severity | Status | Notes |
|---|---|---|---|---|
| DEBT-01 | CameraEngine | HIGH | RESOLVED | `PORTRAIT` now requests `BOKEH_STILL_CAPTURE` (when supported) + `CAPTURE_MODE_MAXIMIZE_QUALITY`; `NIGHT` uses `CAPTURE_MODE_MAXIMIZE_QUALITY` |
| DEBT-02 | CameraEngine | HIGH | RESOLVED | Prefers back `LOGICAL_MULTI_CAMERA` (Honor 400 Camera 3: `0.4x-10x`) and detects 200MP `MAXIMUM_RESOLUTION` (`16256x12192`) |
| DEBT-03 | CameraEngine | MEDIUM | RESOLVED | `shadowLift` wired to Camera2 `TONEMAP_MODE_CONTRAST_CURVE` + `TonemapCurve` |
| DEBT-04 | HorizonSensorEngine | MEDIUM | RESOLVED | Upgraded to `TYPE_ROTATION_VECTOR` with `TYPE_ACCELEROMETER` fallback |
| DEBT-05 | AudioMonitorEngine | MEDIUM | RESOLVED | Restarts `AudioRecord` on `windCutEnabled` toggle and attaches `NoiseSuppressor` when available |
| DEBT-06 | Antislop R-02/R-26 | LOW | RESOLVED | Removed all 5 em dashes from UI/source strings; relabeled `AudioRackSheet` toggle to "Visual Clip Cue Alert" |
| DEBT-07 | Robolectric | HIGH | RESOLVED | Updated `@Config(sdk = [36])` to `@Config(sdk = [35])` for Java 17 compatibility |
| DEBT-08 | ReelPresets | LOW | RESOLVED | Fixed `cinema_log_24` `aspectRatio` from `9f / 16f` to `16f / 9f` |
| DEBT-09 | Device Deploy | LOW | RESOLVED | Uninstalled mismatched APK, installed new debug build on Honor 400 (`DNY-NX9`), zero crash logs, user confirmed |

## Sprint 2 Records
- `PHASE_1_S2`: Wrote `.agents/SPEC_SPRINT_2.md` (`ORACLE-S2-01`..`ORACLE-S2-06`).
- `PHASE_1B_S2`: Test Designer lane (`c52e846c-ad62-4ba8-b676-19ae7f7c428e`) added `Sprint2Honor400Test.kt` (5 tests) before production edits.
- `PHASE_2_S2`: Builder lane (`99d8fefb-0605-4d17-b8b6-eec5f8c59b44`) implemented high-res capture toggle and API 31+ `RenderEffect` LUT preview.
- `REVIEW`: author=99d8fefb-0605-4d17-b8b6-eec5f8c59b44 reviewer=325e02cf-3193-4d5c-b614-083d052746c8 independence=same-family verdict=CHANGES_REQUESTED (1 Hard Blocker: `needsCompatiblePreview` rebind during active recording; 3 Deferred Shortcuts: non-atomic toggle, dual TalkBack switch target, photo bind fallback).
- `FIX_S2`: Orchestrator applied all 4 fixes (recording-safe `LaunchedEffect`, atomic `StudioPreferences.toggleHighResPhoto()`, `Modifier.toggleable(Role.Switch)`, photo `bindToLifecycle` fallback). Fix was not sent for a second review round.
- `PHASE_4_S2`: `./gradlew testDebugUnitTest assembleDebug --no-daemon` passed (15s, exit 0, 22/22 tests passed).

## Sprint 4 Records (Multi-Vendor)
- `PHASE_1_S4`: Wrote `.agents/SPEC_SPRINT_4.md` (`ORACLE-S4-01`..`ORACLE-S4-05`).
- `LANE_A_OPENCODE`: `opencode/deepseek-v4.1-flash-free` (`task-365`, 47s, $0) removed 23 unused resources (`colors.xml`: 7, `strings.xml`: 16) with zero dangling references.
- `LANE_B_ALPHACODE`: `alphacode` read-only (`task-366`, 1m 28s) delivered 10-point CameraX 1.5.0 `ExtensionsManager` safety checklist (drop `ImageAnalysis`, disable `OUTPUT_FORMAT_RAW_JPEG`, cache manager, expose capability fields).
- `LANE_C_BUILD`: Orchestrator integrated `androidx.camera:camera-extensions:1.5.0`, `CameraHardwareCapabilities.supportedExtensions`, `resolveExtensionMode`, and `Sprint4ExtensionsTest.kt`.
- `REVIEW_S4`: Independent reviewer (`fe23042e-70d6-4425-8aa6-1e60ddb114a9`, same-family, read-only) verdict=CHANGES_REQUESTED (1 Hard Blocker: `CONTROL_EXTENDED_SCENE_MODE_BOKEH_STILL_CAPTURE` conflict with `ExtensionMode.BOKEH`; 4 Deferred Shortcuts).
- `FIX_S4`: Fixed Hard Blocker + `AtomicBoolean` re-probe callback + stale `activeExtMode` clear + skipping `applyManualControls` on extension-bound cameras. Fix not sent for a second review round.
- `PHASE_4_S4`: `./gradlew testDebugUnitTest assembleDebug lintDebug --no-daemon` passed (27s, exit 0, **24/24 tests**, **0 `UnusedResources`**, total lint warnings 69 -> 47). Installed on Honor 400 (`PID 27281`).

## Sprint 5 Records
- `PHASE_2_S5`: Added deterministic 4x5 ColorMatrix pixel baking (`LutColorEngine.bakeColorMatrixToBitmap` + `bakeLutIntoImageUri`), wired JPEG-only LUT baking into `CameraViewModel` (RAW `.dng` stays untouched), moved `statusToast` to top-center above bottom sheets, and migrated `parseColor`/`createScaledBitmap` to KTX extensions.
- `PHASE_4_S5`: `./gradlew testDebugUnitTest assembleDebug lintDebug --no-daemon` passed (23s, exit 0, **27/27 tests**, lint warnings 47 -> 44, `UnusedResources: 0`, `UseKtx: 1`). Device install skipped (`adb: no devices/emulators found`).
