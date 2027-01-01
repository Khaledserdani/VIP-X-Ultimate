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

The product target is a phone-only, free, on-device engine. A PC, local
network workstation, paid API or remote inference service is not an acceptable
required dependency. IDM-VTON and standard SDXL remain research/reference
backends only; their Python/CUDA deployment is not an Android implementation.

Mobile-VTON is now the first Android deployment candidate because its paper
reports on-device inference and its model is substantially smaller than common
server VTON systems. However, the official repository still exposes Python
inference scripts and CC BY-NC-SA 4.0 code/checkpoints, not a ready-made Android
library. Before integration, the model graph, operators, precision, tokenizer /
encoder assets, memory peak and runtime compatibility must be independently
verified and its non-commercial/share-alike terms must be respected. Do not
bundle its weights in VIP X or present it as an implemented backend yet.

FASHN VTON 1.5 remains a secondary research candidate: the main project is
Apache-2.0, but its current Python/PyTorch pipeline is not Android-native and
the separate human-parser model has its own licensing conditions. No paid
endpoint or automatic network fallback is permitted. The existing 3D renderer
may remain as a clearly labelled preview fallback, never as a false claim of
photorealistic generation.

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


## Shared application-wide engine entry point

`SharedGarmentInference` is the process-scoped entry point added for
camera, gallery images, video and consented screen capture. UI surfaces must not
construct independent routers or own model lifetimes. The application-level
composition root installs the available engine set once; individual screens
submit inference requests and render returned frames. Screens must never close
the process-wide router.

The shared entry point currently wraps the existing router contract only. It
does not create a photorealistic backend, download weights, or claim model
availability. Until a real on-device adapter is implemented and registered,
`availableBackends()` must remain empty and inference must return an
explicit not-initialized/unavailable error. This prevents UI surfaces from
mistaking the 3D preview for AI-generated try-on.

The process registry rejects empty installations and duplicate registrations
for the same backend. This is intentional: an empty list must not mark the
application as configured, and ambiguous backend selection must not depend on
registration order. The repository currently has no custom Android
`Application` class or application-level composition root. Do not add an
empty-install bootstrap merely to make the singleton appear initialized.
Introduce the application root when a real, validated Android engine can be
constructed there; install that engine set exactly once and keep shutdown
ownership at process scope, never in an Activity or Composable.

## Shared integration sequence

1. Implement and validate one Android-compatible on-device backend adapter.
2. Register it once at the application composition root through
   `SharedGarmentInference.install(...)`.
3. Route gallery still-image requests through the shared entry point first.
4. Reuse the same request/result contract for camera snapshots and selected
   video frames; preserve the one-in-flight/latest-frame bounds.
5. Add screen-capture requests only with Android's explicit user consent.
6. Keep playback and media-library browsing independent of model lifecycle.
7. Add tests proving every surface uses the same registered engine instance,
   plus cancellation, bitmap ownership, memory-pressure and airplane-mode tests.

No UI surface is considered integrated merely because it displays the shared
engine status. Completion requires an actual generated image from the on-device
model and successful offline execution after model acquisition.

## Mobile-VTON source-level feasibility audit (2026-12-29)

The official `tmllab/2026_CVPR_Mobile-VTON` repository was inspected at its
`main` branch. Its README documents a Conda/Python environment and Python
inference entry points (`inference.py`, `inference_dc.py`); it does not provide
an Android module, Kotlin/Java API, JNI bridge, Gradle sample, or a checked-in
ONNX, TFLite, LiteRT or Core ML export. The repository's README states that its
code and checkpoints are CC BY-NC-SA 4.0. This is a source-level observation,
not a runtime test.

The VITON-HD inference entry point assembles a multi-model pipeline rather than
one self-contained network:

