package com.vipx.ultimate

/**
 * Splits large triangle meshes into independent chunks that fit GLES unsigned-short
 * element indices. Vertices are duplicated only at chunk boundaries; triangle
 * topology and source provenance are preserved.
 */
internal object Vipx3DMeshChunker {
    const val GLES_UNSIGNED_SHORT_VERTEX_LIMIT = 65_535

    fun split(
        mesh: TriangleMesh3D,
        maxVertices: Int = GLES_UNSIGNED_SHORT_VERTEX_LIMIT
    ): List<TriangleMesh3D>? {
        if (maxVertices !in 3..GLES_UNSIGNED_SHORT_VERTEX_LIMIT ||
            mesh.validate().isNotEmpty()) return null
        if (mesh.vertices.size <= maxVertices) return listOf(mesh)

        val chunks = mutableListOf<TriangleMesh3D>()
        var vertices = mutableListOf<Vec3>()
        var triangles = mutableListOf<IntArray>()
        var remap = mutableMapOf<Int, Int>()

        fun flush() {
            if (triangles.isNotEmpty()) {
                chunks += TriangleMesh3D(
                    vertices.toList(),
                    triangles.toList(),
                    mesh.sourceBone,
                    mesh.estimatedGeometry
                )
                vertices = mutableListOf()
                triangles = mutableListOf()
                remap = mutableMapOf()
            }
        }

        for (face in mesh.triangles) {
            val additional = face.count { it !in remap }
            if (remap.size + additional > maxVertices) flush()
            val mapped = IntArray(3)
            for (corner in 0..2) {
                val sourceIndex = face[corner]
                mapped[corner] = remap.getOrPut(sourceIndex) {
                    val next = vertices.size
                    vertices += mesh.vertices[sourceIndex]
                    next
                }
            }
            triangles += mapped
        }
        flush()
        return chunks.takeIf { result ->
            result.isNotEmpty() && result.all {
                it.vertices.size <= maxVertices && it.validate().isEmpty()
            }
        }
    }
}
