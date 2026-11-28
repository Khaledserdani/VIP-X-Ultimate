package com.vipx.ultimate

import org.junit.Assert.*
import org.junit.Test

class Vipx3DMeshChunkerTest {
    @Test fun keepsSmallMeshesAsSingleChunk() {
        val mesh = BodyVolumeMeshBuilder3D.buildSphere(
            Vec3(0.0, 0.0, 0.0), 0.1, "sphere"
        )!!
        val chunks = Vipx3DMeshChunker.split(mesh)
        assertNotNull(chunks)
        assertEquals(1, chunks!!.size)
        assertSame(mesh, chunks.single())
    }

    @Test fun splitsLargeMeshWithoutDroppingOrCorruptingTriangles() {
        val vertices = ArrayList<Vec3>(65_538)
        val triangles = ArrayList<IntArray>(21_846)
        repeat(21_846) { index ->
            val x = index.toDouble() * 0.01
            val base = vertices.size
            vertices += Vec3(x, 0.0, 0.0)
            vertices += Vec3(x + 0.004, 0.0, 0.0)
            vertices += Vec3(x, 0.004, 0.0)
            triangles += intArrayOf(base, base + 1, base + 2)
        }
        val source = TriangleMesh3D(vertices, triangles, "dense-garment", true)

        val chunks = Vipx3DMeshChunker.split(source)

        assertNotNull(chunks)
        val result = chunks!!
        assertEquals(2, result.size)
        assertTrue(result.all {
            it.vertices.size <= Vipx3DMeshChunker.GLES_UNSIGNED_SHORT_VERTEX_LIMIT
        })
        assertEquals(source.triangles.size, result.sumOf { it.triangles.size })
        assertTrue(result.all { it.sourceBone == source.sourceBone && it.estimatedGeometry })
        assertTrue(result.all { it.validate().isEmpty() })
    }

    @Test fun rejectsInvalidMeshesAndImpossibleChunkLimits() {
        val invalid = TriangleMesh3D(
            listOf(Vec3(0.0, 0.0, 0.0)),
            listOf(intArrayOf(0, 0, 0)),
            "invalid",
            true
        )
        val valid = BodyVolumeMeshBuilder3D.buildSphere(
            Vec3(0.0, 0.0, 0.0), 0.1, "sphere"
        )!!
        assertNull(Vipx3DMeshChunker.split(invalid))
        assertNull(Vipx3DMeshChunker.split(valid, maxVertices = 2))
        assertNull(Vipx3DMeshChunker.split(valid, maxVertices = 65_536))
    }
}
