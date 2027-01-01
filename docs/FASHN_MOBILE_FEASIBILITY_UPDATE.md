# FASHN VTON v1.5 — Realme C75x Feasibility Record

Date: 2027-01-01  
Status: source-level feasibility assessment only. No Android export, runtime benchmark, or thermal test has been performed on the target phone.

## Target and upstream model facts

- Target device reported for VIP X testing: Realme C75x, MediaTek Helio G81 series and Mali-G52 class GPU. Confirm the exact device variant and available RAM on the physical phone before benchmarking.
- FASHN VTON v1.5 model card reports 972M parameters and a checkpoint of approximately 1.94 GB.
- Upstream model card reports approximately 5 seconds inference and around 8 GB VRAM on an NVIDIA H100-class GPU. This is a server-GPU result, not a mobile estimate.
- The upstream pipeline also downloads DWPose assets (the model repository lists two ONNX files, approximately 351 MB combined) and the human-parser package reports additional weights of approximately 244 MB.
- The model card documents a 576x864 output configuration. The upstream sampling path and exact model execution must be measured rather than assuming a smaller input or fewer steps preserves quality.

## What is and is not established

| Question | Evidence status |
|---|---|
| Can the original Python/PyTorch pipeline run natively as an Android Kotlin backend? | No official Android adapter is provided in the reviewed source |
| Can the model be exported to ONNX with operator coverage and numerical parity? | Not tested |
| Can the full preprocessing + model + postprocessing pipeline run offline on the target phone? | Not tested |
| Peak RAM, cold/warm latency, thermal stability, and battery impact on C75x | Not measured |
| Does the device expose a usable delegate for every required operator? | Not established |
| Does 4-bit quantization preserve acceptable visual quality? | Not tested |

## Engineering assessment

FASHN is a high-risk candidate for interactive local inference on this device because of its parameter count, checkpoint size, transformer attention workload, and upstream high-memory GPU reference. However, the available evidence does **not** prove that execution on the C75x is impossible. A benchmark score from a different workload or an unverified device listing must not be converted into an FASHN latency prediction.

Do not reject the product requirement or replace VIP X's agreed design based on this source-only assessment. Keep the existing 3D renderer intact and independent. Keep photorealistic 2D inference unavailable until a real backend passes the gates below.

## Required proof sequence

1. Verify exact phone model, Android version, RAM, free storage, thermal state, and supported runtime/delegates on the physical device.
2. Build a host reference harness using exact upstream preprocessing and fixed golden inputs/outputs.
3. Export one fixed-shape model component and record graph operators, numerical parity, peak host memory, and model artifact hashes.
4. Test quantization only after a baseline exists; compare image quality and tensor parity against the baseline.
5. Integrate the complete pose/parser/preprocessing/model/postprocessing chain in a disposable test APK, not production UI.
6. Measure cold and warm latency, peak process memory, sustained thermal behavior, battery impact, cancellation, and repeated-run stability on the actual C75x.
7. Verify airplane-mode operation after model acquisition and confirm that person images never need to be uploaded for inference.
8. Only then decide whether this model can serve VIP X's interactive surfaces or whether a different local model/runtime must be evaluated.

## Distribution and download principle

Downloading model weights once from a trusted source and then running inference locally is still local inference; it is not cloud inference. However, no CDN, hosting provider, automatic download, or model size is approved by this document. Any acquisition path must be optional, disclose size and source, support integrity verification and resumable downloads, and leave inference on-device. No remote inference fallback is permitted.

## Current decision

FASHN VTON v1.5 remains a research candidate. No claim is made that it works on the C75x, and no claim is made that it cannot work. The existing 3D path remains separate and unchanged.
