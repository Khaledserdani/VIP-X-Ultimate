package com.vipx.ultimate

import kotlin.math.sqrt

/**
 * World-space 3D rig and volumetric segment mesh.
 *
 * Coordinates are metres in a right-handed body-local space. Positions may be
 * estimated from monocular pose landmarks; the provenance flag prevents those
 * estimates from being confused with measured body dimensions.
 */
internal data class Vec3(val x: Double, val y: Double, val z: Double) {
    operator fun plus(other: Vec3) = Vec3(x + other.x, y + other.y, z + other.z)
    operator fun minus(other: Vec3) = Vec3(x - other.x, y - other.y, z - other.z)
    operator fun times(scale: Double) = Vec3(x * scale, y * scale, z * scale)
    fun dot(other: Vec3) = x * other.x + y * other.y + z * other.z
    fun cross(other: Vec3) = Vec3(
        y * other.z - z * other.y,
        z * other.x - x * other.z,
        x * other.y - y * other.x
    )
    fun length(): Double = sqrt(dot(this))
    fun normalized(): Vec3? {
        val n = length()
        return if (n > 1e-9 && n.isFinite()) this * (1.0 / n) else null
    }
    fun isFinite() = x.isFinite() && y.isFinite() && z.isFinite()
}

internal enum class RigDataOrigin { MONOCULAR_ESTIMATE, DEPTH_SENSOR, USER_CALIBRATED }

internal data class RigJoint3D(
    val name: String,
    val position: Vec3,
    val confidence: Double,
    val origin: RigDataOrigin
) {
    init {
        require(name.isNotBlank())
        require(position.isFinite())
        require(confidence in 0.0..1.0)
    }
}

internal data class RigBone3D(
    val name: String,
    val parentJoint: String,
    val childJoint: String,
    /** Radius is a model parameter, not a circumference measurement. */
    val radiusMetres: Double
) {
    init {
        require(name.isNotBlank() && parentJoint != childJoint)
        require(radiusMetres.isFinite() && radiusMetres > 0.0)
    }
}

internal data class ArticulatedRig3D(
    val joints: Map<String, RigJoint3D>,
    val bones: List<RigBone3D>,
    val timestampNanos: Long
) {
    fun validate(): List<String> = buildList {
        if (joints.isEmpty()) add("rig has no joints")
        bones.forEach { bone ->
            if (bone.parentJoint !in joints) add("missing parent joint: ${bone.parentJoint}")
            if (bone.childJoint !in joints) add("missing child joint: ${bone.childJoint}")
            val a = joints[bone.parentJoint]?.position
            val b = joints[bone.childJoint]?.position
            if (a != null && b != null && (b - a).length() < 1e-5) {
                add("zero-length bone: ${bone.name}")
            }
        }
    }

    companion object {
        /** Canonical human hierarchy; callers provide current tracked joint positions. */
        val humanBoneLayout = listOf(
            RigBone3D("spine", "pelvis", "chest", 0.13),
            RigBone3D("neck", "chest", "neck", 0.055),
            RigBone3D("leftUpperArm", "leftShoulder", "leftElbow", 0.045),
            RigBone3D("leftForearm", "leftElbow", "leftWrist", 0.035),
            RigBone3D("rightUpperArm", "rightShoulder", "rightElbow", 0.045),
            RigBone3D("rightForearm", "rightElbow", "rightWrist", 0.035),
            RigBone3D("leftThigh", "leftHip", "leftKnee", 0.075),
            RigBone3D("leftCalf", "leftKnee", "leftAnkle", 0.05),
            RigBone3D("rightThigh", "rightHip", "rightKnee", 0.075),
            RigBone3D("rightCalf", "rightKnee", "rightAnkle", 0.05)
        )
    }
}

