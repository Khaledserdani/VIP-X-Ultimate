# VIP X — Unified try-on and media integration

## User-approved scope

This integration track preserves the existing VIP X project and adds the requested
capabilities as complementary engines:

- IDM-VTON for garment-conditioned photorealistic virtual try-on.
- Stable Diffusion XL as an optional synthesis/refinement backend.
- MediaPipe for on-device pose/body landmarks and segmentation signals.
- Existing 3D garment rendering as an immediate/offline fallback.
- Existing live camera, media capture, channel grid, player, audio session,
  HLS and DASH paths remain part of the product and may be improved in this track.
- Cloud Worker response/security behavior is audited and adjusted only where
  required for compatibility; security controls are not removed blindly.

## Current verified baseline on main

- Android uses Kotlin, Jetpack Compose, CameraX and MediaPipe Tasks Vision.
- `LiveFrameProcessor` bounds camera/screen frame work to one in-flight task.
- `LiveCameraPanel` currently renders the garment through the existing 3D mesh
  pipeline; it is not an IDM-VTON or SDXL implementation.
- Media3 ExoPlayer, HLS, DASH and MediaSession dependencies are already present.
- `cloud/worker.js` currently exposes an authenticated `/api/chat` route. It
  does not contain the X-Frame-Options/CSP-removal middleware from the submitted
  experimental snippets.
- The Android manifest currently declares the media playback/session services.

## Engine boundaries

1. **Frame source** — CameraX or consented MediaProjection. Owns capture lifecycle.
2. **Body understanding** — MediaPipe pose/segmentation. Emits landmarks and masks.
3. **Garment inference** — IDM-VTON, SDXL, or existing 3D fallback. Does not own
   capture or playback.
4. **Temporal stabilization** — tracks pose/garment regions across timestamps;
   must avoid naive whole-frame blending and ghosting.
5. **Composition/display** — presents the newest completed frame without blocking
   the source or player.
6. **Media playback** — separate Media3 playback/session path. Try-on changes must
   not stop, replace, or mutate channel playback/audio sessions.

The new `GarmentInferenceEngine` contract is the first code seam for pluggable
inference backends. It is not itself a claim that IDM-VTON or SDXL weights have
been installed or that a backend is already operational.

## Runtime and model constraints

IDM-VTON's submitted setup is a Python/PyTorch/CUDA environment and its model
weights are far too large to bundle into the Android APK. SDXL is also not a
practical direct Android dependency in its standard form. The Android app should
therefore use explicit, user-configured inference adapters (for example, a
local-network workstation or an optional compatible endpoint) while keeping
MediaPipe and the existing 3D path on-device. No paid endpoint or automatic
paid fallback is introduced. A later Android-native model requires separate
device, memory, thermal and quality validation.

IDM-VTON's upstream license must be reviewed before redistribution or commercial
deployment. Do not bundle its weights or redistribute its code without satisfying
the applicable license terms.

## Media and security compatibility

- HLS/DASH and other supported stream protocols are evaluated against the
  existing Media3 player/session implementation; add protocol support through
  explicit MediaSource/MediaItem configuration and tests, not by replacing the
  player's lifecycle wholesale.
- Preserve authentication, input validation, CORS allowlists, and secret isolation.
- If a specific response header blocks a required, legitimate embedding flow,
  scope the adjustment to that route and origin. Do not globally strip security
  headers.
- The current Worker source has no blanket security-header removal code to port.

## Acceptance gates before calling this integrated

- Android debug build and unit tests pass.
- Camera permission/start/stop and MediaPipe tracking remain functional.
- Each inference backend reports its real availability; no fake success state.
- A valid garment/person pair returns a rendered frame with errors surfaced.
- Live processing stays bounded; no unbounded frame queue or stale-frame buildup.
- Playback regression: authorized HLS and DASH streams continue to play with
  audio, seeking and lifecycle/session controls intact.
- Security review confirms secrets are not in the APK or logs and no global
  security-header stripping was introduced.
- Real-device APK testing is still required before claiming phone acceptance.
