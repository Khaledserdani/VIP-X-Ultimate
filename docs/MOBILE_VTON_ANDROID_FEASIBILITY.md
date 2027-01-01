# Mobile-VTON Android feasibility decision (2026-12-29)

## Decision

Do **not** integrate Mobile-VTON into the VIP X Android runtime yet. Keep it as a research candidate and do not expose it as an available backend in the app. The official repository is real and public, but its published implementation is not an Android application or a ready-to-call Android inference library.

This decision does not block the existing CameraX + MediaPipe + 3D try-on path. It also does not alter Media3, HLS/DASH, audio, channel playback, or the Cloud Worker.

## What was verified

Sources inspected:
- Official code: https://github.com/tmllab/2026_CVPR_Mobile-VTON
- Official README: https://github.com/tmllab/2026_CVPR_Mobile-VTON/blob/main/README.md
- Official inference entry point: https://github.com/tmllab/2026_CVPR_Mobile-VTON/blob/main/inference.py
- Official inference commands: https://github.com/tmllab/2026_CVPR_Mobile-VTON/blob/main/inference.sh
- Project page: https://zhenchenwan.github.io/Mobile-VTON/
- CVPR 2026 supplementary material: https://openaccess.thecvf.com/content/CVPR2026/supplemental/Wan_Mobile-VTON_High-Fidelity_On-Device_CVPR_2026_supplemental.pdf

Findings:
1. The official README instructs users to create a Conda environment and run Python inference scripts. The inference code imports PyTorch, torchvision, Accelerate, Diffusers, Transformers, custom model modules, and a checkpoint directory.
2. The reference inference script runs a 1024x768 generation pipeline with 28 diffusion steps. The provided shell examples use Accelerate with four processes and batch sizes of 16. These are research/evaluation commands, not an Android runtime contract.
3. The official repository does not provide a Kotlin/Java Android sample, Android Gradle module, JNI bridge, ONNX export, TFLite/LiteRT model package, or documented Android API in the inspected README and inference files.
4. The official README links to a Hugging Face checkpoint. A public checkpoint mirror page reports approximately 3.76 GB; this is a download/storage consideration, not proof that the complete model is Android-deployable or that the mirror is the canonical release.
5. The project page describes a 415M-parameter model and offline mobile execution. The CVPR supplementary material reports a full 1024x768 inference time of approximately 80 seconds on a Xiaomi 17 Pro Max with Snapdragon 8 Gen 5 / Hexagon NPU, using INT8. This is a paper-reported result on that specific high-end device, not a measured result on VIP X target phones.
6. The official README states that both code and checkpoints are under CC BY-NC-SA 4.0. This is non-commercial and share-alike. Do not bundle or redistribute these assets in VIP X or use them commercially unless separate permission or a compatible license is obtained.
7. The README refers to `environment.yaml`, but the current Git tree stores the file under the literal path ` environment.yaml` (with a leading space). The file pins Python 3.10, PyTorch 2.0.1 with CUDA 11.8, CUDA-specific torchvision/torchaudio, and `onnxruntime-gpu`; this confirms a GPU/CUDA research environment, not an Android deployment. The README's documented `conda env create -f environment.yaml` command will not find the oddly named file unless the path is corrected.

## Free/offline policy for VIP X

- No paid inference API, Replicate endpoint, subscription, or automatic cloud fallback.
- Network access may be used once to download model files only when the user explicitly chooses to do so; inference must then be demonstrably local/offline.
- Model weights must be stored outside the APK where practical, with checksum verification, version metadata, storage-space checks, and an explicit delete-model control.
- The UI must distinguish: model not downloaded, license/permission unavailable, unsupported device, loading, running locally, out of memory, and inference failure.
- Do not claim offline support until the same person/garment test succeeds in airplane mode after initial model download.

## Conditions required before reconsidering integration

