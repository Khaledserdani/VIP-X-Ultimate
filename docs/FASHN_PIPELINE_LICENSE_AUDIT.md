# FASHN VTON v1.5 — Pipeline License Audit

Date: 2027-01-01  
Status: source-level review only. No model weights were downloaded or executed for this audit. This document is not legal advice.

## Scope and rule

VIP X must review the license of every distributed or downloaded code package, model checkpoint, preprocessing model, dataset-derived artifact, and runtime dependency separately. A repository-level license must not be assumed to cover third-party weights.

No component is approved for production redistribution solely because a related source-code repository is MIT or Apache-2.0.

## Component review

| Component / artifact | Source evidence | Current assessment | VIP X decision |
|---|---|---|---|
| FASHN VTON v1.5 source and main `model.safetensors` | Model card declares Apache-2.0; checkpoint shown as approximately 1.94 GB | Apache-2.0 is commercially permissive subject to its conditions and notices | Candidate only; no Android runtime or device feasibility proven |
| DWPose `yolox_l.onnx` and `dw-ll_ucoco_384.onnx` | FASHN DWPose model card/README declares Apache-2.0; both artifacts are listed in that repository | Source-level license indication is permissive; preserve notices and verify exact artifact provenance/checksums before bundling | Candidate only; mobile runtime and performance not proven |
| FASHN Human Parser / SegFormer-B4 | Upstream parser identifies NVIDIA Source Code License for SegFormer | Restricted for commercial production under the applicable license terms | Do not include in a commercial VIP X production path unless separately licensed |
| `mattmdjaga/segformer_b2_clothes` source repository | Source repository advertises MIT | The model-hosting page labels the model license as `other`; code license alone does not settle checkpoint, training-data, or redistribution rights | Not approved as a replacement until the exact checkpoint license and provenance are clarified |
| YOLOX / MMPose / RTMPose and transitive code | Referenced by DWPose acknowledgements and dependency graph | Each exact dependency and version must be inventoried; upstream acknowledgement is not a complete bill of materials | Audit required before packaging |
| Python runtime packages and Android equivalents | Upstream project declares PyTorch, torchvision, ONNX Runtime GPU, OpenCV, Pillow, NumPy, einops, parser package, and other dependencies | Python package licenses do not automatically establish Android runtime or bundled artifact permissions | Generate version-pinned SBOM and audit licenses before selecting a mobile runtime |

## Important correction: SegFormer alternative

The proposed `segformer_b2_clothes` alternative is **not approved yet**. The source-code repository's MIT declaration and the model-hosting page's `other` license metadata are not equivalent evidence. Obtain an explicit license covering the exact weights and establish training-data provenance before commercial use.

Do not download, bundle, redistribute, or ship these weights in VIP X until this review is resolved. A quality comparison is also required, but passing a quality test cannot cure a license restriction.

## Required evidence before production approval

1. Record exact repository revision, model filename, file size, SHA-256, source URL, and license file for every checkpoint.
2. Confirm the license applies to the exact weights, not only the wrapper code.
3. Inventory all Python and Android runtime dependencies with pinned versions and license texts.
4. Review model/data attribution, redistribution conditions, notice obligations, and any non-commercial or share-alike restrictions.
5. Preserve an auditable SBOM and notices in the project.
6. Complete a separate visual-quality comparison for any parser replacement.
7. Re-run the complete preprocessing and inference parity tests after a replacement.

## Source references checked

- FASHN VTON v1.5 model card: https://huggingface.co/fashn-ai/fashn-vton-1.5
- FASHN VTON v1.5 source license: https://github.com/fashn-AI/fashn-vton-1.5/blob/main/LICENSE
- FASHN DWPose model repository: https://huggingface.co/fashn-ai/DWPose
- DWPose README and license statement: https://huggingface.co/fashn-ai/DWPose/blob/main/README.md
- FASHN Human Parser: https://github.com/fashn-AI/fashn-human-parser
- Proposed SegFormer model card: https://huggingface.co/mattmdjaga/segformer_b2_clothes
- Proposed SegFormer source repository: https://github.com/mattmdjaga/segformer_b2_clothes

## Production status

No FASHN-based backend is registered or available in VIP X. The current 3D garment renderer remains a separate existing feature and is not a photorealistic 2D inference backend.
