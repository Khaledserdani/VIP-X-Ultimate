package com.vipx.ultimate

import android.content.Context
import android.graphics.Bitmap
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.framework.image.ByteBufferExtractor
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.poselandmarker.PoseLandmarker

/**
 * On-device pose tracker. Add pose_landmarker_full.task to app/src/main/assets
 * before runtime use. Pose landmarks are not exact circumferences or a dense surface.
 */
internal class HumanBodyTrackingEngine(
    context: Context,
    modelAssetPath: String = "pose_landmarker_full.task"
) : AutoCloseable {
    private val landmarker: PoseLandmarker
    // Lightweight temporal smoothing reduces landmark jitter between adjacent
    // video frames without carrying a stale pose across a tracking interruption.
    private var previousImagePoints: List<BodyLandmark>? = null
    private var previousWorldPoints: List<BodyLandmark>? = null
    private var previousTimestampMs: Long = -1L
    private var previousSilhouette: PersonSilhouette? = null

    init {
        val base = BaseOptions.builder().setModelAssetPath(modelAssetPath).build()
        val options = PoseLandmarker.PoseLandmarkerOptions.builder()
            .setBaseOptions(base)
            .setRunningMode(RunningMode.VIDEO)
            .setNumPoses(1)
            .setOutputSegmentationMasks(true)
            .setMinPoseDetectionConfidence(0.55f)
            .setMinPosePresenceConfidence(0.55f)
            .setMinTrackingConfidence(0.60f)
            .build()
        landmarker = PoseLandmarker.createFromOptions(context, options)
    }

    fun detect(bitmap: Bitmap, timestampMs: Long): TrackedBodyFrame? {
        require(timestampMs >= 0L)
        val result = landmarker.detectForVideo(BitmapImageBuilder(bitmap).build(), timestampMs)
        val screen = result.landmarks().firstOrNull() ?: run {
            resetTemporalSmoothing()
            return null
        }
        val world = result.worldLandmarks().firstOrNull()
        val rawSilhouette = result.segmentationMasks().orElse(emptyList()).firstOrNull()?.let { mask ->
            val buffer = ByteBufferExtractor.extract(mask).asFloatBuffer()
            val values = FloatArray(buffer.remaining())
            buffer.get(values)
            PersonSilhouette.fromConfidenceMask(mask.width, mask.height, values)
        }
        val screenPoints = screen.mapIndexed { index, p ->
            BodyLandmark(index, p.x(), p.y(), p.z(), p.visibility().orElse(0.0f))
        }
        val rawWorldPoints = world?.mapIndexed { index, p ->
            BodyLandmark(index, p.x(), p.y(), p.z(), p.visibility().orElse(0.0f))
        } ?: emptyList()
        val dt = if (previousTimestampMs >= 0L) timestampMs - previousTimestampMs else Long.MAX_VALUE
        // Reset after a pause, timestamp discontinuity, or non-monotonic frame.
        val canSmooth = dt in 1L..250L
        // Adapt smoothing to motion: retain stability while standing, but follow
        // fast jumps, falls and limb swings with less lag.
        val poseAlpha = if (canSmooth) {
            PoseMotionSmoothing.alpha(screenPoints, previousImagePoints)
        } else 1f
        val silhouette = smoothSilhouette(rawSilhouette, previousSilhouette, poseAlpha)
        previousSilhouette = silhouette
        val smoothedImagePoints = smoothLandmarks(
            current = screenPoints,
            previous = previousImagePoints,
            alpha = poseAlpha
        )
        val worldAlpha = if (canSmooth) {
            PoseMotionSmoothing.alpha(rawWorldPoints, previousWorldPoints)
        } else 1f
        val worldPoints = smoothLandmarks(
            current = rawWorldPoints,
            previous = previousWorldPoints,
            alpha = worldAlpha
        )
        previousImagePoints = smoothedImagePoints
        previousWorldPoints = worldPoints
        previousTimestampMs = timestampMs
        return TrackedBodyFrame(
            timestampMs = timestampMs,
            imageWidth = bitmap.width,
            imageHeight = bitmap.height,
            imageLandmarks = smoothedImagePoints,
            worldLandmarks = worldPoints,
            segmentationMaskAvailable = silhouette != null,
            silhouette = silhouette
        )
    }

    private fun smoothLandmarks(
        current: List<BodyLandmark>,
        previous: List<BodyLandmark>?,
        alpha: Float
    ): List<BodyLandmark> {
        if (alpha >= 1f || previous == null || previous.size != current.size) return current
        return current.mapIndexed { index, point ->
            val old = previous[index]
            // Do not blend across low-confidence points or different landmark identities.
            if (point.index != old.index || point.confidence < 0.45f || old.confidence < 0.45f) {
                point
            } else {
                val keep = 1f - alpha
                point.copy(
                    x = point.x * alpha + old.x * keep,
                    y = point.y * alpha + old.y * keep,
                    z = point.z * alpha + old.z * keep
                )
            }
        }
    }

    private fun smoothSilhouette(
        current: PersonSilhouette?,
        previous: PersonSilhouette?,
        alpha: Float
    ): PersonSilhouette? {
        if (current == null) return null
        if (alpha >= 1f || previous == null ||
            current.rowLeftEdges.size != previous.rowLeftEdges.size ||
            current.rowRightEdges.size != previous.rowRightEdges.size) return current
        val left = current.rowLeftEdges.indices.map { index ->
            val now = current.rowLeftEdges[index]
            val old = previous.rowLeftEdges[index]
            if (now.isFinite() && old.isFinite()) now * alpha + old * (1f - alpha) else now
        }
        val right = current.rowRightEdges.indices.map { index ->
            val now = current.rowRightEdges[index]
            val old = previous.rowRightEdges[index]
            if (now.isFinite() && old.isFinite()) now * alpha + old * (1f - alpha) else now
        }
        return current.copy(rowLeftEdges = left, rowRightEdges = right)
    }

    private fun resetTemporalSmoothing() {
        previousImagePoints = null
        previousWorldPoints = null
        previousSilhouette = null
        previousTimestampMs = -1L
    }

    override fun close() {
        resetTemporalSmoothing()
        landmarker.close()
    }
}