1. Resolve the licensing/permission issue for the intended distribution and use.
2. Obtain a documented Android-compatible model export or implement and validate a genuine Android runtime port. A Python script or ONNX Runtime dependency alone is not an export.
3. Verify all required submodels, tokenizers, encoders, VAE components, scheduler, preprocessing, and postprocessing are included and compatible.
4. Measure cold start, warm inference latency, peak RAM, NPU/GPU/CPU utilization, thermal throttling, battery use, and output quality on representative Android devices.
5. Demonstrate repeated local inference in airplane mode, with no network requests after model download.
6. Add bounded inference scheduling and cancellation so camera capture cannot create an unbounded queue. Do not run a full diffusion model on every camera frame unless measured performance proves it safe.
7. Keep the current 3D overlay as the immediate fallback and preserve the media playback subsystem unchanged.

## Current VIP X integration status

The existing `GarmentInferenceEngine` is an interface/router only. There is no verified Mobile-VTON, IDM-VTON, or SDXL implementation connected to `LiveCameraPanel`. The current CameraX + MediaPipe + 3D path remains the only implemented local try-on path in this branch. Do not report photorealistic AI try-on as implemented until an actual backend returns frames and passes device tests.


## Additional candidate checked: FASHN VTON v1.5

FASHN VTON v1.5 is a stronger licensing candidate for future VIP X evaluation than Mobile-VTON:
- Official repository: https://github.com/fashn-AI/fashn-vton-1.5
- The repository's LICENSE is Apache-2.0; the README states that the main model weights are approximately 2 GB and provides a Python `TryOnPipeline` API.
- The official install path is Python/PyTorch, with ONNX Runtime GPU for DWPose. The model is stored in BF16 for supported Ampere+ GPUs and converts to FP32 on older hardware or CPU. This is not an Android-native runtime and does not prove acceptable Android RAM, latency, or thermal behavior.
- The pipeline also downloads the FASHN human-parser weights (~244 MB) on first use. The human-parser repository says its model inherits the NVIDIA Source Code License for SegFormer. That is a separate license obligation and must be reviewed before bundling or redistribution. Do not treat the entire dependency stack as Apache-2.0 solely because the main repository is Apache-2.0.
- This makes FASHN a candidate for a free local research/build evaluation on suitable hardware, but not yet an offline Android feature. Do not add it as an available Android backend until the full dependency licenses, model formats, runtime port, memory use, and real-device performance are validated.

Official files checked:
- https://github.com/fashn-AI/fashn-vton-1.5/blob/main/README.md
- https://github.com/fashn-AI/fashn-vton-1.5/blob/main/LICENSE
- https://github.com/fashn-AI/fashn-human-parser/blob/main/README.md

Decision update:
- Mobile-VTON remains blocked for redistribution/use in a product by its CC BY-NC-SA 4.0 terms unless separate permission is obtained.
- FASHN VTON v1.5 is the preferred permissive-license research candidate, but is still Python/GPU-oriented and not Android-ready.
- No paid APIs or cloud inference have been added. The current 3D Android path remains the only verified on-device try-on implementation.

## Source-level graph audit (verified against official inference.py and pipeline)

A deeper read of the actual model-loading and denoising code confirms the concrete inference graph used by the VITON-HD entry point:

1. Two CLIP tokenizers and two CLIP text encoders (`text_encoder`, `text_encoder_2`).
2. A DINOv2 image encoder loaded from the checkpoint's `image_encoder` subfolder, with its image processor.
3. The SD3.5-large VAE encoder (`vae`) used to encode both the person/conditioning image and the garment image.
4. A separate custom decoder loaded from `vae_decoder/decoder.json` and `vae_decoder/decoder.pt`; it is not simply the stock VAE decoder.
5. Two custom Diffusers UNets loaded independently: `denoiser_garment` and `denoiser` (try-on).
6. A FlowMatch Euler scheduler, prompt/negative-prompt embedding assembly, IP-Adapter image conditioning, image preprocessing, latent initialization, and final decode/postprocessing.

The pipeline's denoising loop calls the garment UNet to obtain garment features, then supplies those features to the try-on UNet for noise prediction, and advances the latent state through the scheduler on every inference step. The custom garment and try-on transformer blocks explicitly return/consume intermediate garment features. Consequently, the two UNets cannot be treated as unrelated export artifacts: their tensor shapes, feature ordering, attention implementations and execution sequence form part of the model contract.

