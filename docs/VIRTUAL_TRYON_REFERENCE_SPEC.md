# VIP X — Virtual Try-On Reference Specification

Status: design specification only; not an implemented inference backend.

This document records the user-supplied Virtual Try-On prompt pack and translates it into engineering requirements for the existing VIP X clothing feature. It does not replace the existing clothing design, sheer-fabric appearance, lining rules, player, or media pipeline.

## Product invariants

- VIP X remains one Android application and one installable APK.
- The user selects the garment. The model must not invent, substitute, recolor, redesign, or add garments or accessories.
- Preserve the person's identity, face, skin tone, hair, body shape, pose, and the original scene.
- Preserve the garment reference's color, pattern, logo, text, texture, seams, cut, and proportions.
- Fit only the garment to the tracked body. Never reshape the person's body to fit the garment.
- Preserve the existing sheer-look catalog and visual treatment. A sheer outer layer and its opaque lining are separate surfaces; do not remove the lining or turn the garment into an opaque flat fill.
- Camera, selected images, video, and consented screen-analysis must share the app-level try-on engine contract. They must not each create independent model runtimes.
- Media3 playback, HLS/DASH, DRM, audio focus, channel selection, and player lifecycle remain independent of garment inference.
- Local/offline Android inference is the product target. A PC, local-network workstation, paid API, or remote inference service must not be a required runtime dependency.

## Required request contract

A production request must carry:
- PERSON_REF: the current source frame or still image.
- GARMENT_REF: the exact user-selected garment image.
- IDENTITY_REF: a stable reference derived from the selected person/session when identity continuity is required.
- GARMENT_CACHE_KEY: a stable key for the selected garment and its preprocessed features.
- Optional pose landmarks and person/garment masks, with source dimensions and coordinate transforms.
- A monotonically increasing timestamp or frame sequence number.
- A cancellation token/request identity so stale results can be discarded.

The backend must declare whether it supports still-image, video-frame, or live-stream inference. It must report availability, processing time, output dimensions, and a real error when unavailable. A 3D preview is not to be labelled as photorealistic AI generation.

## Universal master prompt

TASK: Virtual try-on. Replace ONLY the clothing on the person in the input.

INPUTS:
- Person reference (image / video frame / live frame)
- Garment reference (the exact item selected by the user)

LOCKED:
- person identity, face, skin tone, hair, body shape, and pose
- background, lighting direction, camera angle, resolution, and aspect ratio

GARMENT (must match exactly):
- color, pattern, logo, text, texture, seams, cut, and proportions
- natural fit to the real body: shoulders, sleeves, waist, and hem
- wrinkles and folds follow body pose and movement

FORBIDDEN:
- generating new clothes
- changing the person or face
- reshaping the body
- altering the background
- adding accessories not in the garment reference

OUTPUT: photorealistic, same resolution and aspect ratio as input.

## Prompt guidance

Positive prompt:
(masterpiece, photorealistic, sharp focus), real person from reference frame, identity preserved, wearing the exact garment from garment reference image, garment color pattern logo texture locked, natural fit to real body proportions, correct shoulders sleeves waist hem, consistent lighting and shadows, original background preserved, same pose, same camera angle.

Negative prompt:
different clothes, new outfit, altered face, changed body shape, changed background, extra accessories, cartoon, painting, blurry, deformed hands, warped garment, mismatched lighting, low quality.

Prompts are guidance, not a deterministic guarantee. Exact logos, text, garment construction, and identity preservation require suitable model conditioning, segmentation/inpainting, and measurable acceptance tests; prompt wording alone cannot guarantee them.

## Still-image workflow

1. Validate both references and their orientation, dimensions, and color space.
2. Detect person pose and segmentation; isolate the garment-edit region.
3. Keep non-garment pixels protected from synthesis.
4. Condition garment synthesis on the exact selected garment and person frame.
5. Composite the generated garment region back into the original frame, preserving protected pixels.
6. Validate output dimensions and aspect ratio; reject empty, malformed, or stale output.
7. Keep the original image unchanged and return a separate result bitmap.

