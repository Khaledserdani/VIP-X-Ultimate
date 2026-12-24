package com.vipx.ultimate

import org.junit.Assert.*
import org.junit.Test

class Vipx3DGeometryPackerTest {
    @Test fun offsetsTriangleIndicesAcrossSeparateMeshes() {
        val first = BodyVolumeMeshBuilder3D.buildBone(
            Vec3(-0.1, 0.0, 0.0), Vec3(-0.1, 0.5, 0.1), 0.04, "left-arm"
        )!!
        val second = BodyVolumeMeshBuilder3D.buildBone(
            Vec3(0.1, 0.0, 0.0), Vec3(0.1, 0.5, -0.1), 0.04, "right-arm"
        )!!
        val packed = Vipx3DGeometryPacker.pack(listOf(first, second))
        assertNotNull(packed)
        val result = packed!!
        assertEquals((first.vertices.size + second.vertices.size) * 3, result.vertices.size)
        assertEquals((first.triangles.size + second.triangles.size) * 3, result.triangles.size)
        val offset = first.vertices.size
        val secondMeshIndices = result.triangles.drop(first.triangles.size * 3)
        assertTrue(secondMeshIndices.all { it in offset until offset + second.vertices.size })
    }

    @Test fun keepsOpaqueLiningTrianglesSeparateFromOuterFabric() {
        val lining = BodyVolumeMeshBuilder3D.buildSphere(
            Vec3(0.0, 0.0, 0.0), 0.12, "lining-torso"
        )!!
        val outer = BodyVolumeMeshBuilder3D.buildSphere(
            Vec3(0.0, 0.0, 0.0), 0.14, "garment-torso"
        )!!
        val body = BodyVolumeMeshBuilder3D.buildSphere(
            Vec3(0.0, 0.0, 0.0), 0.10, "occluder-body"
        )!!
        val packed = Vipx3DGeometryPacker.pack(listOf(body, lining, outer))!!
        assertEquals(body.triangles.size * 3, packed.occluderTriangles.size)
        assertEquals(lining.triangles.size * 3, packed.liningTriangles.size)
        assertEquals(outer.triangles.size * 3, packed.outerTriangles.size)
        assertEquals(
            packed.triangles.size,
            packed.occluderTriangles.size + packed.liningTriangles.size + packed.outerTriangles.size
        )
    }

    @Test fun rejectsInvalidMeshesAndMeshesBeyondUnsignedShortIndexRange() {
        val valid = BodyVolumeMeshBuilder3D.buildSphere(
            Vec3(0.0, 0.0, 0.0), 0.1, "sphere"
        )!!
        assertNull(Vipx3DGeometryPacker.pack(emptyList()))
        assertNull(Vipx3DGeometryPacker.pack(listOf(valid), maxVertices = 10))
        val invalid = TriangleMesh3D(
            listOf(Vec3(0.0, 0.0, 0.0)),
            listOf(intArrayOf(0, 0, 0)), "bad", true
        )
        assertNull(Vipx3DGeometryPacker.pack(listOf(invalid)))
    }
    @Test fun previewAndFloatingOverlayFallBackTogetherWhenPacked3DIsUnavailable() {
        val mesh = BodyVolumeMeshBuilder3D.buildSphere(
            Vec3(0.0, 0.0, 0.0), 0.1, "garment-torso"
        )!!
        val packed = Vipx3DGeometryPacker.pack(listOf(mesh))!!
        assertTrue(Vipx3DPreviewReadiness.isReady(packed, listOf(mesh), hasRig = true))
        assertFalse(Vipx3DPreviewReadiness.isReady(null, listOf(mesh), hasRig = true))
        assertFalse(Vipx3DPreviewReadiness.isReady(packed, emptyList(), hasRig = true))
        assertFalse(Vipx3DPreviewReadiness.isReady(packed, null, hasRig = true))
        assertFalse(Vipx3DPreviewReadiness.isReady(packed, listOf(mesh), hasRig = false))
    }

}