### Consequences for an Android export spike

- The smallest meaningful first experiment is not to export the whole try-on pipeline. Export a bounded image encoder or VAE encoder first, with fixed representative inputs and numerical parity tests against PyTorch.
- A successful encoder export proves only that component. It does not prove that either custom UNet, the custom decoder, scheduler, or complete try-on graph can run on Android.
- The custom UNets contain extensive attention, residual, normalization, interpolation and model-specific block code. Operator coverage and memory must be measured from the actual exported graphs, not inferred from the presence of ONNX Runtime in the research environment.
- The source-level graph audit is static inspection only. No checkpoint was downloaded, no model was executed, no ONNX/LiteRT export was produced, and no Android device benchmark was performed in this audit.

This graph inventory supersedes any simplified component list: the official VITON-HD inference script loads two CLIP encoders, DINOv2, the VAE encoder, the custom VAE decoder, two custom UNets and the scheduler. The optional text-encoder paths visible in the generic pipeline class are not evidence that the VITON-HD entry point loads those additional encoders.

## FASHN VTON v1.5: deeper model-graph comparison (official source audit)

The official FASHN repository was inspected beyond its README, including `src/fashn_vton/pipeline.py` and `src/fashn_vton/tryon_mmdit.py`.

Unlike Mobile-VTON's two-UNet + CLIP/DINO/VAE pipeline, FASHN's main garment synthesis stage is a single custom MMDiT `TryOnModel` checkpoint (`model.safetensors`). The pipeline still requires separate preprocessing models and image preparation:

- DWPose ONNX models for person/garment pose estimation;
- FASHN human-parser weights for semantic parsing;
- clothing-agnostic and garment preprocessing, pose rendering, resize/pad and tensor normalization;
- the main MMDiT try-on model and rectified-flow Euler sampling.

The checked-in `TryOnModel` defaults to input shape 864×576, hidden size 1280, 10 attention heads, 8 double-stream blocks, 16 single-stream blocks, patch size 12, and a four-block patch mixer. Its attention calls PyTorch `scaled_dot_product_attention`; positional encoding uses RoPE and tensor reshaping/einsum operations. The pipeline defaults to 30 sampling timesteps. Its classifier-free-guidance helper duplicates tensor inputs along the batch dimension before the forward pass, which has a direct peak-memory implication.

### Relative assessment

FASHN is the better first *research candidate* for a bounded Android port than Mobile-VTON because its synthesis graph is one custom MMDiT model rather than two cooperating custom UNets plus multiple text/image encoders and a VAE pair. However, that is a relative architecture advantage only:

- The published implementation remains Python/PyTorch, and the repository does not provide an Android Gradle module or a documented Android inference API.
- The ONNX models in the repository are for DWPose, not the main MMDiT try-on checkpoint.
- Exporting the MMDiT requires validating SDPA, RoPE, einsum, attention, patch mixing, dynamic tensor shapes, and the full sampling loop on the chosen Android runtime.
- The pipeline's 864×576 working resolution, 1280 hidden width, 30 iterative model calls and CFG batch duplication require measured memory and thermal profiling. No safe Android performance estimate can be inferred from the source alone.
- The human parser is a separate dependency with a separate NVIDIA Source Code License. The main Apache-2.0 repository license does not automatically relicense that dependency or model weights.

### Recommended experiment order

If a permitted, redistributable checkpoint and a suitable test environment become available, prioritize FASHN over Mobile-VTON for the first porting spike:

1. Verify exact model and human-parser weight licenses and redistribution permissions.
2. Run the official pipeline once on a known fixed pair of images and preserve the input/output tensors and preprocessing metadata as golden references.
3. Export the main MMDiT as a fixed-shape graph, initially without pretending DWPose/parser are part of that export.
4. Validate numerical parity for a single model forward pass, then validate the complete 30-step rectified-flow sampler.
5. Separately validate DWPose and human-parser mobile execution, then the full preprocessing-to-output pipeline.
6. Profile peak RAM with CFG enabled/disabled, latency, sustained thermal behavior and output quality on the actual target Android phone.