## ComfyUI research graph review

The user supplied a graph using LoadImage, IP-Adapter, OpenPose, Depth ControlNet, KSampler, and SaveImage. It is a research sketch, not a verified production workflow.

Important defect: the graph feeds EmptyLatentImage into KSampler instead of encoding the person image into a latent. It therefore does not implement image-to-image preservation of the person's appearance or background. OpenPose and Depth conditioning alone do not lock the source pixels. The graph also has no explicit garment-region inpainting mask or protected-background composite. A generic IP-Adapter image embedding does not guarantee exact logos, text, seams, or garment geometry.

Before using any ComfyUI graph as a reference, verify node availability, model/checkpoint compatibility, IP-Adapter weights, ControlNet model compatibility, VAE path, masks, dimensions, and actual output. Do not copy the graph into the Android app or describe it as an Android backend.

The suggested OpenPose + Depth and IP-Adapter weights, sampler, steps, CFG, and denoising values are starting points for experiments only. They must be tuned and evaluated against fixed reference pairs; they are not universal settings.

## Video workflow

- Use the same identity reference and garment cache throughout a session unless the user changes them.
- Preserve original frame timestamps and source frame rate; do not hard-code 24 FPS when the input is variable-frame-rate or uses another rate.
- Use bounded processing and latest-frame semantics. Drop stale frames rather than building an unbounded queue.
- Stabilize garment geometry and masks over time. Do not blend whole frames blindly, which causes ghosting and background drift.
- Reuse cached identity/garment features where supported.
- Reassemble video with synchronized source audio and validate duration, timestamps, and A/V sync.

## Live-stream workflow

Camera / authorized frame source -> bounded frame grabber -> shared local try-on engine (identity + garment feature cache) -> bounded result buffer -> display/compositor.

The proposed 30 FPS is a performance target, not a current capability claim. The existing live pose-analysis path throttles inference and keeps at most one frame in flight; do not claim 30 FPS until measured on the target phone. Under load, prefer dropping old frames, preserving responsiveness, and reporting actual inference FPS and latency. Never block or take ownership of the Media3 player/audio pipeline.

## Existing VIP X engine boundary

- MediaPipe remains responsible for body pose and segmentation signals.
- Existing 3D garment rendering remains an immediate/offline preview path and preserves the sheer catalog and lining behavior.
- A real photorealistic synthesis backend must implement the shared GarmentInferenceEngine contract and be installed once from the application composition root.
- Until a real Android-compatible backend is implemented, licensed, and tested, the available photorealistic backend list must remain empty. Do not fake success or silently route to a paid/remote endpoint.
- Mobile-VTON, IDM-VTON, FASHN, OOTDiffusion, CatVTON, and SDXL are research candidates only until their Android runtime, model assets, dependencies, memory/thermal profile, and redistribution rights are independently verified.

## Acceptance gates

1. Person + exact garment reference produces a distinct output image.
2. Face, body shape, pose, and protected background remain unchanged within defined pixel/landmark tolerances.
3. Garment color, pattern, logos/text, seams, cut, and proportions are compared against the selected reference.
4. Sheer outer fabric and opaque lining remain distinct and correctly composited according to the selected VIP X preset.
5. Same engine instance is used across supported app surfaces; cancellation and bitmap ownership are tested.
6. Video tests check temporal flicker, identity drift, garment drift, frame timestamps, and audio synchronization.
7. Live tests measure real FPS, p50/p95 latency, memory peak, dropped frames, and thermal throttling on the target Android phone.
8. Airplane-mode inference succeeds after model acquisition if the backend is advertised as offline.
9. HLS/DASH playback, audio, seeking, DRM, and player lifecycle show no regression.
10. CI build and unit tests pass; physical-device acceptance is still required before declaring the feature complete.

## Status

This is a reference specification only. It does not mean that a photorealistic Android model has been ported, that the supplied ComfyUI graph works, or that 30 FPS live inference has been achieved.
