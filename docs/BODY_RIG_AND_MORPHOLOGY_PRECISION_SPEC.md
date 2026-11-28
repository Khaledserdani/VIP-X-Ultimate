# VIP X — Body Rig and Morphology Precision Specification

Status: Engineering requirement / not yet implemented as a complete 3D pipeline.

## Objective
Build garments around the person's actual body shape and motion. The system must not reshape, slim, widen, or otherwise alter the source person's body.

## Two coupled representations

### 1. Articulated body skeleton
- Track the full articulated landmark set, not only visible torso points.
- Maintain 3D joint positions, parent-child bone relationships, joint limits, and segment-length consistency.
- Track shoulders, spine/torso, pelvis, arms, hands, legs, and feet.
- Preserve left/right identity and handle front, side, rear, and turning poses.
- Every joint estimate must carry provenance: directly observed, temporally tracked, geometrically inferred, or unavailable.
- Every estimate must carry confidence. Do not silently label inferred points as observed.

### 2. Body surface / morphology
- Use a deformable 3D body surface, not only a 2D silhouette or landmark polygon.
- Preserve individual morphology: chest/bust, under-chest, waist, abdomen projection, hips, shoulders, upper arms, thighs, calves, torso length, and natural left/right asymmetry.
- Fit the surface to available multi-view images, calibrated depth, or explicitly supplied measurements.
- A single RGB frame cannot establish hidden-side geometry or true body circumferences. Such values must remain estimates with uncertainty until supported by more evidence.
- Surface topology must remain stable across frames; avoid frame-to-frame body shape flicker.

## Occlusion policy
1. Prefer current reliable observations.
2. When a joint is temporarily occluded, predict it from recent motion and the articulated skeleton.
3. Enforce plausible bone lengths and joint constraints without forcing anatomical symmetry.
4. Reconcile predictions when the joint becomes visible again.
5. If uncertainty exceeds a threshold, mark the region low-confidence and avoid fabricating a precise garment boundary.

## Garment fitting rules
- The body surface is immutable input to garment fitting; garment vertices adapt around it.
- Garment anchors follow the current skeleton exactly.
- Cloth vertices may move, drape, and collide with the body surface; they must never displace body vertices.
- Fit must account for local curvature, body volume, posture, and motion, not only shoulder/hip widths.
- Sheer fabrics always retain an opaque lining layer for coverage.

## Validation gates
- Evaluate front, side, rear, three-quarter, sitting, bending, raised arms, crossed arms, and temporary occlusion.
- Measure joint jitter, bone-length drift, surface temporal stability, garment/body intersections, clipping, and anchor error.
- Report observed vs inferred joint counts and confidence; never advertise an inferred measurement as exact.
- Do not claim production-quality 3D fit until multi-view/depth fitting, collision handling, and full-video rendering are implemented and tested.

## Current project boundary
The current MediaPipe Pose Landmarker pipeline supplies pose landmarks and a person segmentation mask. The existing garment rig is a simplified 2D scaffold. The current cloth solver is a small deterministic stepper. These components do not yet constitute a fitted 3D body surface, an occlusion-complete body tracker, or production cloth simulation.

## Sportswear-first body estimation and garment evaluation

### Safe input method
- Do not remove, synthesize, or infer nudity from a real person's clothing or video.
- Estimate the visible body contour from the person while clothed. Prefer close-fitting, opaque sportswear over loose clothing when the user voluntarily supplies such footage.
- Treat tight-fabric contours as an observation of the clothed silhouette, not as exact skin geometry. Fabric compression, seams, folds, support garments, and posture can change the contour.
- Use multi-view footage (front, side, rear, and three-quarter) plus calibrated scale or explicit measurements to constrain the 3D body. Keep hidden geometry and circumferences unknown unless measured.

### Sportswear test sequence
1. Neutral standing pose, front / side / rear / three-quarter.
2. Arms raised overhead and lowered; arms crossed; elbows flexed.
3. Torso bend and rotation; shallow squat and lunge.
4. Walking or stepping, then brief partial occlusion and reacquisition.
5. Repeat in close-fitting opaque sportswear and in a loose outfit, using the same camera distance, lighting, and poses.

### Comparison metrics
- Pose: joint confidence, left/right identity switches, temporal jitter, and bone-length drift.
- Body estimate: visible-contour overlap, torso/limb surface stability, and the fraction of surface marked observed versus inferred.
- Garment: anchor error, clipping, body intersections, unwanted gaps, and temporal flutter during movement.
- Report results separately for each garment type; do not let a good result on a tight sportswear top imply that trousers or loose garments also fit correctly.

### Evidence limitation for the currently supplied clip
The currently available 15.9-second 1920x1080 clip shows a person in a dark work outfit reaching upward while standing on a ladder, with ladder-related occlusion. It is useful for raised-arm pose tracking and temporary occlusion tests, but it is not a sportswear comparison clip and does not provide front/rear multi-view body evidence. Do not score sportswear fit from this clip.

## Implementation checkpoint (2026-11-28, branch `feature/vipx-on-screen-body-analysis`)