This remains a source-only assessment. No FASHN weights were downloaded or executed, no export was produced, and no Android-device result exists. Do not register FASHN as an available app backend yet.

## FASHN pipeline execution contract and Android port boundary

A further source audit of `TryOnPipeline.__call__`, `_sample`, and `TryOnModel.forward_for_cfg` makes the end-to-end contract explicit.

### Required inputs and preprocessing
The synthesis model does not accept only two raw RGB images. The official pipeline first:
1. Resizes person and garment images for pose detection.
2. Runs DWPose on the person and (for model-worn garment photos) on the garment; flat-lay garments use dummy garment keypoints.
3. Runs the human parser on both images.
4. Derives category-specific body coverage and semantic label sets for tops, bottoms, or one-pieces.
5. Creates a clothing-agnostic person image and a processed garment image.
6. Draws grayscale person/garment pose maps, then resizes and pads all four image tensors to the model's 864×576 working shape.
7. Normalizes tensors to [-1, 1] and supplies category IDs.

The core model's conditional input is therefore the noisy output image, clothing-agnostic person image, person pose map, garment image, garment pose map, and garment category. An Android implementation that omits or approximates these stages is not equivalent to the reference pipeline.

### Sampling and memory implication
The official sampler initializes a full-resolution RGB noise tensor and performs 30 rectified-flow Euler updates by default. Each update calls `forward_for_cfg`. That helper concatenates the conditional and unconditional copies of every tensor along the batch dimension, constructs the conditional-drop mask, executes one doubled-batch model forward, then splits the output into conditional and unconditional predictions. The sampler combines these predictions using guidance and updates the image latent/state.

This confirms a significant peak-memory risk: CFG doubles the model's batch dimension during each main forward pass. Any mobile optimization (e.g. sequential conditional/unconditional passes, reduced resolution, fewer steps, or attention changes) changes runtime/memory behavior and must be validated for output parity and visual quality rather than assumed equivalent.

### Port boundary and recommendation
The first export spike must be the isolated `TryOnModel.forward` at fixed 864×576, batch 1, with precomputed input tensors and a controlled mask/category/timestep. It must not attempt to export the whole Python pipeline at once. After single-forward parity is established, test the full sampler and then add DWPose, parser and image preprocessing as separate Android components.

No such export or parity run has been performed yet. This section records the reference contract only; it does not claim an Android implementation or successful inference.

## FASHN MMDiT sequence-length and attention feasibility check

Using the checked-in model defaults, the 864×576 image is patchified with 12×12 patches:
- person/noisy-image stream: (864/12) × (576/12) = 72 × 48 = 3,456 tokens;
- garment stream: likewise 3,456 tokens;
- after the two streams are concatenated for the 16 single-stream blocks: 6,912 tokens.

The 8 double-stream blocks perform image and garment attention in their two streams while using the joint positional embedding layout. The 16 single-stream blocks operate after concatenation, so their attention sequence is 6,912 tokens per sample. The CFG helper doubles the sample batch during the normal conditional/unconditional forward. These dimensions make attention implementation and intermediate activation memory the primary Android export risks, not just the raw checkpoint file size.

This token arithmetic is derived from the model's fixed default input and patch dimensions; it is not a measured RAM figure. A mobile runtime might use fused/memory-efficient attention rather than materializing the full attention matrix, but that capability and numerical parity must be verified on the target Android delegate. If unsupported, a naïve attention lowering could be prohibitively memory-heavy.

The parser license was also checked against the parser repository's own README and LICENSE: it explicitly says the underlying fine-tuned SegFormer inherits NVIDIA's SegFormer Source Code License. This is a separate licensing condition from the main FASHN repository's Apache-2.0 license and must be cleared before bundling parser weights in a distributed APK.

## Target-device correction and Mobile-VTON PoC decision — 2027-01-01

The Android device currently associated with this development session reports model **RMX5020**, corresponding to Realme C75x with MediaTek Helio G81 Ultimate and Mali-G52 graphics. This is not the Xiaomi 17 Pro Max / Snapdragon 8 Gen 5 / Qualcomm Hexagon NPU used in the paper's ~80-second demonstration.

This changes the practical interpretation of the published result:

