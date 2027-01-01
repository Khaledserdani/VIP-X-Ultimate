package com.vipx.ultimate

import android.graphics.Bitmap
import kotlinx.coroutines.CancellationException

/**
 * Explains why a backend can or cannot accept an inference request.
 * License restrictions are kept distinct from device/runtime failures.
 */
internal sealed interface EngineAvailability {
    data object Available : EngineAvailability
    data class Unavailable(val reason: String) : EngineAvailability
    data class LicenseRestricted(
        val component: String,
        val reason: String
    ) : EngineAvailability
}

/**
 * Pluggable photorealistic try-on inference contract.
 *
 * CameraX/MediaProjection and MediaPipe remain responsible for frame capture
 * and body/pose signals. Implementations own garment synthesis only; they must
 * not create or control a video player.
 */
internal interface GarmentInferenceEngine : AutoCloseable {
    val backend: GarmentInferenceBackend

    /** Return Available only when this backend can really accept a request. */
    suspend fun availability(): EngineAvailability

    /** Compatibility helper for callers that only need a Boolean. */
    suspend fun isAvailable(): Boolean =
        availability() is EngineAvailability.Available

    /**
     * Produces a try-on frame. Implementations must not mutate
     * [request.personFrame] and must release temporary native/model resources.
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
    val requestId: String,
    /** Optional normalized progress callback. Values should be in 0f..1f. */
    val onProgress: (Float) -> Unit = {}
)

internal data class GarmentInferenceResult(
    val frame: Bitmap,
    val backend: GarmentInferenceBackend,
    /** Normalized 0..1 when supplied by the backend; null when unavailable. */
    val confidence: Float? = null,
    val processingTimeMs: Long? = null
)

/**
 * Explicit backend selection. No silent network fallback and no automatic
 * substitution of the independent 3D renderer for photorealistic synthesis.
 */
internal class GarmentInferenceRouter(
    private val engines: List<GarmentInferenceEngine>
) : AutoCloseable {
    private suspend fun checkedAvailability(
        engine: GarmentInferenceEngine
    ): EngineAvailability = try {
        engine.availability()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: Exception) {
        EngineAvailability.Unavailable(
            error.message ?: error::class.simpleName ?: "unknown availability error"
        )
    }

    suspend fun availableBackends(): List<GarmentInferenceBackend> =
        engines.mapNotNull { engine ->
            if (checkedAvailability(engine) is EngineAvailability.Available) {
                engine.backend
            } else {
                null
            }
        }

    suspend fun backendAvailability(): Map<GarmentInferenceBackend, EngineAvailability> =
        engines.associate { engine ->
            engine.backend to checkedAvailability(engine)
        }

    suspend fun infer(
        backend: GarmentInferenceBackend,
        request: GarmentInferenceRequest
    ): GarmentInferenceResult {
        val engine = engines.firstOrNull { it.backend == backend }
            ?: throw IllegalStateException("محرك تجربة الملابس غير مهيأ: $backend")

        when (val availability = checkedAvailability(engine)) {
            EngineAvailability.Available -> Unit
            is EngineAvailability.Unavailable ->
                throw IllegalStateException(
                    "محرك تجربة الملابس غير متاح حالياً: $backend (${availability.reason})"
                )
            is EngineAvailability.LicenseRestricted ->
                throw IllegalStateException(
                    "محرك تجربة الملابس مقيد الترخيص: $backend " +
                        "(${availability.component}: ${availability.reason})"
                )
        }
        return engine.infer(request)
    }

    override fun close() {
        engines.forEach { runCatching { it.close() } }
    }
}
