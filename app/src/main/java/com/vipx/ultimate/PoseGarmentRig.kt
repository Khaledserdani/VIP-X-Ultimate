package com.vipx.ultimate

/**
 * Builds a garment-only 2D mesh from body landmarks.
 * The torso is anchored only to shoulders and hips; face visibility and arm
 * visibility are not prerequisites. Sleeves are added only when that arm's
 * elbow and wrist are both reliable.
 *
 * This is a landmark envelope, not a pixel-accurate body contour. The measured
 * body-surface model is a separate path and must not be fabricated from RGB pose.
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
    val reason: String,
    /** Dense torso boundary from MediaPipe's person-segmentation mask, when available. */
    val torsoContour: List<GarmentOverlayVertex> = emptyList()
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
        // In a side-on turn, left/right landmarks can nearly overlap in screen X.
        // When a valid segmentation mask exists, let its visible silhouette carry
        // the width instead of rejecting the whole torso as a zero-width pose.
        val hasUsableMask = frame.silhouette?.valid == true
        val minProjectedWidth = if (hasUsableMask) 0.004f else 0.02f
        if (shoulderWidth < minProjectedWidth || hipWidth < minProjectedWidth) {
            return invalid("عرض الجذع غير كافٍ ولا توجد حدود مرئية موثوقة")
        }

        val shoulderMidX = (leftShoulder.x + rightShoulder.x) / 2f
        val shoulderMidY = (leftShoulder.y + rightShoulder.y) / 2f
        val hipMidX = (leftHip.x + rightHip.x) / 2f
        val hipMidY = (leftHip.y + rightHip.y) / 2f
        val torsoHeight = hipMidY - shoulderMidY
        if (!torsoHeight.isFinite() || torsoHeight < 0.04f) {
            return invalid("ارتفاع الجذع غير كافٍ")
        }

        // Follow the body's lean instead of keeping the waist on a vertical
        // line below the shoulders. Pelvis anchors retain their measured x/y,
        // so a turned or tilted pelvis is not flattened.
        // Interpolate each side independently. This preserves torso lean,
        // a slanted waistline and the visible pelvis rotation in 2D.
        fun along(a: BodyLandmark, b: BodyLandmark, t: Float) =
            GarmentOverlayVertex(a.x + (b.x - a.x) * t, a.y + (b.y - a.y) * t)
        val leftWaist = along(leftShoulder, leftHip, 0.58f)
        val rightWaist = along(rightShoulder, rightHip, 0.58f)
        val leftChest = along(leftShoulder, leftHip, 0.28f)
        val rightChest = along(rightShoulder, rightHip, 0.28f)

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
            leftWaist,
            rightWaist,
            // Preserve the actual left/right hip positions, including their
            // vertical offset when the pelvis turns or tilts.
            GarmentOverlayVertex(leftHip.x, leftHip.y, true),
            GarmentOverlayVertex(rightHip.x, rightHip.y, true),
            GarmentOverlayVertex(hipMidX, hipMidY),
            // Chest fitting anchors follow each side of the torso independently.
            // These are 2D garment guides, not a measured 3D anatomical surface.
            leftChest,
            rightChest
        )
        val sleeves = (if (leftArm.second) 1 else 0) + (if (rightArm.second) 1 else 0)
        val contour = buildSegmentationTorsoContour(frame.silhouette, shoulderMidX, shoulderMidY, hipMidX, hipMidY, shoulderWidth, hipWidth)
        return GarmentOverlayMesh(
            vertices = vertices,
            bodyAnchorIndices = listOf(0, 1, 2, 3, 4, 5, 8, 9),
            valid = true,
            reason = if (contour.size >= 24) "حدود الجسم الدقيقة مستخرجة من قناع الفصل؛ الجذع والذراعان جاهزان"
                else if (sleeves == 2) "قالب الجذع والذراعين جاهز؛ قناع الحدود الدقيقة غير متاح"
                else "قالب الجذع جاهز؛ الأكمام تنتظر وضوح الذراع",
            torsoContour = contour
        )
    }


    /**
     * Builds a dense torso boundary from the person-segmentation mask.
     * Pose landmarks constrain the search corridor so nearby objects and
     * extended arms are not mistaken for the torso.
     */
    private fun buildSegmentationTorsoContour(
        silhouette: PersonSilhouette?,
        shoulderCenterX: Float,
        shoulderY: Float,
        hipCenterX: Float,
        hipY: Float,
        shoulderWidth: Float,
        hipWidth: Float
    ): List<GarmentOverlayVertex> {
        if (silhouette?.valid != true || silhouette.rowLeftEdges.size < 48 ||
            silhouette.rowRightEdges.size != silhouette.rowLeftEdges.size) return emptyList()
        val top = shoulderY.coerceIn(0f, 1f)
        val bottom = hipY.coerceIn(0f, 1f)
        if (bottom - top < 0.04f) return emptyList()
        val left = ArrayList<GarmentOverlayVertex>(48)
        val right = ArrayList<GarmentOverlayVertex>(24)
        val maskTop = silhouette.top.toFloat() / silhouette.maskHeight
        val maskHeight = (silhouette.bottom - silhouette.top + 1).toFloat() / silhouette.maskHeight
        if (maskHeight <= 0f) return emptyList()
        val count = silhouette.rowLeftEdges.size
        repeat(48) { index ->
            val t = index / 47f
            val y = top + (bottom - top) * t
            val maskIndex = (((y - maskTop) / maskHeight) * (count - 1)).toInt().coerceIn(0, count - 1)
            val maskLeft = silhouette.rowLeftEdges[maskIndex]
            val maskRight = silhouette.rowRightEdges[maskIndex]
            if (!maskLeft.isFinite() || !maskRight.isFinite() || maskRight <= maskLeft) return@repeat
            val center = shoulderCenterX + (hipCenterX - shoulderCenterX) * t
            // Keep a minimum search corridor for near-profile poses; the
            // segmentation edges still determine the actual garment boundary.
            val halfWidth = maxOf(
                (shoulderWidth * (1f - t) + hipWidth * t) * 0.58f,
                0.045f
            )
            val contourLeft = maxOf(maskLeft, center - halfWidth).coerceIn(0f, 1f)
            val contourRight = minOf(maskRight, center + halfWidth).coerceIn(0f, 1f)
            if (contourRight - contourLeft < 0.008f) return@repeat
            left += GarmentOverlayVertex(contourLeft, y)
            right += GarmentOverlayVertex(contourRight, y)
        }
        if (left.size < 12 || right.size != left.size) return emptyList()
        return left + right.asReversed()
    }

    private fun validPoint(point: BodyLandmark, threshold: Float): Boolean =
        point.x.isFinite() && point.y.isFinite() && point.x in 0f..1f &&
            point.y in 0f..1f && point.confidence >= threshold &&
            point.source != LandmarkSource.UNKNOWN

    private fun invalid(reason: String) =
        GarmentOverlayMesh(emptyList(), emptyList(), false, reason)
}
