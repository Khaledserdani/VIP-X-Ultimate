package com.vipx.ultimate

/**
 * Adaptive temporal smoothing for normalized MediaPipe pose landmarks.
 * A high alpha follows rapid motion; a lower alpha damps stationary-frame jitter.
 * This predicts no hidden geometry and never modifies the source video.
 */
internal object PoseMotionSmoothing {
    fun alpha(
        current: List<BodyLandmark>,
        previous: List<BodyLandmark>?,
        baseAlpha: Float = 0.68f
    ): Float {
        if (previous == null || previous.size != current.size || current.isEmpty()) {
            return 1f
        }
        val displacements = current.indices.mapNotNull { index ->
            val now = current[index]
            val before = previous[index]
            if (now.index != before.index || now.confidence < 0.45f ||
                before.confidence < 0.45f ||
                !now.x.isFinite() || !now.y.isFinite() ||
                !before.x.isFinite() || !before.y.isFinite()
            ) null else {
                val dx = now.x - before.x
                val dy = now.y - before.y
                kotlin.math.sqrt(dx * dx + dy * dy)
            }
        }
        if (displacements.size < 4) return 1f
        val sorted = displacements.sorted()
        val median = sorted[sorted.size / 2]
        return when {
            median >= 0.075f -> 0.94f
            median >= 0.035f -> 0.86f
            else -> baseAlpha.coerceIn(0.55f, 1f)
        }
    }
}
