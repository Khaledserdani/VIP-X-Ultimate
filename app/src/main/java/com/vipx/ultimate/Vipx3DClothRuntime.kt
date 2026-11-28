package com.vipx.ultimate

import kotlin.math.abs

/**
 * Stateful 3D garment cloth for torso, sleeves and trouser legs.
 * Panels follow tracked joints while interior vertices are simulated in XYZ;
 * torso hems and limb ends remain attached to the rig. This is still a
 * procedural drape prototype, not a final pattern-cut clothing system.
 */
internal class Vipx3DClothRuntime(
    private val rows: Int = 12,
    private val columns: Int = 16
) {
    private data class PanelState(
        var vertices: List<ClothVertex3D>,
        var previousTargets: List<Vec3>,
        val constraints: List<ClothDistanceConstraint3D>,
        val wrapColumns: Boolean = false
    )

    private var front: PanelState? = null
    private var back: PanelState? = null
    private val limbPanels = mutableMapOf<String, PanelState>()
    private var previousTimestampMs: Long = -1L
    private var motionGravity = Vec3(0.0, -1.8, 0.0)

    init {
        require(rows >= 3 && columns >= 3)
    }

    fun update(rig: ArticulatedRig3D, motion: BodyMotionEvent = BodyMotionEvent.STANDING): List<TriangleMesh3D> {
        require(rig.validate().isEmpty())
        motionGravity = when (motion) {
            BodyMotionEvent.JUMP_ASCENT -> Vec3(0.0, -1.15, 0.0)
            BodyMotionEvent.AIRBORNE -> Vec3(0.0, -2.35, 0.0)
            BodyMotionEvent.LANDING -> Vec3(0.0, -3.2, 0.0)
            BodyMotionEvent.FALLING -> Vec3(0.0, -3.8, 0.0)
            BodyMotionEvent.RECOVERING -> Vec3(0.0, -2.4, 0.0)
            BodyMotionEvent.MOVING -> Vec3(0.0, -1.9, 0.0)
            else -> Vec3(0.0, -1.8, 0.0)
        }
        val chest = rig.joints.getValue("chest").position
        val pelvis = rig.joints.getValue("pelvis").position
        val leftShoulder = rig.joints.getValue("leftShoulder").position
        val rightShoulder = rig.joints.getValue("rightShoulder").position
        val leftHip = rig.joints.getValue("leftHip").position
        val rightHip = rig.joints.getValue("rightHip").position

        val shoulderHalfWidth = ((rightShoulder - leftShoulder).length() * 0.5).coerceAtLeast(0.06)
        val hipHalfWidth = ((rightHip - leftHip).length() * 0.5).coerceAtLeast(0.06)
        val chestDepth = (shoulderHalfWidth * 0.34).coerceAtLeast(0.035)
        val hipDepth = (hipHalfWidth * 0.34).coerceAtLeast(0.035)
        val centerline = pelvis - chest
        val axis = centerline.normalized() ?: Vec3(0.0, -1.0, 0.0)
        // Build a pose-following local frame so torso twist changes garment depth orientation.
        val reference = if (kotlin.math.abs(axis.z) > 0.92) Vec3(1.0, 0.0, 0.0)
            else Vec3(0.0, 0.0, 1.0)
        val across = axis.cross(reference).normalized() ?: Vec3(1.0, 0.0, 0.0)
        val depthAxis = across.cross(axis).normalized() ?: Vec3(0.0, 0.0, 1.0)
        val centerZTop = (leftShoulder.z + rightShoulder.z) * 0.5
        val centerZBottom = (leftHip.z + rightHip.z) * 0.5
        val targetsFront = ArrayList<Vec3>(rows * columns)
        val targetsBack = ArrayList<Vec3>(rows * columns)
        val colliders = ArrayList<ClothBodyCollider3D>(rows)
        for (r in 0 until rows) {
            val t = r.toDouble() / (rows - 1)
            val center = chest + centerline * t
            val halfWidth = shoulderHalfWidth + (hipHalfWidth - shoulderHalfWidth) * t
            val halfDepth = chestDepth + (hipDepth - chestDepth) * t
            val centerZ = centerZTop + (centerZBottom - centerZTop) * t
            colliders += ClothBodyCollider3D(Vec3(center.x, center.y, centerZ), halfDepth * 0.96)
            for (c in 0 until columns) {
                val u = c.toDouble() / (columns - 1) * 2.0 - 1.0
                val side = across * (u * halfWidth)
                val base = Vec3(center.x + side.x, center.y + side.y, centerZ + side.z)
                targetsFront += base + depthAxis * (halfDepth * 1.04)
                targetsBack += base - depthAxis * (halfDepth * 1.04)
            }
        }

        val dt = if (previousTimestampMs < 0L) 1.0 / 30.0
            else ((rig.timestampNanos / 1_000_000L - previousTimestampMs) / 1000.0).coerceIn(1.0 / 120.0, 0.05)
        previousTimestampMs = rig.timestampNanos / 1_000_000L
        front = advance(front, targetsFront, colliders, dt, "garment-cloth-front")
        back = advance(back, targetsBack, colliders, dt, "garment-cloth-back")
        val output = mutableListOf<TriangleMesh3D>()
        front?.let { output += toMesh(it, "garment-cloth-front") }
        back?.let { output += toMesh(it, "garment-cloth-back") }
        // Sleeves and trouser legs are separate wrapped 3D cloth tubes. Their
        // ends follow tracked joints while the middle vertices remain simulated.
        val activeLimbNames = rig.bones
            .filter { it.name != "spine" && it.name != "neck" }
            .map { it.name }.toSet()
        limbPanels.keys.retainAll(activeLimbNames)
        rig.bones.filter { it.name in activeLimbNames }.forEach { bone ->
            val start = rig.joints.getValue(bone.parentJoint).position
            val end = rig.joints.getValue(bone.childJoint).position
            val limbTargets = buildLimbTargets(start, end, bone.radiusMetres + 0.018)
            val limbColliders = buildLimbColliders(start, end, bone.radiusMetres * 0.96)
            val old = limbPanels[bone.name]
            val next = advance(
                old, limbTargets, limbColliders, dt,
                "garment-cloth-${bone.name}", wrapColumns = true
            )
            limbPanels[bone.name] = next
            output += toMesh(next, "garment-cloth-${bone.name}")
        }
        return output
    }

    fun reset() {
        front = null
        back = null
        limbPanels.clear()
        previousTimestampMs = -1L
        motionGravity = Vec3(0.0, -1.8, 0.0)
    }

    private fun advance(
        current: PanelState?,
        targets: List<Vec3>,
        colliders: List<ClothBodyCollider3D>,
        dt: Double,
        label: String,
        wrapColumns: Boolean = false
    ): PanelState {
        val constraints = current?.constraints ?: createConstraints(targets, wrapColumns)
        val vertices = if (current == null || current.vertices.size != targets.size) {
            targets.mapIndexed { index, p ->
                ClothVertex3D(p, p, pinned = isPinned(index))
            }
        } else {
            current.vertices.mapIndexed { index, old ->
                val shift = targets[index] - current.previousTargets[index]
                old.copy(position = old.position + shift, previous = old.previous + shift)
            }
        }
        val anchors = buildMap {
            for (r in 0 until rows) {
                put(r * columns, targets[r * columns])
                put(r * columns + columns - 1, targets[r * columns + columns - 1])
            }
            for (c in 0 until columns) {
                put(c, targets[c])
                put((rows - 1) * columns + c, targets[(rows - 1) * columns + c])
            }
        }
        val result = GarmentClothSolver3D.step(
            vertices = vertices,
            constraints = constraints,
            gravity = motionGravity,
            deltaSeconds = dt,
            damping = 0.988,
            iterations = 7,
            bodyColliders = colliders,
            fixedAnchors = anchors
        )
        check(result.finite) { "$label produced non-finite vertices" }
        return PanelState(result.vertices, targets, constraints, wrapColumns)
    }

    private fun isPinned(index: Int): Boolean {
        val row = index / columns
        val col = index % columns
        return row == 0 || col == 0 || col == columns - 1
    }

    private fun createConstraints(
        targets: List<Vec3>,
        wrapColumns: Boolean = false
    ): List<ClothDistanceConstraint3D> {
        val result = mutableListOf<ClothDistanceConstraint3D>()
        fun add(a: Int, b: Int, compliance: Double = 0.0) {
            val rest = (targets[b] - targets[a]).length()
            if (rest > 1e-8) result += ClothDistanceConstraint3D(a, b, rest, compliance)
        }
        for (r in 0 until rows) for (c in 0 until columns) {
            val i = r * columns + c
            if (c + 1 < columns) add(i, i + 1)
            else if (wrapColumns) add(i, r * columns, 0.0)
            if (r + 1 < rows) add(i, i + columns)
            if (r + 1 < rows && c + 1 < columns) {
                add(i, i + columns + 1)
                add(i + 1, i + columns)
            } else if (r + 1 < rows && wrapColumns) {
                add(i, (r + 1) * columns)
                add(r * columns, i + columns)
            }
            if (c + 2 < columns) add(i, i + 2, 1e-7)
            else if (wrapColumns && c == columns - 2) add(i, r * columns, 1e-7)
            else if (wrapColumns && c == columns - 1) add(i, r * columns + 1, 1e-7)
            if (r + 2 < rows) add(i, i + 2 * columns, 1e-7)
        }
        return result
    }


    private fun buildLimbTargets(start: Vec3, end: Vec3, radius: Double): List<Vec3> {
        val axis = (end - start).normalized() ?: return emptyList()
        val reference = if (abs(axis.y) < 0.9) Vec3(0.0, 1.0, 0.0)
            else Vec3(1.0, 0.0, 0.0)
        val u = axis.cross(reference).normalized() ?: Vec3(1.0, 0.0, 0.0)
        val v = axis.cross(u).normalized() ?: Vec3(0.0, 0.0, 1.0)
        val result = ArrayList<Vec3>(rows * columns)
        for (r in 0 until rows) {
            val t = r.toDouble() / (rows - 1)
            val center = start + (end - start) * t
            for (col in 0 until columns) {
                val angle = 2.0 * Math.PI * col / columns
                result += center +
                    u * (kotlin.math.cos(angle) * radius) +
                    v * (kotlin.math.sin(angle) * radius)
            }
        }
        return result
    }

    private fun buildLimbColliders(start: Vec3, end: Vec3, radius: Double): List<ClothBodyCollider3D> =
        (0 until rows).map { r ->
            val t = r.toDouble() / (rows - 1)
            ClothBodyCollider3D(start + (end - start) * t, radius)
        }

    private fun toMesh(state: PanelState, label: String): TriangleMesh3D {
        val vertices = state.vertices.map { it.position }
        val cellColumns = if (state.wrapColumns) columns else columns - 1
        val faces = ArrayList<IntArray>((rows - 1) * cellColumns * 2)
        for (r in 0 until rows - 1) for (c in 0 until cellColumns) {
            val next = (c + 1) % columns
            val a = r * columns + c
            val b = r * columns + next
            val d = (r + 1) * columns + next
            val cc = (r + 1) * columns + c
            faces += intArrayOf(a, cc, b)
            faces += intArrayOf(b, cc, d)
        }
        return TriangleMesh3D(vertices, faces, label, estimatedGeometry = true)
    }
}
