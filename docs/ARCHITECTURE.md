# Architecture Overview

CineReel Pro follows a layered Android architecture separating UI, state orchestration, hardware engines, persistence, security, and background sync.

## Layers

| Layer | Package | Responsibilities |
|---|---|---|
| **UI (Compose M3)** | `com.example.ui.*` | `CameraScreen`, `ProHudOverlay`, `CameraOverlays`, `AudioRackSheet`, `TeleprompterOverlay`, `ColorLabScreen`, `StudioGalleryScreen` |
| **State (ViewModels)** | `com.example.viewmodel.*` | `CameraViewModel`, `ColorLabViewModel`, `StudioGalleryViewModel`; isolates high-frequency flows (histogram, peaking, roll, audio) from the root viewfinder |
| **Hardware Engines** | `com.example.engine.*` | `CameraEngine` (CameraX + Camera2 interop), `AudioMonitorEngine` (AudioRecord + NoiseSuppressor), `HorizonSensorEngine` (Rotation Vector + fallback), `LutColorEngine` (3D `.cube` extraction/import/export) |
| **Data & Persistence** | `com.example.data.*` | Room (`StudioDatabase`, `StudioDao`, `Entities`), `StudioPreferences` (DataStore), `StudioRepository` |
| **Security** | `com.example.security.*` | `InputSanitizer` (path traversal & Drive query escaping), `SecureTokenCipher` (AES-256-GCM via Android Keystore) |
| **Background Sync** | `com.example.sync.*` | `DriveAuthManager`, `DriveApiService` (multipart/related upload), `DriveUploadWorker` (WorkManager foreground dataSync) |

## Key Design Decisions
- **Zero-Contention Audio Handoff**: `AudioMonitorEngine.pauseForVideoRecording()` synchronously stops and releases `AudioRecord` before CameraX `Recorder` opens the microphone, then resumes cleanly after recording stops.
- **Per-Frame Zero-Churn Analysis**: `CameraEngine.analyzeFrame()` reuses preallocated scratch arrays (`lumaBinsScratch`, `rBinsScratch`, `gBinsScratch`, `bBinsScratch`, `edgeScratch`, `zebraScratch`) and throttles analysis based on recording and thermal state.
- **Confined File Operations**: All `.cube` LUT imports, exports, and deletes pass through `InputSanitizer.isFileConfinedInDir()`.
- **Encrypted Cloud Tokens**: OAuth tokens are encrypted with AES-256-GCM and unique IVs before storage in DataStore.
