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
