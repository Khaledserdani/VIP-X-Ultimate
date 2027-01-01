# FASHN VTON v1.5 — fixed-shape Android export spike contract

Status: source audit only (2026-12-29). No weights downloaded, no export executed, no numerical parity test, and no Android runtime/device benchmark.

## Why isolate the core forward

The official source separates image preparation and sampling from `TryOnModel.forward`:

- `src/fashn_vton/tryon_mmdit.py` contains the 972M-parameter MMDiT implementation.
- `src/fashn_vton/pipeline.py` performs DWPose, human parsing, category-dependent image preparation, normalization, and the rectified-flow sampling loop.
- `TryOnPipeline._sample` calls `forward_for_cfg` once per Euler step (30 steps by default).
- `forward_for_cfg` duplicates every tensor input along batch dimension, creates a conditional/unconditional boolean mask, invokes `forward`, then splits the result.

The first export target must therefore be the core model's single `forward`, with all preprocessing outputs supplied as fixed, precomputed tensors. Exporting the Python pipeline or the sampler first would mix model conversion with image libraries, pose/parser runtimes, Python control flow, random initialization, and iterative scheduling.

## Fixed-shape input contract from the checked-in defaults

Model defaults: `input_shape=(864, 576)`, `channels_in=3`, `patch_size=12`, `hidden_size=1280`, `n_heads=10`, 8 double-stream blocks, 16 single-stream blocks, and 4 patch-mixer blocks.

For a batch-one conditional forward, the intended tensor contract is:

| Argument | Shape | Meaning |
|---|---:|---|
| `x` | `[1, 3, 864, 576]` | Current noisy RGB state for the flow step |
| `times` | `[1]` | Current scalar flow timestep |
| `ca_images` | `[1, 3, 864, 576]` | Preprocessed clothing-agnostic person RGB |
| `garment_images` | `[1, 3, 864, 576]` | Preprocessed garment RGB |
| `person_poses` | `[1, 1, 864, 576]` | Grayscale person pose map |
| `garment_poses` | `[1, 1, 864, 576]` | Grayscale garment pose map |
| `mask` | `[1]` bool | Conditional-drop mask; all true for conditional pass |
| `garment_categories` | `[1]` integer | Category ID: tops=1, bottoms=2, one-pieces=3 |

The model concatenates `x + ca_images + person_poses` along channels before `x_embedder`, so that branch receives 7 channels (`3 + 3 + 1`). It concatenates `garment_images + garment_poses` before `garment_embedder`, so that branch receives 4 channels (`3 + 1`). The category embedding is enabled by default (`n_classes=3`), and the pipeline maps `tops=1`, `bottoms=2`, `one-pieces=3`; category tensors are integer IDs with shape `[1]`. The pipeline creates `times` as a floating tensor of shape `[batch]` in the inference dtype. The mask is boolean: `true` keeps the supplied conditional tensor, while `false` replaces it with zeros. The output dictionary's `x` tensor is expected to have shape `[1, 3, 864, 576]` after unpatchifying. These shapes follow the model's channel concatenations and pipeline resize/pad path; they are an export contract to test, not an already validated exported signature. Confirm actual tensor dtypes, integer category type, and contiguous/layout requirements from a reference execution before freezing the interface.

The model's `forward` signature also has optional `guidance`. The checked-in default model sets `guidance_embed=False`; the first export should use that default and avoid a dynamic optional-guidance branch.

## Export wrapper design constraints

Use a small explicit wrapper with positional tensor arguments that calls `model.forward` directly. Do not export `forward_for_cfg` as the initial graph: it accepts variadic positional/keyword arguments, filters kwargs, performs Python type checks, dynamically duplicates tensors, constructs the CFG mask, and returns a dictionary with two outputs. Keep CFG orchestration outside the first exported graph.

For the first parity experiment:
1. Fix batch=1, H=864, W=576, category and timestep values.
2. Supply golden preprocessed tensors produced by the official pipeline.
3. Run PyTorch eager `forward` and the exported graph on exactly the same tensors and mask.
4. Compare output shape, finite values, max/mean absolute error, and relative error with recorded tolerances.
5. Repeat for representative timesteps and all three garment categories before attempting sampler integration.

