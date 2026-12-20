# Sprint 4 Spec (MACA Full Path, Multi-Vendor)

## Goal
1. Remove all 23 `UnusedResources` lint warnings from `colors.xml` and `strings.xml` with zero dangling references.
2. Add optional **CameraX `ExtensionsManager`** (`androidx.camera:camera-extensions:1.5.0`) support in `CameraEngine` to detect and activate vendor `NIGHT`, `BOKEH`, and `HDR` extension modes on devices that support them (including testing live on **HONOR 400 `DNY-NX9`**), with graceful fallback to standard Camera2/CameraX capture when unavailable.

## Bounded Lanes
- **Lane A (`opencode`, `opencode/deepseek-v4.1-flash-free`)**: Edit ONLY `app/src/main/res/values/colors.xml` and `app/src/main/res/values/strings.xml` to remove the 23 unused resources reported by `lintDebug`. Do not touch Kotlin or Gradle files.
- **Lane B (`alphacode`, read-only)**: Review the existing `CameraEngine.kt` bind pipeline and provide exact CameraX 1.5.0 `ExtensionsManager` integration constraints, lifecycle/fallback pitfalls, and Interaction rules with `ImageAnalysis` + `VideoCapture` + `OUTPUT_FORMAT_RAW_JPEG`.
- **Lane C (Orchestrator / Builder)**: Integrate `ExtensionsManager` into `libs.versions.toml`, `app/build.gradle.kts`, `StudioModels.kt`, `CameraEngine.kt`, and `CameraOverlays.kt` incorporating Lane B's safety constraints.

## Outcome Oracles
- `ORACLE-S4-01`: `lintDebug` reports **0** `UnusedResources` warnings (down from 23).
- `ORACLE-S4-02`: Zero dangling `R.color.*` or `R.string.*` references exist anywhere in `app/src/`.
- `ORACLE-S4-03`: `CameraHardwareCapabilities` exposes `supportedExtensions: List<String>` (e.g., `NIGHT`, `BOKEH`, `HDR`, `AUTO`).
- `ORACLE-S4-04`: `CameraEngine` probes `ExtensionsManager.getInstanceAsync(context, provider)` non-blockingly and uses `getExtensionEnabledCameraSelector(baseSelector, extensionMode)` ONLY when `isExtensionAvailable(...)` is true AND RAW dual-format is not forced on a conflicting mode, falling back cleanly if unavailable or if `bindToLifecycle()` throws.
- `ORACLE-S4-05`: `./gradlew testDebugUnitTest assembleDebug lintDebug --no-daemon` passes 100% with 0 errors.
