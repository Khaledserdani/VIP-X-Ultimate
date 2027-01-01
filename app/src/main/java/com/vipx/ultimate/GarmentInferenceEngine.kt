package com.vipx.ultimate

import android.graphics.Bitmap

/**
 * Pluggable photorealistic try-on inference contract.
 *
 * CameraX/MediaProjection and MediaPipe remain responsible for frame capture
 * and body/pose signals. Implementations of this interface own garment
 * synthesis only; they must not create or control a video player.
 */
internal interface GarmentInferenceEngine : AutoCloseable {
    val backend: GarmentInferenceBackend

    /** Returns true only when the backend can accept a request on this device/configuration. */
    suspend fun isAvailable(): Boolean

    /**
     * Produces a try-on frame. Implementations must not mutate [request.personFrame]
     * and must release all temporary native/model resources after completion.
     */
    suspend fun infer(request: GarmentInferenceRequest): GarmentInferenceResult
}

internal enum class GarmentInferenceBackend {
    IDM_VTON,
    STABLE_DIFFUSION_XL,
    EXISTING_3D
}

internal data class GarmentInferenceRequest(
    val personFrame: Bitmap,
    val garmentImage: Bitmap,
    val poseLandmarks: FloatArray? = null,
    val segmentationMask: Bitmap? = null,
    val requestId: String
)

internal data class GarmentInferenceResult(
    val frame: Bitmap,
    val backend: GarmentInferenceBackend,
    /** Normalized 0..1 when supplied by the backend; null when unavailable. */
    val confidence: Float? = null,
    val processingTimeMs: Long? = null
)

/**
 * Explicit backend selection. No silent network fallback: callers choose a
 * backend and surface unavailable/error states to the user.
 */
internal class GarmentInferenceRouter(
    private val engines: List<GarmentInferenceEngine>
) : AutoCloseable {
    suspend fun availableBackends(): List<GarmentInferenceBackend> =
        engines.filter { runCatching { it.isAvailable() }.getOrDefault(false) }
            .map { it.backend }

    suspend fun infer(
        backend: GarmentInferenceBackend,
        request: GarmentInferenceRequest
    ): GarmentInferenceResult {
        val engine = engines.firstOrNull { it.backend == backend }
            ?: throw IllegalStateException("محرك تجربة الملابس غير مهيأ: $backend")
        if (!engine.isAvailable()) {
            throw IllegalStateException("محرك تجربة الملابس غير متاح حالياً: $backend")
        }
        return engine.infer(request)
    }

    override fun close() {
        engines.forEach { runCatching { it.close() } }
    }
}