After conditional single-forward parity, test unconditional behavior with an all-false mask. Only then compare CFG behavior. A sequential conditional/unconditional pair may reduce peak activation memory versus a doubled batch, but it changes execution scheduling and must be checked against the reference CFG output and final visual quality; do not assume equivalence without measurement.

## Source-level operator and runtime risks

The model forward includes:
- `torch.nn.functional.scaled_dot_product_attention` in its attention processor;
- RoPE generated through `torch.arange`, `torch.einsum`, `sin`/`cos`, stack/reshape and broadcasted multiplies;
- Q/K RMS normalization with float32 accumulation and casts back to input dtype;
- convolutional patch embeddings, LayerNorm, Linear, GELU(tanh), SiLU, concatenation, split, and reshape/unpatchify operations;
- Python loops over fixed ModuleLists (which should be statically unrolled for a fixed architecture).

The presence of PyTorch SDPA in source does not guarantee that an Android delegate will provide a fused memory-efficient kernel. If the export tool decomposes attention into score-matrix, softmax and value-matrix operations, the 6,912-token joint sequence in the single-stream blocks may create prohibitive intermediate memory. Treat SDPA lowering as a hard feasibility gate: inspect the exported graph and runtime kernels, measure peak memory, and reject any graph that silently materializes an unsafe attention matrix.

RoPE currently constructs position IDs during each forward path. A fixed-shape export may constant-fold them, but this must be verified in the exported graph; if they remain runtime host/device transfers or unsupported float64 operations, move fixed position preparation outside the graph only with numerical parity tests.

The checkpoint is about 1.94 GB on the official Hugging Face repository and the model card lists 972M parameters. FP32 loading alone implies roughly 3.9 GB for raw parameter values before activations and runtime overhead; this is arithmetic from parameter count, not a measured device footprint. Do not assume BF16 is supported on Android hardware, and do not quantize until a baseline parity run exists.

## Stop/go gates

Do not proceed to a full Android integration unless all are true:

1. Exact model and dependency weights have cleared redistribution/licensing review. The main FASHN repository is Apache-2.0, but the human-parser dependency has a separate NVIDIA SegFormer license.
2. Fixed-shape single-forward export succeeds with documented operator coverage and numerical parity.
3. Full sampler parity succeeds at the intended number of steps, including CFG behavior.
4. DWPose, human parser, preprocessing, and postprocessing each have a documented mobile execution path and parity tests.
5. The full local pipeline passes memory, cold/warm latency, sustained thermal, cancellation, and airplane-mode tests on the actual target Android device.

Until then, FASHN remains a research candidate only. Do not register it in `GarmentInferenceRegistry`, do not expose it as an available backend, and do not claim photorealistic AI try-on is implemented.


## Additional upstream pipeline and dependency audit — 2026-12-29

The upstream `TryOnPipeline` constructor and sampler were checked against
the source, not inferred from the model card:

- Initialization loads three independent model families: the MMDiT checkpoint
  (`model.safetensors`), DWPose's `yolox_l.onnx` and
  `dw-ll_ucoco_384.onnx`, and `FashnHumanParser`. The parser package
  downloads its own weights on first use; its repository README reports
  approximately 244 MB.
- The Python package declares `onnxruntime-gpu`, PyTorch, torchvision,
  OpenCV, Pillow, NumPy, einops and the parser package. This is not an Android
  dependency recipe; the current VIP X Gradle file does not provide equivalent
  mobile implementations for these pipeline stages.
- Upstream defaults to FP32. It selects BF16 only when running on CUDA and
  `torch.cuda.is_bf16_supported()` returns true. There is no upstream Android
  precision-selection path to reuse.