- The ~80-second result is a flagship-specific paper measurement, not a performance estimate for RMX5020.
- Qualcomm Hexagon / QNN execution cannot be assumed or selected for this MediaTek device.
- Treat CPU as the known fallback. GPU or vendor delegate support must be demonstrated for the exact graph and device; do not infer it from generic ONNX Runtime or LiteRT availability.
- A successful offline benchmark on the Xiaomi flagship does not establish that the model will fit or run acceptably on this phone. Measure peak RSS/PSS, swap, cold/warm latency, thermal state, battery impact and repeated-run stability locally.
- The first meaningful target, if the license gate is cleared, is one still image. Do not attempt camera-live or video inference with an 80-second image-generation pipeline.

### Official repository deployment gap

The official repository was rechecked at its current public main branch. It remains a Python/PyTorch/Diffusers research implementation: the README creates a Conda environment and launches Python inference scripts. The source loads two custom denoisers, DINOv2, two CLIP encoders/tokenizers, a VAE, a custom VAE decoder and a scheduler. The sample inference commands use 1024x768, 28 steps, BF16 and batch-oriented Accelerate settings.

No ready-made Android app/module, Kotlin/JNI API, ONNX export, LiteRT package, QNN package or Android device harness is present in the official repository tree. Therefore an Android adapter is not a wrapper around an existing mobile library; it would require a substantial model-export/runtime port and component-by-component validation.

The public Hugging Face checkpoint tree reports approximately 3.76 GB for the multi-component checkpoint directory. This is separate from the paper's 415M parameter count and must be included in storage/download planning.

### License gate is a hard product decision

The official Mobile-VTON README states that both code and checkpoints are under **CC BY-NC-SA 4.0**. Until a separate written permission/license is obtained, do not bundle, redistribute, or use these assets in a commercial VIP X release. If VIP X distribution is commercial or may become commercial, keep the candidate isolated and do not copy its code or weights into the shipping app. If use is strictly non-commercial, retain attribution and comply with ShareAlike and all third-party model/dataset obligations; obtain appropriate legal review before distribution.

The repository API's missing SPDX license field does not override the explicit license statement in the upstream README or model card.

### VIP X integration boundary

The existing `GarmentInferenceEngine` / `SharedGarmentInference` seam remains suitable as a future adapter boundary, but the current `GarmentInferenceRequest` contains only person/garment bitmaps plus optional landmarks/mask. Mobile-VTON's official pipeline requires additional model-specific preprocessing, image encoding, prompt/text embeddings, garment conditioning, scheduler state and custom decoder handling. Do not map raw pose landmarks directly to the model's conditioning tensors or register a backend enum before that complete pipeline exists.

If and only if licensing and export feasibility are cleared, the isolated PoC should:
1. Pin the official source commit and exact checkpoint revision/hashes.
2. Produce one deterministic golden output with the official pipeline and batch size 1.
3. Export and validate each model component and its tensor contract; inspect attention/operator lowering rather than assuming whole-pipeline ONNX/LiteRT conversion.
4. Compare each exported component and final output against the golden reference before quantization.
5. Test the full local pipeline in airplane mode on RMX5020, including cancellation, lifecycle, memory, thermal and battery behavior.
6. Only after passing those gates, add a real `MobileVtonGarmentInferenceEngine` implementation behind the shared process-scoped router. Keep image generation separate from live/video frame processing.

### Updated status

| Item | Status |
|---|---|
| Official Mobile-VTON repository and paper evidence | موجود |
| CC BY-NC-SA 4.0 restriction | موجود |
| RMX5020 / Helio G81 / Mali-G52 target mismatch identified | موجود |
| Official Android runtime/export | غير موجود |
| VIP X Mobile-VTON adapter | غير موجود |
| RMX5020 performance benchmark | غير موجود |
| Commercial-use permission | غير مثبت |
| Shipping integration | ممنوع حتى اجتياز الترخيص والتنفيذ والاختبارات |

**Decision:** Mobile-VTON remains a research-only candidate behind a license gate. The current 3D try-on path and the rest of VIP X remain unchanged. No claim of photorealistic AI try-on implementation is permitted.