internal enum class LandmarkSource { OBSERVED, TEMPORAL_PREDICTED, UNKNOWN }

internal data class BodyLandmark(
    val index: Int,
    val x: Float,
    val y: Float,
    val z: Float,
    val confidence: Float,
    val source: LandmarkSource = LandmarkSource.OBSERVED
)

internal data class TrackedBodyFrame(
    val timestampMs: Long,
    val imageWidth: Int,
    val imageHeight: Int,
    val imageLandmarks: List<BodyLandmark>,
    val worldLandmarks: List<BodyLandmark>,
    val segmentationMaskAvailable: Boolean,
    val silhouette: PersonSilhouette? = null
) {
    fun hasReliablePose(minConfidence: Float = 0.60f): Boolean {
        if (imageLandmarks.size < 33) return false
        for (index in intArrayOf(11, 12, 23, 24)) {
            val point = imageLandmarks.getOrNull(index) ?: return false
            val threshold = if (point.source == LandmarkSource.TEMPORAL_PREDICTED) 0.30f else minConfidence
            if (point.confidence < threshold || point.source == LandmarkSource.UNKNOWN) return false
        }
        return true
    }

    fun regionBounds(indices: IntArray, minConfidence: Float = 0.35f): BodyRegionBounds? {
        val points = ArrayList<BodyLandmark>()
        for (index in indices) {
            val point = imageLandmarks.getOrNull(index) ?: continue
            if (point.confidence >= minConfidence && point.x.isFinite() && point.y.isFinite()) {
                points.add(point)
            }
        }
        if (points.size < 2) return null
        var left = Float.POSITIVE_INFINITY
        var top = Float.POSITIVE_INFINITY
        var right = Float.NEGATIVE_INFINITY
        var bottom = Float.NEGATIVE_INFINITY
        for (point in points) {
            left = minOf(left, point.x)
            top = minOf(top, point.y)
            right = maxOf(right, point.x)
            bottom = maxOf(bottom, point.y)
        }
        return BodyRegionBounds(left, top, right, bottom)
    }

    /** Landmark envelopes only; not pixel-accurate body contours. */
    fun anatomyRegions(): Map<String, BodyRegionBounds?> = mapOf(
        "shoulders" to regionBounds(intArrayOf(11, 12)),
        "left_arm" to regionBounds(intArrayOf(11, 13, 15)),
        "right_arm" to regionBounds(intArrayOf(12, 14, 16)),
        "torso" to regionBounds(intArrayOf(11, 12, 23, 24)),
        "hips" to regionBounds(intArrayOf(23, 24)),
        "left_leg" to regionBounds(intArrayOf(23, 25, 27, 29, 31)),
        "right_leg" to regionBounds(intArrayOf(24, 26, 28, 30, 32))
    )
}

internal data class BodyRegionBounds(
    val left: Float, val top: Float, val right: Float, val bottom: Float
) {
    val width: Float get() = (right - left).coerceAtLeast(0f)
    val height: Float get() = (bottom - top).coerceAtLeast(0f)
}
