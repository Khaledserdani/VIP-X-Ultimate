package com.vipx.ultimate

import kotlin.math.abs

/**
 * Stateful front/back torso fabric panels. The mesh follows the tracked rig,
 * while the free interior vertices are simulated in XYZ; top and side seams
 * remain attached to the body. This is a prototype garment panel, not a full
 * pattern-cut clothing system.
 */
internal class Vipx3DClothRuntime(
    private val rows: Int = 12,
    private val columns: Int = 16
) {
    private data class PanelState(
        var vertices: List<ClothVertex3D>,
        var previousTargets: List<Vec3>,
        val constraints: List<ClothDistanceConstraint3D>
    )

    private var front: PanelState? = null
    private var back: PanelState? = null
    private var previousTimestampMs: Long = -1L

    init {
        require(rows >= 3 && columns >= 3)
    }

    fun update(rig: ArticulatedRig3D): List<TriangleMesh3D> {
        require(rig.validate().isEmpty())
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
        return listOfNotNull(front?.let { toMesh(it, "garment-cloth-front") },
            back?.let { toMesh(it, "garment-cloth-back") })
    }

    fun reset() {
        front = null
        back = null
        previousTimestampMs = -1L
    }

    private fun advance(
        current: PanelState?,
        targets: List<Vec3>,
        colliders: List<ClothBodyCollider3D>,
        dt: Double,
        label: String
    ): PanelState {
        val constraints = current?.constraints ?: createConstraints(targets)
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
            gravity = Vec3(0.0, -1.8, 0.0),
            deltaSeconds = dt,
            damping = 0.988,
            iterations = 7,
            bodyColliders = colliders,
            fixedAnchors = anchors
        )
        check(result.finite) { "$label produced non-finite vertices" }
        return PanelState(result.vertices, targets, constraints)
    }

    private fun isPinned(index: Int): Boolean {
        val row = index / columns
        val col = index % columns
        return row == 0 || col == 0 || col == columns - 1
    }

    private fun createConstraints(targets: List<Vec3>): List<ClothDistanceConstraint3D> {
        val result = mutableListOf<ClothDistanceConstraint3D>()
        fun add(a: Int, b: Int, compliance: Double = 0.0) {
            val rest = (targets[b] - targets[a]).length()
            if (rest > 1e-8) result += ClothDistanceConstraint3D(a, b, rest, compliance)
        }
        for (r in 0 until rows) for (c in 0 until columns) {
            val i = r * columns + c
            if (c + 1 < columns) add(i, i + 1)
            if (r + 1 < rows) add(i, i + columns)
            if (r + 1 < rows && c + 1 < columns) {
                add(i, i + columns + 1)
                add(i + 1, i + columns)
            }
            if (c + 2 < columns) add(i, i + 2, 1e-7)
            if (r + 2 < rows) add(i, i + 2 * columns, 1e-7)
        }
        return result
    }

    private fun toMesh(state: PanelState, label: String): TriangleMesh3D {
        val vertices = state.vertices.map { it.position }
        val faces = ArrayList<IntArray>((rows - 1) * (columns - 1) * 2)
        for (r in 0 until rows - 1) for (c in 0 until columns - 1) {
            val a = r * columns + c
            val b = a + 1
            val d = (r + 1) * columns + c + 1
            val cc = (r + 1) * columns + c
            faces += intArrayOf(a, cc, b)
            faces += intArrayOf(b, cc, d)
        }
        return TriangleMesh3D(vertices, faces, label, estimatedGeometry = true)
    }
}
