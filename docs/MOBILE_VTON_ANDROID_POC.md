# Mobile-VTON Android PoC — feasibility and integration gate

Date: 2027-01-01
Target branch: `integration/vipx-idm-sdxl-mediapipe-media`
Status: source/license/device feasibility review. No model weights downloaded, no Android conversion executed, no adapter implemented, and no device benchmark performed.

## Executive decision

Mobile-VTON is a stronger research candidate than the FASHN native CPU spike for a **single-image, fully offline try-on workflow**. It is not yet an Android-ready engine that can be added to VIP X.

Keep it as an isolated research PoC. Do not add it to `GarmentInferenceBackend`, do not register it in `SharedGarmentInference`, do not advertise it as available, and do not change the existing 3D try-on path until all gates below pass.

There are two independent blockers:

1. **License:** the official repository explicitly places both code and checkpoints under CC BY-NC-SA 4.0. This is not a safe license basis for a commercial VIP X release without separate written permission from the rights holders. Attribution alone does not remove the NonCommercial and ShareAlike conditions.
2. **Target-device mismatch:** the published ~80-second result was measured on a Xiaomi 17 Pro Max with Snapdragon 8 Gen 5 / Qualcomm Hexagon NPU. The current development phone identified by Android model RMX5020 is a Realme C75x with MediaTek Helio G81 Ultimate and Mali-G52; it does not have the tested Qualcomm Hexagon NPU. The published latency cannot be extrapolated to this device.

## Verified upstream facts

Official source:
- https://github.com/tmllab/2026_CVPR_Mobile-VTON
- https://zhenchenwan.github.io/Mobile-VTON/
- https://openaccess.thecvf.com/content/CVPR2026/supplemental/Wan_Mobile-VTON_High-Fidelity_On-Device_CVPR_2026_supplemental.pdf
- Model checkpoint: https://huggingface.co/FlashStight/Mobile-VTON

Verified from the official README and source tree:

- The paper reports a 415M-parameter student architecture and 1024x768 output.
- The supplementary deployment report describes an offline Xiaomi 17 Pro Max test using Snapdragon 8 Gen 5 / Qualcomm Hexagon NPU, reporting approximately 80 seconds end-to-end.
- The upstream GitHub repository is Python/PyTorch/Diffusers code. Its README instructs users to create a Conda environment and run Python inference scripts. The repository does not provide a ready-made Android APK, Android SDK, JNI bridge, ONNX export, LiteRT conversion, Qualcomm QNN package, or Android device harness.
- The reference inference script loads multiple components: two try-on/garment denoisers, DINOv2 image encoder, two CLIP text encoders/tokenizers, VAE, custom VAE decoder and scheduler. It runs the diffusion pipeline at 1024x768; the published inference script uses 28 steps and BF16 in its example commands.
- The Hugging Face checkpoint repository is multi-component. The indexed checkpoint tree reports about 3.76 GB for the checkpoint directory. The 415M parameter count must not be mistaken for the complete installed model bundle size.
- The official README explicitly states that code and checkpoints are licensed CC BY-NC-SA 4.0. The GitHub API repository metadata does not expose a standard SPDX license field, so retain the explicit README license statement as the authoritative repository declaration and review each upstream dependency and dataset separately.

## Compatibility with VIP X target phone

The currently identified phone model RMX5020 corresponds to Realme C75x / MediaTek Helio G81 Ultimate / Mali-G52. This is materially different from the Qualcomm Hexagon NPU test platform.

Consequences:

- Do not promise the published 80-second latency on RMX5020.
- Do not plan a Qualcomm QNN backend for this MediaTek device.
- Treat CPU as the guaranteed baseline. Evaluate GPU/delegate execution only after verifying operator coverage and correctness on the actual phone.
- Dynamic RAM extensions or marketing RAM totals are not substitutes for physical memory headroom. Measure peak process RSS/PSS, swap, memory pressure and thermal behavior.
- The first PoC target is a single still image, not camera-live or video. Even a successful ~80-second image workflow cannot satisfy a 30-fps live try-on requirement.

## Integration boundary already present in VIP X

The current branch already defines:

- `GarmentInferenceEngine` with `isAvailable()` and suspend `infer()`.
- `GarmentInferenceRequest` with person bitmap, garment bitmap, optional pose landmarks and segmentation mask.
- `GarmentInferenceResult` with output bitmap, backend, optional confidence and processing time.
- `SharedGarmentInference` as the process-scoped entry point for camera, gallery, video and other app surfaces.

This is a useful integration seam, not proof of an implemented model. The upstream Mobile-VTON pipeline expects richer and specifically prepared conditioning inputs than the current generic request exposes. An adapter must own or receive a deterministic preprocessing stage and must not pretend that arbitrary pose landmarks are equivalent to the paper's expected image/conditioning tensors.

