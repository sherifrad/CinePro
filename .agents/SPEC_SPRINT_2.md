# Sprint 2 Spec (MACA Full Path)

## Goal
Deepen CineReel Pro's Honor 400 / Pixel-competitor imaging pipeline with real color-accurate LUT viewfinder preview and persistent high-res (200MP-aware) photo capture selection, plus lint verification.

## Bounded Scope
1. **Persistent High-Res Photo Toggle (`StudioPreferences` + `CameraViewModel` + `CameraEngine` + `CameraOverlays`)**:
   - Add `highResPhotoEnabled: Boolean = false` to `StudioSettings` and `StudioPreferences.setHighResPhoto(enabled: Boolean)`.
   - Add `CameraViewModel.toggleHighResPhoto()`.
   - In `CameraEngine.bindCamera()`, when `highResPhotoEnabled && mode == CaptureMode.PHOTO`, configure `ImageCapture.Builder().setResolutionSelector(ResolutionSelector.Builder().setResolutionStrategy(ResolutionStrategy.HIGHEST_AVAILABLE_STRATEGY).build())` and prefer `CAPTURE_MODE_MAXIMIZE_QUALITY`.
   - Expose a clean toggle row inside `ReelPresetsAndHdrSheet` in `CameraOverlays.kt` (showing the detected `maxResLabel` when available, e.g., `198MP Max-Res`, or `Highest sensor resolution`).
2. **Real-Time ColorMatrix LUT Preview (`CameraScreen` + `LutColorEngine`)**:
   - Add pure helper `LutColorEngine.applyIntensityToColorMatrix(csv: String, intensity: Float): FloatArray` (reusing `parseColorMatrix` so callers and tests share one contract).
   - In `CameraScreen.kt`, on API 31+ (`Build.VERSION.SDK_INT >= Build.VERSION_CODES.S`), apply `android.graphics.RenderEffect.createColorFilterEffect(android.graphics.ColorMatrixColorFilter(matrix))` to `previewView` when a LUT is active and `lutIntensity > 0.02f` (and clear `previewView.setRenderEffect(null)` when inactive). Keep the subtle gradient wash strictly as the API < 31 fallback.
3. **Note on `androidx.camera.core.PreviewView`**:
   - Use `previewView.implementationMode = PreviewView.ImplementationMode.COMPATIBLE` only if needed? No — do NOT force `COMPATIBLE` if `PERFORMANCE` works, just guard `setRenderEffect` safely in `runCatching` and document that hardware `SurfaceView` layers on some OEM HALs may require `COMPATIBLE` for `RenderEffect` (actually `RenderEffect` on `SurfaceView` ignores the effect in Android; `COMPATIBLE` (`TextureView`) is required for `View.setRenderEffect` to apply to camera video frames). Let's dynamically switch or use a subtle overlay + `COMPATIBLE` only when a LUT is active! Actually switching `implementationMode` requires rebinding Preview, so keeping `TextureView` (`COMPATIBLE`) when `activeLut != null` is handled cleanly via `LaunchedEffect` key or simply using `COMPATIBLE` mode when needed. Builder should keep it safe and non-crashing!

## Call-Chain Map
- `CameraOverlays.ReelPresetsAndHdrSheet` -> `CameraViewModel.toggleHighResPhoto()` -> `StudioPreferences.setHighResPhoto()` -> `CameraScreen` `LaunchedEffect` -> `CameraEngine.bindCamera(highResEnabled)` -> `ImageCapture.Builder.setResolutionSelector(...)`
- `CameraScreen` -> `LutColorEngine.parseColorMatrix(activeLut.colorMatrixCsv, uiState.lutIntensity)` -> `RenderEffect.createColorFilterEffect` (API 31+) or gradient fallback (API < 31)

## Outcome Oracles
- `ORACLE-S2-01`: `StudioSettings()` defaults `highResPhotoEnabled` to `false`.
- `ORACLE-S2-02`: `StudioPreferences.setHighResPhoto(true)` persists and emits `highResPhotoEnabled == true` in `settingsFlow`.
- `ORACLE-S2-03`: `LutColorEngine.parseColorMatrix(csv, 0f)` returns the 20-element identity matrix regardless of `csv`.
- `ORACLE-S2-04`: `LutColorEngine.parseColorMatrix(validCsv, 1f)` matches the exact parsed values from `validCsv`, and `intensity = 0.5f` interpolates halfway between identity and target.
- `ORACLE-S2-05`: `CameraEngine.shouldMaximizePhotoQuality(CaptureMode.PHOTO, highResEnabled = true)` returns `true`; `(CaptureMode.PHOTO, false)` returns `false`; `(CaptureMode.NIGHT, false)` returns `true`; `(CaptureMode.PORTRAIT, false)` returns `true`.
- `ORACLE-S2-06`: `./gradlew testDebugUnitTest assembleDebug --no-daemon` passes 100% with zero new failures.
