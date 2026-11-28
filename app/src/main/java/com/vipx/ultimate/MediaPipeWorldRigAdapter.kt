package com.vipx.ultimate

/**
 * Converts MediaPipe's world-landmark output into the app's articulated rig.
 * These coordinates are monocular model estimates, not a depth-camera scan.
 */
internal object MediaPipeWorldRigAdapter {
    fun from(frame: TrackedBodyFrame): ArticulatedRig3D? {
        if (frame.worldLandmarks.size < 33) return null
        val source = frame.worldLandmarks
        // Image landmarks are normalized to the captured frame. Convert them to
        // aspect-correct world units so the renderer's square-unit projection
        // still maps every joint back to the same screen pixel on portrait and
        // landscape displays.
        val aspect = frame.imageWidth.coerceAtLeast(1).toDouble() /
            frame.imageHeight.coerceAtLeast(1).toDouble()
        val xScale = maxOf(1.0, aspect)
        val yScale = maxOf(1.0, 1.0 / aspect)
        fun point(index: Int): RigJoint3D? {
            val image = frame.imageLandmarks.getOrNull(index) ?: return null
            val world = source.getOrNull(index) ?: return null
            val confidence = minOf(image.confidence, world.confidence)
            if (confidence < 0.35f || !image.x.isFinite() || !image.y.isFinite() || !world.z.isFinite()) return null
            // Anchor X/Y to the captured frame for screen registration; use model Z
            // only as estimated depth ordering. Aspect correction preserves both
            // pixel registration and square world units in the GLES projection.
            return RigJoint3D(
                name = "mp_$index",
                position = Vec3(
                    (image.x.toDouble() * 2.0 - 1.0) * xScale,
                    (1.0 - image.y.toDouble() * 2.0) * yScale,
                    world.z.toDouble() * 0.65
                ),
                confidence = confidence.toDouble(),
                origin = RigDataOrigin.MONOCULAR_ESTIMATE
            )
        }
        fun midpoint(name: String, a: RigJoint3D, b: RigJoint3D) = RigJoint3D(
            name,
            (a.position + b.position) * 0.5,
            minOf(a.confidence, b.confidence),
            RigDataOrigin.MONOCULAR_ESTIMATE
        )
        val indexed = (0..32).mapNotNull { i -> point(i)?.let { i to it } }.toMap()
        fun required(i: Int): RigJoint3D? = indexed[i]
        val ls = required(11) ?: return null
        val rs = required(12) ?: return null
        val lh = required(23) ?: return null
        val rh = required(24) ?: return null
        val pelvis = midpoint("pelvis", lh, rh)
        val chest = midpoint("chest", ls, rs)
        val neck = RigJoint3D(
            "neck",
            chest.position + (chest.position - pelvis.position) * 0.18,
            minOf(ls.confidence, rs.confidence),
            RigDataOrigin.MONOCULAR_ESTIMATE
        )
        val joints = linkedMapOf<String, RigJoint3D>()
        joints["pelvis"] = pelvis
        joints["chest"] = chest
        joints["neck"] = neck
        joints["leftShoulder"] = ls
        joints["rightShoulder"] = rs
        joints["leftHip"] = lh
        joints["rightHip"] = rh
        val names = mapOf(
            13 to "leftElbow", 15 to "leftWrist",
            14 to "rightElbow", 16 to "rightWrist",
            25 to "leftKnee", 27 to "leftAnkle", 31 to "leftFoot",
            26 to "rightKnee", 28 to "rightAnkle", 32 to "rightFoot"
        )
        names.forEach { (index, name) -> indexed[index]?.let { joints[name] = it.copy(name = name) } }
        val layout = ArticulatedRig3D.humanBoneLayout + listOf(
            RigBone3D("leftFoot", "leftAnkle", "leftFoot", 0.035),
            RigBone3D("rightFoot", "rightAnkle", "rightFoot", 0.035)
        )
        val availableBones = layout.filter {
            it.parentJoint in joints && it.childJoint in joints
        }
        val rig = ArticulatedRig3D(joints, availableBones, frame.timestampMs * 1_000_000L)
        return rig.takeIf { it.validate().isEmpty() }
    }
}