- The sampler initializes `x` with seeded Gaussian noise of shape
  `[batch, 3, 864, 576]`, creates a rectified-flow schedule, and performs
  30 Euler updates by default. Each step invokes classifier-free guidance;
  that helper duplicates the batch, runs conditional and unconditional
  samples together, and combines them using guidance scale 1.5. The default
  skips CFG for the final step. Thus the effective model call has batch 2
  even for one output image during CFG-enabled steps. A lower-memory sequential
  conditional/unconditional implementation is a possible experiment only
  after output parity is measured.
- The parser repository's own LICENSE states that its underlying fine-tuned
  SegFormer inherits the NVIDIA Source Code License. The FASHN VTON package
  itself declares Apache-2.0, but that does not relicense the parser model,
  DWPose weights, or any other bundled/downloaded checkpoint. Redistribution
  and commercial-use permission for each artifact must be reviewed separately.

## Current VIP X integration gate

The inspected Android app has a launcher `MainActivity`, but the manifest
does not declare a custom `Application` class, and `MainActivity.onCreate`
does not install `SharedGarmentInference`. The source tree still has no
concrete FASHN `GarmentInferenceEngine`. Consequently, adding a backend enum
or a UI selector now would expose a backend that cannot execute.

The next implementation milestone is not UI work. It is a reproducible,
host-side preprocessing + reference-forward harness that records golden
intermediate tensors from the official Python pipeline, exact tensor dtypes,
category IDs, output tensors, and runtime/library versions. Only after that
baseline exists should a fixed-shape export be attempted. Android integration
remains blocked until export parity, sampler parity, mobile operator support,
per-artifact licensing and target-device memory/thermal tests pass.

## External native Android port review — 2027-01-01

A separate community C++ port of FASHN VTON 1.5 was reviewed as a possible
alternative to exporting the Python model directly:
https://github.com/gargpratyush/fashn-vton-stable-diffusion-port

This is useful new evidence, but it does **not** qualify as a VIP X Android
backend or a production-ready mobile implementation:

- The port implements the transformer and prepared-input sampler in native C++
  using stable-diffusion.cpp/GGML. It is not an Android SDK or a ready-made
  Kotlin/JNI integration.
- Its README reports one completed native CPU generation on a Samsung S23
  (8 GB RAM): one prepared cardigan image, 20 steps / 39 forwards, taking
  24,099.465 seconds (6 h 41 min 39 s).
- The same report records approximately 1.03 GiB peak sampled RSS, 640 MiB
  peak sampled swap, 41.3 C maximum battery temperature and Android thermal
  status MODERATE. These are observations from one powered run, not a general
  device-safety or sustained-use guarantee.
- Same-policy Android/x64 Q4_K final-float relative L2 was 0.008239485,
  failing that project's unchanged 0.001 acceptance gate. The report explicitly
  says the root cause remains unresolved.
- The tested Android run used a diagnostic Q4_K policy. It does not establish
  an accepted floating-point Android baseline, raw-photo preprocessing,
  GPU/NPU acceleration, an APK, or live/video inference.

The port's source code declares MIT, but that does not automatically license
the FASHN model weights, preprocessing dependencies, parser weights, or
photographic fixtures. Its own notices identify separate model and image
rights; each artifact must be reviewed independently before redistribution.

### VIP X decision

Do not import this port, its quantized weights, or its runtime into the Android
application at this stage. The measured single-image latency is incompatible
with VIP X's interactive camera/live/video goal, and the reported strict
numerical parity gate failed. It may remain a research reference for future
native ARM optimization only.

This finding does not change the product requirement: one shared, local
Android try-on engine across supported app surfaces, with the existing 3D
preview clearly distinguished from photorealistic synthesis. Keep the
photorealistic backend list empty until an Android implementation passes
numerical, quality, memory, thermal, offline, lifecycle, and licensing gates.

Primary evidence:
- Native port README and measured results:
  https://github.com/gargpratyush/fashn-vton-stable-diffusion-port
- Detailed Samsung S23 run report:
  https://github.com/gargpratyush/fashn-vton-stable-diffusion-port/blob/main/reports/android-s23-q4k/README.md
- Port Android feasibility plan:
  https://github.com/gargpratyush/fashn-vton-stable-diffusion-port/blob/main/docs/fashn_android_plan.md