- two CLIP tokenizers and two CLIP text encoders;
- a DINOv2 image encoder for garment image features;
- an SD3-style VAE encoder plus a separately defined custom VAE decoder;
- two custom UNets (garment feature extraction and try-on denoising);
- a FlowMatch Euler scheduler and an IP-Adapter image-conditioning path;
- a custom Diffusers pipeline that coordinates the above components.

The checked-in inference script defaults to 1024x768 inputs, batch size 8 and
28 denoising steps (the DressCode entry point also supports a smaller 512x384
configuration). It loads model components from an external checkpoint
directory and relies on PyTorch, torchvision, Diffusers, Transformers,
Accelerate and custom Python model code. The pipeline repeatedly invokes the
garment UNet inside the denoising loop and passes intermediate feature tensors
to the try-on UNet. Therefore exporting only the final UNet would not reproduce
the complete inference behavior.

### Engineering decision

Do not attempt a blind whole-pipeline conversion or claim that ONNX/LiteRT
support is established. The next valid experiment is a bounded export
feasibility spike, outside the production app:

1. Inventory exact checkpoint files, tensor shapes, parameter counts and
   checkpoint/config provenance for every component.
2. Identify custom attention processors, dynamic control flow, scheduler
   operations and cross-model feature interfaces that an Android runtime would
   need to reproduce.
3. Export and validate one isolated component at a time (starting with the
   garment image encoder or VAE encoder), comparing numerical outputs against
   the upstream PyTorch implementation on fixed test tensors.
4. Record unsupported operators, dynamic-shape constraints, quantization error,
   peak memory and device delegate coverage before selecting LiteRT or ONNX
   Runtime Mobile.
5. Only proceed to a full backend when the complete multi-stage graph can run
   offline on the target phone with acceptable quality, memory, thermal load
   and latency, and when the license permits the intended distribution.

Until those gates pass, Mobile-VTON remains a research candidate and must not
be registered as an available `GarmentInferenceEngine`. The current empty
backend list is the correct and honest runtime state.


## Runtime wiring audit — 2026-12-29

A source-level audit of the current integration branch confirms that the shared
engine contract is still a foundation, not an active application feature:

- `MainActivity` does not call `SharedGarmentInference.install`,
  `availableBackends`, or `infer`. The manifest has no custom
  `android:name` application composition root. The process registry therefore
  remains unconfigured by the current app startup path.
- `GarmentInferenceEngine` has no concrete implementation in the audited
  source. Its backend enum currently lists IDM-VTON, Stable Diffusion XL and
  Existing 3D; it does not yet include FASHN VTON.
- `LiveCameraPanel` sends frames through `LiveFrameProcessor`,
  `MediaPipeWorldRigAdapter`, `Vipx3DSceneBuilder` and
  `Vipx3DClothRuntime`, then displays `Vipx3DPreview`. It does not invoke
  the shared inference router. This is a tracked 3D overlay, not a generated
  photorealistic try-on image.
- The audited gallery/media activity, video pose analysis and screen-capture
  service contain no references to `SharedGarmentInference` or
  `GarmentInferenceEngine`. Their current image/video/screen paths are not
  yet routed through a common synthesis engine.
- The present `GarmentInferenceRequest` carries a person bitmap, garment
  bitmap, optional pose landmarks and optional segmentation mask. That is not
  the complete FASHN model signature. FASHN's model forward requires noisy
  image `x`, floating `times`, clothing-agnostic person image
  `ca_images`, garment image `garment_images`, person pose image
  `person_poses`, garment pose image `garment_poses`, boolean conditional
  `mask`, and integer `garment_categories`. Its preprocessing pipeline also
  performs pose estimation, human parsing, category-specific region selection,
  resize/padding and normalization. A FASHN adapter must own or explicitly
  receive these preprocessing products; it cannot map the current request
  fields one-to-one and claim parity.

### Updated implementation order

1. Keep the current UI honest: label the camera garment overlay as 3D preview,
   not AI-generated try-on, until an actual synthesis result is rendered.