internal data class TriangleMesh3D(
    val vertices: List<Vec3>,
    val triangles: List<IntArray>,
    val sourceBone: String,
    val estimatedGeometry: Boolean
) {
    fun validate(): List<String> = buildList {
        if (vertices.size < 3) add("mesh has too few vertices")
        if (vertices.any { !it.isFinite() }) add("mesh contains non-finite coordinates")
        if (triangles.isEmpty()) add("mesh has no triangles")
        triangles.forEachIndexed { index, face ->
            if (face.size != 3 || face.any { it !in vertices.indices } ||
                face.toSet().size != 3) {
                add("invalid triangle at index $index")
            } else {
                val a = vertices[face[0]]
                val b = vertices[face[1]]
                val c = vertices[face[2]]
                if ((b - a).cross(c - a).length() < 1e-10) {
                    add("degenerate triangle at index $index")
                }
            }
        }
        val varyingAxes = listOf(
            vertices.map { it.x }.distinct().size,
            vertices.map { it.y }.distinct().size,
            vertices.map { it.z }.distinct().size
        ).count { it > 1 }
        if (varyingAxes < 2) add("mesh has no two-dimensional surface extent")
    }
}

/**
 * Builds a closed, ring-based volume around each tracked bone. This is a
 * geometric 3D body proxy, not an anatomically scanned skin surface.
 */
internal data class TorsoCrossSection3D(
    val center: Vec3,
    val halfWidthMetres: Double,
    val halfDepthMetres: Double
) {
    init {
        require(center.isFinite())
        require(halfWidthMetres.isFinite() && halfWidthMetres > 0.0)
        require(halfDepthMetres.isFinite() && halfDepthMetres > 0.0)
    }
}

internal object BodyVolumeMeshBuilder3D {
    /**
     * Loft measured or explicitly estimated torso sections into a closed 3D
     * volume. Positive garmentEaseMetres creates a separate outer garment shell;
     * it does not alter the underlying body mesh.
     */
    fun buildTorso(
        sections: List<TorsoCrossSection3D>,
        radialSegments: Int = 24,
        garmentEaseMetres: Double = 0.0,
        meshName: String? = null
    ): TriangleMesh3D? {
        if (sections.size < 2 || radialSegments < 8 ||
            !garmentEaseMetres.isFinite() || garmentEaseMetres < 0.0) return null
        val vertices = ArrayList<Vec3>(sections.size * radialSegments + 2)
        sections.forEachIndexed { ringIndex, section ->
            val before = sections[(ringIndex - 1).coerceAtLeast(0)].center
            val after = sections[(ringIndex + 1).coerceAtMost(sections.lastIndex)].center
            val tangent = (after - before).normalized() ?: return null
            // Keep torso width in the image-horizontal plane and depth along Z
            // for an upright subject; switch reference only when the spine is near Z.
            val reference = if (kotlin.math.abs(tangent.z) > 0.9) Vec3(1.0, 0.0, 0.0)
                else Vec3(0.0, 0.0, 1.0)
            val u = tangent.cross(reference).normalized() ?: return null
            val v = tangent.cross(u).normalized() ?: return null
            val width = section.halfWidthMetres + garmentEaseMetres
            val depth = section.halfDepthMetres + garmentEaseMetres
            repeat(radialSegments) { i ->
                val angle = 2.0 * Math.PI * i / radialSegments
                vertices += section.center +
                    u * (kotlin.math.cos(angle) * width) +
                    v * (kotlin.math.sin(angle) * depth)
            }
        }
        val bottomCenter = vertices.size
        vertices += sections.first().center
        val topCenter = vertices.size
        vertices += sections.last().center
        val faces = ArrayList<IntArray>((sections.size - 1) * radialSegments * 2 + radialSegments * 2)
        for (ring in 0 until sections.lastIndex) {
            repeat(radialSegments) { i ->
                val next = (i + 1) % radialSegments
                val a = ring * radialSegments + i
                val b = ring * radialSegments + next
                val cIndex = (ring + 1) * radialSegments + i
                val d = (ring + 1) * radialSegments + next
                faces += intArrayOf(a, b, cIndex)
                faces += intArrayOf(b, d, cIndex)
            }
        }
        val lastStart = sections.lastIndex * radialSegments
        repeat(radialSegments) { i ->
            val next = (i + 1) % radialSegments
            faces += intArrayOf(bottomCenter, next, i)
            faces += intArrayOf(topCenter, lastStart + i, lastStart + next)
        }
        val mesh = TriangleMesh3D(vertices, faces,
            meshName ?: if (garmentEaseMetres > 0.0) "garment-shell" else "torso",
            estimatedGeometry = true)
        return mesh.takeIf { it.validate().isEmpty() }
    }