This checkpoint records implemented foundations, not release acceptance:

- OpenGL ES 3.0 renderer consumes XYZ triangle meshes, computes normals, uses depth testing, lighting, alpha blending, and a transparent surface.
- The renderer is hosted by both the cross-app overlay and an in-app preview surface. The preview receives packed 3D garment geometry from the same local frame pipeline.
- MediaPipe world-pose adapter maps tracked image X/Y plus estimated world Z into an articulated rig. The provenance remains `MONOCULAR_ESTIMATE`.
- Scene builder produces separate body collision proxies and garment shells. Current body geometry is assembled from bone volumes, joint spheres, and torso loft sections; it is not yet one continuous watertight anatomical skin.
- The cloth runtime now creates front/back torso panels and separate wrapped cloth tubes for upper/lower arms and thighs/calves. It uses the existing 3D solver, body collision proxies, fixed seam/end anchors, and tracked-joint updates.
- Automated tests cover torso/limb panel topology, wrapped limb panels, elbow/knee pose changes, panel persistence, hem anchoring, and reset behavior.
- Latest completed CI before this cloth expansion: run #770 passed backend checks, body-preservation gate, Android unit tests, APK build, and installable-APK verification. The limb-cloth expansion is under a new CI run; do not attribute #770 to those later changes.

Still release-blocking:
- Full connected body surface and measured morphology are not implemented; current torso depth and limb radii are model estimates.
- Hands, feet, head, detailed joints, realistic garment patterns, material/fabric response, and robust self-occlusion need more work.
- Dynamic motion has automated pose-following tests but has not yet been validated on-device with real rotation, walking, bending, jumping, falling, or temporary occlusion.
- Verify the same rendered scene and correct scale/alignment on a real Android device; CI compilation is not device runtime validation.

## Mandatory true-3D implementation gate (2026-11-28)

The 2D Canvas overlay and normalized landmark polygons are prototype-only. They must not be described, tested, or released as a true-3D garment experience.

### Rendering architecture
- Use an Android OpenGL ES 3.0 renderer for the body and garment scene. The renderer must consume XYZ vertices and triangle indices, use a depth buffer, camera projection/view matrices, normals, lighting, and material parameters.
- The same scene renderer must support an in-app preview and a transparent, consent-based Android overlay surface. The overlay must remain non-touchable and must not intercept interaction with the source app.
- Keep image-space tracking and 3D scene data separate. Do not pass the current 2D 17-point garment array as if it were a 3D mesh.
- Preserve the source frame as the background; render only the garment surface in the overlay. Do not repaint or reshape the real person.

### Geometry and motion
- Build a stable articulated 3D skeleton from the available world landmarks, with parent-child bones, stable left/right identity, joint confidence, timestamps, and explicit observed/predicted/inferred provenance.
- Build a closed triangle body surface for torso, pelvis, upper/lower arms, hands where supported, thighs, calves, and feet. Use anatomically parameterized cross-sections and stable topology; do not leave the chest, abdomen, seat/hips, or limbs as flat cards.
- Generate garment panels as separate 3D triangle meshes offset from the body surface by garment ease and fabric thickness. Preserve garment topology across frames and skin garment vertices to the articulated rig.
- Run a 3D cloth solver (XPBD or equivalent) with gravity, stretch/shear/bend constraints, damping, and garment-to-body collision constraints. The solver may deform cloth only; body geometry is immutable.
- Use per-fragment depth testing and correct face winding so front/back turns, crossed limbs, and self-occlusion are handled by geometry rather than 2D draw order.
- Retain temporal tracking through jumps, bends, falls, and turns; on uncertain or missing data, lower confidence and avoid inventing a precise hidden surface.

### Evidence and calibration limits
- MediaPipe world landmarks from one RGB view provide an estimated 3D pose, not a full scan of the person's body or hidden back-side geometry.
- True individual body volume requires calibrated multi-view observations, a supported depth sensor, or explicit user measurements. A single screen-capture view cannot reveal geometry that is never visible.
- Label reconstructed body regions as observed, calibrated, or inferred. Never claim exact circumference or hidden anatomy from a 2D silhouette.
- Clothing overlays remain opaque-lined where required; no garment-removal or see-through reconstruction of a real person's body.

### Release-blocking acceptance tests
1. Inspect a rotating subject at front, both three-quarter angles, side, and rear; garment volume must remain a closed 3D surface without flipping or collapsing.
2. Test raised arms, crossed arms, torso twist, deep bend, squat, walking, jump, and controlled fall; joints and garment panels must stay attached.
3. Verify front/back depth ordering and body/garment collision on torso, pelvis, arms, and legs.
4. Measure temporal jitter, bone-length drift, mesh inversion, collision penetration, cloth stretch error, and frame latency.
5. Run the same geometry in the in-app preview and the cross-app overlay. Verify Android capture consent and visible system indicators remain intact.
6. CI must build and test the 3D geometry and renderer. A successful APK build alone is not evidence of true-3D runtime behavior.

**Release rule:** Until these gates pass, the product status must say “2D prototype / 3D pipeline pending,” never “true 3D ready.”
