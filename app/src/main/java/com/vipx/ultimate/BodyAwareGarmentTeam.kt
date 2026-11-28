package com.vipx.ultimate

import kotlin.math.hypot

/** Four body-aware specialist outputs derived from the currently observed pose. */
internal object BodyAwareGarmentTeam {
    fun analyze(
        frame: TrackedBodyFrame,
        rig: ArticulatedRig3D,
        style: SheerGarmentStyle,
        motion: BodyMotionState
    ): List<Pair<String, String>> {
        val p = frame.imageLandmarks
        if (p.size < 33 || !frame.hasReliablePose(0.45f)) return emptyList()
        fun distance(a: Int, b: Int): Double {
            val x = (p[a].x - p[b].x).toDouble()
            val y = (p[a].y - p[b].y).toDouble()
            return hypot(x, y)
        }
        val shoulderWidth = distance(11, 12)
        val hipWidth = distance(23, 24)
        val torsoLength = (distance(11, 23) + distance(12, 24)) * 0.5
        val confidence = listOf(11, 12, 13, 14, 15, 16, 23, 24, 25, 26, 27, 28)
            .map { p[it].confidence }.average()
        val metrics = PoseMotionAnalyzer.analyze(frame)
        val hipShoulderRatio = if (shoulderWidth > 1e-5) hipWidth / shoulderWidth else 0.0
        val leftLeg = distance(23, 25) + distance(25, 27)
        val rightLeg = distance(24, 26) + distance(26, 28)
        val torsoLegRatio = if (leftLeg + rightLeg > 1e-5) (2.0 * torsoLength) / (leftLeg + rightLeg) else 0.0
        val confidenceLabel = when {
            confidence >= 0.82 -> "مرتفع"
            confidence >= 0.62 -> "متوسط"
            else -> "منخفض"
        }
        val fit = "قراءة الجسم من الهيكل: عرض الكتفين النسبي %.3f؛ نسبة الورك/الكتفين %.2f؛ نسبة الجذع إلى الساقين %.2f. هذه نسب داخل الصورة وليست سنتيمترات أو محيطات مقاسة. ثقة النقاط: $confidenceLabel (%.0f%%)."
            .format(shoulderWidth, hipShoulderRatio, torsoLegRatio, confidence * 100.0)
        val fabric = "الخامة المختارة: $style. " + when (motion.event) {
            BodyMotionEvent.JUMP_ASCENT, BodyMotionEvent.AIRBORNE, BodyMotionEvent.LANDING ->
                "تثبيت نقاط الكتف والخصر، والسماح بحركة الحافة والأكمام مع امتصاص اهتزاز الهبوط."
            BodyMotionEvent.FALLING ->
                "إظهار انزياح القماش مع التسارع دون انفصال اللباس عن الجسم، ثم إعادة الاستقرار بعد استعادة الوقوف."
            BodyMotionEvent.MOVING -> "الحفاظ على مرونة المفاصل وتقليل اهتزاز الأطراف أثناء الحركة."
            else -> "الحفاظ على انسياب القماش مع تثبيت مناطق الارتكاز حول الجذع والمفاصل."
        } + " البطانة الداخلية تبقى معتمة في جميع الأنماط."
        val movement = buildString {
            append("الحركة المرصودة: ${motion.arabicLabel}؛ سرعة مركز الحوض الرأسية المقدرة ")
            append("%.2f".format(motion.verticalVelocity))
            append(" وحدة صورة/ثانية؛ ميل الجذع ")
            append("%.1f".format(motion.torsoLeanDegrees))
            append(" درجة.")
            metrics?.let {
                append(" ميل الكتفين ")
                append("%.1f°".format(it.shoulderTiltDegrees))
                append("، ميل الوركين ")
                append("%.1f°".format(it.hipTiltDegrees))
                append("، ثني المرفقين ")
                append(it.leftElbowFlexionDegrees?.let { v -> "%.1f°".format(v) } ?: "غير متاح")
                append(" / ")
                append(it.rightElbowFlexionDegrees?.let { v -> "%.1f°".format(v) } ?: "غير متاح")
                append(".")
            }
        }
        val validJoints = rig.joints.values.count { it.confidence >= 0.55 }
        val quality = "جودة التتبع: $validJoints من ${rig.joints.size} مفاصل بثقة 55% أو أكثر؛ قناع الجسم: ${if (frame.segmentationMaskAvailable) "متاح" else "غير متاح"}؛ دقة الاستدلال: $confidenceLabel. لا يُعلن نجاح المقاس الفيزيائي دون معايرة أو قياسات فعلية."
        return listOf(
            "مساعد القياس والملاءمة" to fit,
            "مساعد القماش والبطانة" to fabric,
            "مساعد الحركة والتتبع" to movement,
            "مساعد الاختبار والجودة" to quality
        )
    }
}
