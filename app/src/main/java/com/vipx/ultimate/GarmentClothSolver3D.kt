package com.vipx.ultimate

import kotlin.math.max
import kotlin.math.sqrt

internal data class ClothVertex3D(
    val position: Vec3,
    val previous: Vec3,
    val pinned: Boolean = false
)

internal data class ClothDistanceConstraint3D(
    val a: Int,
    val b: Int,
    val restLength: Double,
    val compliance: Double = 0.0
)

internal data class ClothBodyCollider3D(
    val center: Vec3,
    val radiusMetres: Double
) {
    init {
        require(center.isFinite())
        require(radiusMetres.isFinite() && radiusMetres > 0.0)
    }
}

internal data class ClothSimulationFrame3D(
    val vertices: List<ClothVertex3D>,
    val finite: Boolean,
    val maximumConstraintError: Double,
    val collisionCount: Int
)

/**
 * Small deterministic 3D Verlet/XPBD-style cloth solver.
 * It is deliberately separate from the legacy 2D image-space solver.
 */
internal object GarmentClothSolver3D {
    fun step(
        vertices: List<ClothVertex3D>,
        constraints: List<ClothDistanceConstraint3D>,
        gravity: Vec3 = Vec3(0.0, -9.81, 0.0),
        deltaSeconds: Double,
        damping: Double = 0.985,
        iterations: Int = 8,
        bodyColliders: List<ClothBodyCollider3D> = emptyList(),
        fixedAnchors: Map<Int, Vec3> = emptyMap()
    ): ClothSimulationFrame3D {
        require(vertices.isNotEmpty())
        require(gravity.isFinite())
        require(deltaSeconds.isFinite() && deltaSeconds in 0.0..0.05)
        require(damping in 0.0..1.0)
        require(iterations in 1..32)
        require(constraints.all {
            it.a in vertices.indices && it.b in vertices.indices && it.a != it.b &&
                it.restLength.isFinite() && it.restLength > 0.0 &&
                it.compliance.isFinite() && it.compliance >= 0.0
        })
        require(fixedAnchors.all { (i, p) -> i in vertices.indices && p.isFinite() })

        val next = vertices.toMutableList()
        val dt2 = deltaSeconds * deltaSeconds
        for (i in next.indices) {
            val old = next[i]
            val anchor = fixedAnchors[i]
            if (old.pinned || anchor != null) {
                val p = anchor ?: old.position
                next[i] = old.copy(position = p, previous = p)
            } else {
                val velocity = (old.position - old.previous) * damping
                next[i] = old.copy(
                    position = old.position + velocity + gravity * dt2,
                    previous = old.position
                )
            }
        }

        repeat(iterations) {
            constraints.forEach { link ->
                val va = next[link.a]
                val vb = next[link.b]
                val delta = vb.position - va.position
                val distance = delta.length()
                if (distance < 1e-9) return@forEach
                val wa = if (va.pinned || link.a in fixedAnchors) 0.0 else 1.0
                val wb = if (vb.pinned || link.b in fixedAnchors) 0.0 else 1.0
                val alpha = if (dt2 > 1e-12) link.compliance / dt2 else 0.0
                val denominator = wa + wb + alpha
                if (denominator <= 0.0) return@forEach
                val correction = delta * ((distance - link.restLength) / distance / denominator)
                if (wa > 0.0) next[link.a] = va.copy(position = va.position + correction * wa)
                if (wb > 0.0) next[link.b] = vb.copy(position = vb.position - correction * wb)
            }

            var collisions = 0
            next.indices.forEach { index ->
                val vertex = next[index]
                if (vertex.pinned || index in fixedAnchors) return@forEach
                var position = vertex.position
                bodyColliders.forEach { collider ->
                    val offset = position - collider.center
                    val distance = offset.length()
                    if (distance < collider.radiusMetres) {
                        val direction = offset.normalized() ?: Vec3(0.0, 0.0, 1.0)
                        position = collider.center + direction * collider.radiusMetres
                        collisions++
                    }
                }
                next[index] = vertex.copy(position = position)
            }
            fixedAnchors.forEach { (index, point) ->
                next[index] = next[index].copy(position = point, previous = point)
            }
        }

        val finite = next.all { it.position.isFinite() && it.previous.isFinite() }
        val maxError = constraints.maxOfOrNull { link ->
            kotlin.math.abs((next[link.b].position - next[link.a].position).length() - link.restLength)
        } ?: 0.0
        val collisionCount = next.count { vertex ->
            bodyColliders.any { collider ->
                (vertex.position - collider.center).length() < collider.radiusMetres - 1e-6
            }
        }
        return ClothSimulationFrame3D(next, finite, maxError, collisionCount)
    }

    /** Builds stretch, shear and two-hop bend constraints for a rectangular cloth grid. */
    fun gridConstraints(rows: Int, columns: Int, spacing: Double): List<ClothDistanceConstraint3D> {
        require(rows >= 2 && columns >= 2)
        require(spacing.isFinite() && spacing > 0.0)
        val result = mutableListOf<ClothDistanceConstraint3D>()
        fun index(r: Int, c: Int) = r * columns + c
        for (r in 0 until rows) for (c in 0 until columns) {
            if (c + 1 < columns) result += ClothDistanceConstraint3D(index(r, c), index(r, c + 1), spacing)
            if (r + 1 < rows) result += ClothDistanceConstraint3D(index(r, c), index(r + 1, c), spacing)
            if (r + 1 < rows && c + 1 < columns) {
                result += ClothDistanceConstraint3D(index(r, c), index(r + 1, c + 1), spacing * sqrt(2.0))
                result += ClothDistanceConstraint3D(index(r + 1, c), index(r, c + 1), spacing * sqrt(2.0))
            }
            if (c + 2 < columns) result += ClothDistanceConstraint3D(index(r, c), index(r, c + 2), spacing * 2.0, 1e-7)
            if (r + 2 < rows) result += ClothDistanceConstraint3D(index(r, c), index(r + 2, c), spacing * 2.0, 1e-7)
        }
        return result
    }
}