Do not change the existing backend enum or expose a Mobile-VTON option until a real Android runtime and all model assets are packaged and verified.

## Recommended PoC architecture

Keep the experiment isolated from the shipping app first:

1. **License gate**
   - If VIP X will be commercial, stop before copying source, checkpoints or derived model artifacts into the product. Seek a separate written commercial license from the rights holders, covering code, weights, modifications, redistribution, app bundling and downstream distribution.
   - If the project remains strictly non-commercial, document attribution, share-alike obligations, exact upstream commit, checkpoint revision, dependency licenses and dataset restrictions. Obtain legal review before distribution.
   - Do not assume the repository's code license automatically clears datasets, pretrained encoders, tokenizer assets or other third-party weights.

2. **Reproducible reference baseline**
   - Pin the official Git commit and exact checkpoint revision/hash.
   - Run one fixed person/garment pair at batch size 1, 1024x768, using the official settings first.
   - Record all input preprocessing, masks/conditioning, scheduler, seed, step count, precision, output image and runtime versions.
   - Record model loading time separately from warm inference time.
   - Keep the official Python output as the golden reference.

3. **Android conversion feasibility**
   - Inventory every component and operator before selecting ONNX Runtime or LiteRT. Do not assume the whole Diffusers pipeline converts as one graph.
   - Export the two denoisers, image encoder, text encoders and VAE components independently only if their graph boundaries and tensor contracts are stable.
   - Preserve the scheduler and image pipeline in deterministic Kotlin/native orchestration initially.
   - Verify attention lowering, normalization, interpolation, convolution, positional embeddings, dtype handling and dynamic-shape support.
   - Begin with a floating-point reference on host. Introduce FP16/INT8 only as separate measured experiments after parity passes.
   - Qualcomm QNN is not a target backend for RMX5020. Select a MediaTek-compatible route only if the actual device/runtime exposes a supported delegate for the required operators; otherwise CPU/GPU fallback must be measured honestly.

4. **Isolated Android test harness**
   - Build a minimal non-production Android test module/app, not a VIP X UI integration.
   - Load local model files only; airplane-mode test must succeed.
   - Test one image at a time, explicit cancellation, background/foreground transitions, process death, low-memory handling and clean model release.
   - Record cold start, warm latency, per-stage latency, peak RSS/PSS, swap, temperature, battery impact, output dimensions and visual quality.
   - Verify no network sockets or remote inference fallback are used.

5. **VIP X adapter only after acceptance**
   - Add a dedicated backend enum only after the Android engine is real and tested.
   - Implement a `MobileVtonGarmentInferenceEngine` behind `GarmentInferenceEngine`.
   - Keep model loading lazy and process-scoped; prevent duplicate model instances.
   - Serialize inference if the model/runtime is not safely concurrent; bound queues and cancel stale camera frames.
   - Keep still-image generation separate from live/video surfaces. Video must not block the player or camera capture loop.
   - Surface an honest capability state such as `UNAVAILABLE_LICENSE`, `UNAVAILABLE_DEVICE`, `MODEL_NOT_INSTALLED`, `READY`, `RUNNING`, `FAILED`; never silently substitute the existing 3D preview and label it AI output.

## Acceptance gates

No shipping integration until all are true:

1. Written license clearance appropriate to VIP X distribution and commercial status.
2. Exact model/checkpoint/dependency provenance and hashes recorded.
3. Golden reference inference reproduced from the official source.
4. Android graph conversion/operator coverage documented for every component.
5. Numerical parity and visual garment-fidelity review pass against golden outputs.
6. Offline execution verified on the actual target phone.
7. Cold/warm latency, peak memory, swap, sustained thermal and battery tests recorded.
8. Cancellation, lifecycle, low-memory and repeated-run stability tests pass.
9. Existing 3D try-on and camera/video playback regressions remain absent.

## Current status

| Item | Status |
|---|---|
| Official research and code identified | موجود |
| 415M / 1024x768 / 80s flagship claim checked against supplementary material | موجود |
| CC BY-NC-SA 4.0 restriction verified in official README | موجود |
| Target phone / NPU mismatch identified | موجود |
| Android export / LiteRT / ONNX implementation | غير موجود |
| VIP X Mobile-VTON adapter | غير موجود |
| Actual RMX5020 benchmark | غير موجود |
| Commercial distribution permission | غير مثبت |
| Production readiness | غير مثبت |

## Final decision

Proceed with a **license-gated, isolated feasibility PoC only**. Do not integrate Mobile-VTON into the shipping VIP X app yet. On the current RMX5020 phone, the flagship NPU result is not representative; the PoC must measure a real CPU/GPU path and may legitimately conclude that this device is unsupported for photorealistic local generation.

This research decision does not alter the VIP X product baseline: preserve the existing try-on design, the existing 3D path, the shared inference entry point, and the camera/video playback pipeline.
