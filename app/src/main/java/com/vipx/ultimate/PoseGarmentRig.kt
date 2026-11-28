package com.vipx.ultimate

/**
 * Builds a garment-only 2D mesh from body landmarks.
 * The torso is anchored only to shoulders and hips; face visibility and arm
 * visibility are not prerequisites. Sleeves are added only when that arm's
 * elbow and wrist are both reliable.
 */
internal data class GarmentOverlayVertex(
    val x: Float,
    val y: Float,
    val anchor: Boolean = false
)

internal data class GarmentOverlayMesh(
    val vertices: List<GarmentOverlayVertex>,
    val bodyAnchorIndices: List<Int>,
    val valid: Boolean,
    val reason: String
)

internal object PoseGarmentRig {
    private const val MIN_CONFIDENCE = 0.55f

    fun build(frame: TrackedBodyFrame): GarmentOverlayMesh {
        // This gate checks shoulders and hips only; it never requires face landmarks.
        if (!frame.hasReliablePose(MIN_CONFIDENCE)) return invalid("نقاط الجذع غير موثوقة")

        val leftShoulder = frame.imageLandmarks[11]
        val rightShoulder = frame.imageLandmarks[12]
        val leftHip = frame.imageLandmarks[23]
        val rightHip = frame.imageLandmarks[24]
        val torsoPoints = listOf(leftShoulder, rightShoulder, leftHip, rightHip)
        if (torsoPoints.any { !validPoint(it, MIN_CONFIDENCE) }) {
            return invalid("نقاط الكتفين أو الوركين غير واضحة")
        }
        if (leftShoulder.y >= leftHip.y || rightShoulder.y >= rightHip.y) {
            return invalid("اتجاه الجذع غير صالح لتركيب القالب")
        }

        val shoulderWidth = kotlin.math.abs(rightShoulder.x - leftShoulder.x)
        val hipWidth = kotlin.math.abs(rightHip.x - leftHip.x)
        if (shoulderWidth < 0.025f || hipWidth < 0.02f) {
            return invalid("المسافة بين نقاط الجسم صغيرة جداً")
        }

        val shoulderMidX = (leftShoulder.x + rightShoulder.x) / 2f
        val shoulderMidY = (leftShoulder.y + rightShoulder.y) / 2f
        val hipMidX = (leftHip.x + rightHip.x) / 2f
        val hipMidY = (leftHip.y + rightHip.y) / 2f
        val torsoHeight = hipMidY - shoulderMidY
        val waistY = shoulderMidY + torsoHeight * 0.58f
        val landmarkWaistHalfWidth = (shoulderWidth * 0.34f).coerceAtLeast(hipWidth * 0.48f)

        val silhouette = frame.silhouette?.takeIf { it.valid }
        val silhouetteWaistHalfWidth = silhouette?.let { mask ->
            val row = mask.rowWidths[(0.58f * (mask.rowWidths.size - 1)).toInt()]
            val maskBoxWidth = (mask.right - mask.left + 1).toFloat()
            row * maskBoxWidth / mask.maskWidth.toFloat() * 0.5f
        }
        val waistHalfWidth = if (silhouetteWaistHalfWidth != null &&
            silhouetteWaistHalfWidth.isFinite() && silhouetteWaistHalfWidth > 0f) {
            landmarkWaistHalfWidth * 0.65f +
                minOf(silhouetteWaistHalfWidth, landmarkWaistHalfWidth * 1.45f) * 0.35f
        } else landmarkWaistHalfWidth

        val hipHalfWidth = silhouette?.let { mask ->
            val row = mask.rowWidths[(0.76f * (mask.rowWidths.size - 1)).toInt()]
            row * (mask.right - mask.left + 1).toFloat() / mask.maskWidth.toFloat() * 0.5f
        }?.takeIf { it.isFinite() && it > 0f }?.let {
            hipWidth * 0.35f + minOf(it, hipWidth * 0.75f) * 0.65f
        } ?: hipWidth * 0.5f

        fun point(index: Int, fallback: BodyLandmark): BodyLandmark =
            frame.imageLandmarks.getOrNull(index) ?: fallback

        fun arm(shoulder: BodyLandmark, elbowIndex: Int, wristIndex: Int): Triple<BodyLandmark, Boolean, BodyLandmark> {
            val elbow = point(elbowIndex, shoulder)
            val wrist = point(wristIndex, shoulder)
            return if (validPoint(elbow, 0.40f) && validPoint(wrist, 0.40f)) {
                Triple(elbow, true, wrist)
            } else {
                // Collapse only the unavailable sleeve; keep the torso mesh visible.
                Triple(shoulder, false, shoulder)
            }
        }

        val leftArm = arm(leftShoulder, 13, 15)
        val rightArm = arm(rightShoulder, 14, 16)
        val vertices = listOf(
            GarmentOverlayVertex(leftShoulder.x, leftShoulder.y, true),
            GarmentOverlayVertex(rightShoulder.x, rightShoulder.y, true),
            GarmentOverlayVertex(leftArm.first.x, leftArm.first.y, leftArm.second),
            GarmentOverlayVertex(rightArm.first.x, rightArm.first.y, rightArm.second),
            GarmentOverlayVertex(leftArm.third.x, leftArm.third.y, leftArm.second),
            GarmentOverlayVertex(rightArm.third.x, rightArm.third.y, rightArm.second),
            GarmentOverlayVertex(shoulderMidX - waistHalfWidth, waistY),
            GarmentOverlayVertex(shoulderMidX + waistHalfWidth, waistY),
            GarmentOverlayVertex(hipMidX - hipHalfWidth, leftHip.y, true),
            GarmentOverlayVertex(hipMidX + hipHalfWidth, rightHip.y, true),
            GarmentOverlayVertex(hipMidX, hipMidY)
        )
        val sleeves = (if (leftArm.second) 1 else 0) + (if (rightArm.second) 1 else 0)
        return GarmentOverlayMesh(
            vertices = vertices,
            bodyAnchorIndices = listOf(0, 1, 2, 3, 4, 5, 8, 9),
            valid = true,
            reason = if (sleeves == 2) "قالب الجذع والذراعين جاهز"
                else "قالب الجذع جاهز؛ الأكمام تنتظر وضوح الذراع"
        )
    }

    private fun validPoint(point: BodyLandmark, threshold: Float): Boolean =
        point.x.isFinite() && point.y.isFinite() && point.x in 0f..1f &&
            point.y in 0f..1f && point.confidence >= threshold &&
            point.source != LandmarkSource.UNKNOWN

    private fun invalid(reason: String) =
        GarmentOverlayMesh(emptyList(), emptyList(), false, reason)
}