    fun buildBone(
        start: Vec3,
        end: Vec3,
        radiusMetres: Double,
        boneName: String,
        radialSegments: Int = 16
    ): TriangleMesh3D? {
        if (!start.isFinite() || !end.isFinite() ||
            !radiusMetres.isFinite() || radiusMetres <= 0.0 ||
            radialSegments < 6) return null
        val axis = (end - start).normalized() ?: return null
        val reference = if (kotlin.math.abs(axis.y) < 0.9) Vec3(0.0, 1.0, 0.0)
            else Vec3(1.0, 0.0, 0.0)
        val u = axis.cross(reference).normalized() ?: return null
        val v = axis.cross(u).normalized() ?: return null

        val vertices = ArrayList<Vec3>(radialSegments * 2 + 2)
        for (center in listOf(start, end)) {
            repeat(radialSegments) { i ->
                val angle = 2.0 * Math.PI * i / radialSegments
                val radial = u * (kotlin.math.cos(angle) * radiusMetres) +
                    v * (kotlin.math.sin(angle) * radiusMetres)
                vertices += center + radial
            }
        }
        val startCap = vertices.size
        vertices += start
        val endCap = vertices.size
        vertices += end

        val faces = ArrayList<IntArray>(radialSegments * 4)
        repeat(radialSegments) { i ->
            val next = (i + 1) % radialSegments
            val a = i
            val b = next
            val c = radialSegments + i
            val d = radialSegments + next
            faces += intArrayOf(a, b, c)
            faces += intArrayOf(b, d, c)
            faces += intArrayOf(startCap, b, a)
            faces += intArrayOf(endCap, c, d)
        }
        val mesh = TriangleMesh3D(vertices, faces, boneName, estimatedGeometry = true)
        return mesh.takeIf { it.validate().isEmpty() }
    }

    fun buildSphere(
        center: Vec3,
        radiusMetres: Double,
        meshName: String,
        latitudeSegments: Int = 8,
        longitudeSegments: Int = 12
    ): TriangleMesh3D? {
        if (!center.isFinite() || !radiusMetres.isFinite() || radiusMetres <= 0.0 ||
            latitudeSegments < 4 || longitudeSegments < 6) return null
        val vertices = ArrayList<Vec3>((latitudeSegments - 1) * longitudeSegments + 2)
        for (lat in 1 until latitudeSegments) {
            val phi = Math.PI * lat / latitudeSegments
            val ringRadius = radiusMetres * kotlin.math.sin(phi)
            val y = radiusMetres * kotlin.math.cos(phi)
            for (lon in 0 until longitudeSegments) {
                val theta = 2.0 * Math.PI * lon / longitudeSegments
                vertices += center + Vec3(
                    ringRadius * kotlin.math.cos(theta),
                    y,
                    ringRadius * kotlin.math.sin(theta)
                )
            }
        }
        val top = vertices.size
        vertices += center + Vec3(0.0, radiusMetres, 0.0)
        val bottom = vertices.size
        vertices += center + Vec3(0.0, -radiusMetres, 0.0)
        val ringCount = latitudeSegments - 1
        val faces = ArrayList<IntArray>(longitudeSegments * (ringCount * 2))
        for (ring in 0 until ringCount - 1) for (lon in 0 until longitudeSegments) {
            val next = (lon + 1) % longitudeSegments
            val a = ring * longitudeSegments + lon
            val b = ring * longitudeSegments + next
            val c = (ring + 1) * longitudeSegments + lon
            val d = (ring + 1) * longitudeSegments + next
            faces += intArrayOf(a, c, b)
            faces += intArrayOf(b, c, d)
        }
        for (lon in 0 until longitudeSegments) {
            val next = (lon + 1) % longitudeSegments
            faces += intArrayOf(top, lon, next)
            val last = (ringCount - 1) * longitudeSegments
            faces += intArrayOf(bottom, last + next, last + lon)
        }
        return TriangleMesh3D(vertices, faces, meshName, estimatedGeometry = true)
            .takeIf { it.validate().isEmpty() }
    }

    fun buildRig(rig: ArticulatedRig3D, radialSegments: Int = 16): List<TriangleMesh3D> {
        require(rig.validate().isEmpty()) { rig.validate().joinToString() }
        return rig.bones.mapNotNull { bone ->
            val start = rig.joints.getValue(bone.parentJoint).position
            val end = rig.joints.getValue(bone.childJoint).position
            buildBone(start, end, bone.radiusMetres, bone.name, radialSegments)
        }
    }
}