2. Define the FASHN preprocessing boundary and typed tensor contract separately
   from the generic engine request. Preserve the current shared request for
   surface-level person/garment input, but make the adapter responsible for
   producing the exact model tensors (or introduce a typed prepared-input
   object with explicit ownership).
3. Implement and validate the preprocessing operators and one fixed-shape
   model forward outside the app; compare against upstream PyTorch golden
   tensors before selecting an Android runtime.
4. Only after an executable Android backend exists, add the FASHN enum value,
   concrete engine, application composition-root installation and still-image
   gallery route. Then expand to camera snapshots, video frames and consented
   screen frames under bounded latest-frame/cancellation rules.
5. Do not add a placeholder engine, register an unavailable model, or change
   the existing Media3 playback path to make the integration appear complete.

This audit is based on repository source inspection and upstream FASHN source
inspection. It is not a runtime inference test, Android device test, export,
or performance measurement. The CI green runs validate the current app build
and tests only; they do not validate FASHN execution.


## FASHN preprocessing dependency boundary — source-confirmed 2026-12-29

The upstream `TryOnPipeline.__call__` implementation was inspected directly.
A production adapter cannot start at the current two-bitmap request and jump
straight into `TryOnModel.forward`. The required preparation sequence is:

1. Convert both inputs to RGB PIL images and apply the upstream aspect-preserving
   pre-resize transform (fit within a square whose side is the model's maximum
   input dimension; the default model shape is 864×576).
2. Run DWPose on the person image and on a model-photo garment image. Upstream
   DWPose receives BGR NumPy arrays. For a flat-lay garment photo, upstream
   substitutes dummy garment keypoints instead of running garment pose.
3. Render person and garment keypoints into separate grayscale pose maps.
4. Run FashnHumanParser on both original pre-resized images.
5. Resolve category-specific body-coverage labels, then create the
   clothing-agnostic person image and processed garment image from parser
   segmentation outputs. The segmentation-free option changes the person
   masking path; flat-lay input changes the garment masking path.
6. Resize and pad all four conditioning images to the model's 576×864
   width/height target. Pose maps use nearest-neighbour-exact interpolation;
   the clothing-agnostic person image uses the upstream memory-padding option.
7. Convert HWC uint8 arrays to batched tensors, normalize pixel values to
   [-1, 1], and cast conditioning images/pose maps to the selected inference
   dtype. Category IDs are integer tensors (tops=1, bottoms=2, one-pieces=3).
8. The sampler creates the initial noisy latent/image state `x` and timestep
   values; these are not raw input bitmaps and must not be fabricated by the
   Android UI. After sampling, the upstream pipeline unpads the generated
   result before returning the output image.

### Android implications

- The existing MediaPipe live-camera landmarks are not automatically equivalent
  to FASHN's DWPose keypoints or rendered pose maps. A conversion would require
  a verified skeleton mapping, coordinate convention, confidence/visibility
  handling and golden-image parity; until then, use the upstream DWPose path
  for any feasibility prototype.
- The current Gradle dependencies include MediaPipe Tasks Vision and LiteRT-LM,
  but no FASHN-specific DWPose runtime, human parser, image preprocessing
  implementation, MMDiT runtime, or model assets. The upstream pipeline expects
  two DWPose ONNX checkpoint files plus its human-parser model in addition to
  the MMDiT checkpoint. Their mobile execution, model licenses, size and
  runtime compatibility are separate gates.
- The upstream Python pipeline chooses FP32 by default and BF16 only when
  CUDA reports support. That is not evidence that the Android target supports
  BF16 or that an Android delegate can execute the graph efficiently.
- Keep preprocessing as an explicit component boundary with its own tests.
  Do not label a MediaPipe pose bitmap as a FASHN pose tensor unless the
  upstream keypoint/rendering parity has been demonstrated.

These are source-derived requirements, not a port or runtime implementation.
No DWPose, parser or MMDiT model has been downloaded or run on Android.
