package com.vipx.ultimate

import org.junit.Assert.*
import org.junit.Test

class GarmentClothSolver3DTest {
    @Test fun gravityMovesUnpinnedClothInThreeDimensionsAndKeepsPinnedAnchor() {
        val vertices = listOf(
            ClothVertex3D(Vec3(0.0, 1.0, 0.0), Vec3(0.0, 1.0, 0.0), pinned = true),
            ClothVertex3D(Vec3(0.1, 0.5, 0.0), Vec3(0.1, 0.5, 0.0))
        )
        val result = GarmentClothSolver3D.step(
            vertices, emptyList(), deltaSeconds = 0.05, iterations = 4
        )
        assertTrue(result.finite)
        assertEquals(vertices[0].position, result.vertices[0].position)
        assertTrue(result.vertices[1].position.y < vertices[1].position.y)
    }

    @Test fun collisionPushesClothOutsideBodyProxy() {
        val collider = ClothBodyCollider3D(Vec3(0.0, 0.0, 0.0), 0.2)
        val vertex = ClothVertex3D(Vec3(0.05, 0.0, 0.0), Vec3(0.05, 0.0, 0.0))
        val result = GarmentClothSolver3D.step(
            listOf(vertex), emptyList(), gravity = Vec3(0.0, 0.0, 0.0),
            deltaSeconds = 0.016, bodyColliders = listOf(collider)
        )
        assertTrue(result.finite)
        assertTrue((result.vertices.single().position - collider.center).length() >= 0.2 - 1e-6)
    }

    @Test fun gridCreatesStretchShearAndBendConstraints() {
        val constraints = GarmentClothSolver3D.gridConstraints(3, 4, 0.1)
        assertTrue(constraints.size > 20)
        assertTrue(constraints.any { kotlin.math.abs(it.restLength - 0.1) < 1e-9 })
        assertTrue(constraints.any { kotlin.math.abs(it.restLength - 0.1 * kotlin.math.sqrt(2.0)) < 1e-9 })
        assertTrue(constraints.any { kotlin.math.abs(it.restLength - 0.2) < 1e-9 && it.compliance > 0.0 })
    }

    @Test fun rejectsInvalidTimeStepAndConstraintIndices() {
        val vertex = ClothVertex3D(Vec3(0.0, 0.0, 0.0), Vec3(0.0, 0.0, 0.0))
        assertThrows(IllegalArgumentException::class.java) {
            GarmentClothSolver3D.step(listOf(vertex), emptyList(), deltaSeconds = 0.2)
        }
        assertThrows(IllegalArgumentException::class.java) {
            GarmentClothSolver3D.step(
                listOf(vertex),
                listOf(ClothDistanceConstraint3D(0, 2, 1.0)),
                deltaSeconds = 0.016
            )
        }
    }
}
