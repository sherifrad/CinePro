# Honor 400 Camera Hardware Guide

Hardware data captured directly from a connected **HONOR 400 (`DNY-NX9`, Android 17, Qualcomm Snapdragon 7 Gen 3)** via `adb shell dumpsys media.camera`.

## Camera2 Topology

| Camera ID | Facing | Default Pixel Array | Max-Res Pixel Array | Zoom Range | Key Capabilities |
|---|---|---|---|---|---|
| `0` | Back (Main) | `4064×3048` (12MP binned) | `16256×12192` (**200MP**) | `1.0×–8.0×` | `RAW`, `MANUAL_SENSOR`, `CONSTRAINED_HIGH_SPEED_VIDEO`, `BURST_CAPTURE`, `YUV_REPROCESSING`, `STREAM_USE_CASE` |
| `1` | Front | `4096×3072` (12MP binned) | — | `1.0×–8.0×` | `RAW`, `MANUAL_SENSOR`, `BURST_CAPTURE`, `STREAM_USE_CASE` |
| `2` | Back (Ultrawide/Macro) | `3840×2880` (11MP binned) | — | `1.0×–8.0×` | `RAW`, `MANUAL_SENSOR`, `BURST_CAPTURE`, `STREAM_USE_CASE` |
| `3` | Back (Logical Multi-Cam) | `4064×3048` | — | **`0.4×–10.0×`** | `LOGICAL_MULTI_CAMERA`, `RAW`, `CONSTRAINED_HIGH_SPEED_VIDEO`, `MANUAL_SENSOR`, `BURST_CAPTURE`, `STREAM_USE_CASE` |

> **Important MagicOS HAL Limitation (Measured on `DNY-NX9`)**:
> `dumpsys media.camera` reports `Number of camera devices: 4`, `Number of normal camera devices: 2` (`0` = Back Main, `1` = Front). Cameras `2` (ultrawide/macro) and `3` (`LOGICAL_MULTI_CAMERA`) are hidden from non-privileged third-party Camera2/CameraX apps by Honor's vendor HAL policy, so `0.6×` ultrawide is not exposed to third-party apps unless the package is allowlisted in vendor configuration.

## Pixel-Competitor Mapping on Honor 400
- **Seamless Multi-Lens Zoom (`0.6×` / `1×` / `2×` / `4×`)**: `CameraEngine` prefers `LOGICAL_MULTI_CAMERA` (Camera 3) on the back lens so pinch and pill zoom switch smoothly between the ultrawide (`0.4×–0.9×`) and 200MP main sensor (`1.0×–10.0×`).
- **Dual-Exposure Shadow Lift**: The viewfinder shadow-lift slider maps directly to Camera2 `TONEMAP_MODE_CONTRAST_CURVE` using a monotonic cubic-style shadow curve.
- **200MP High-Res Detection**: `inspectCapabilitiesFromInfo()` probes `SENSOR_INFO_PIXEL_ARRAY_SIZE_MAXIMUM_RESOLUTION` on API 31+ to surface actual sensor ceiling in the Hardware Info & Preset sheet.
- **Night & Portrait Modes**: `NIGHT` selects `CAPTURE_MODE_MAXIMIZE_QUALITY`; `PORTRAIT` requests `CONTROL_EXTENDED_SCENE_MODE_BOKEH_STILL_CAPTURE` when supported by the camera HAL and degrades gracefully to quality-maximized capture otherwise.
- **Video Stabilization**: Enables both OIS (`LENS_OPTICAL_STABILIZATION_MODE_ON`) and EIS (`CONTROL_VIDEO_STABILIZATION_MODE_PREVIEW_STABILIZATION` on API 33+, falling back to `CONTROL_VIDEO_STABILIZATION_MODE_ON`).
- **Optical Horizon Leveler**: Uses `TYPE_ROTATION_VECTOR` with accelerometer fallback for smooth handheld roll guidance.
