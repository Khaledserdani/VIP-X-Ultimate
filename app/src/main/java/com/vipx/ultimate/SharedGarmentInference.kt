package com.vipx.ultimate

/**
 * Process-scoped entry point for every VIP X try-on surface.
 *
 * UI surfaces (camera, gallery image, video and screen capture) must call this
 * object rather than constructing independent inference routers. The registry
 * does not select a network service or silently fall back to 3D: only explicitly
 * installed on-device engines are eligible.
 *
 * The app process owns the installed registry. Individual screens must never
 * call close(); they only submit requests and render returned frames.
 */
internal object SharedGarmentInference {
    private val registry = GarmentInferenceRegistry()

    /** Installs the process-wide engine set from the application composition root once. */
    fun install(engines: List<GarmentInferenceEngine>) = registry.install(engines)

    /** True only after an application-level engine set has been installed. */
    fun isConfigured(): Boolean = registry.isConfigured()

    suspend fun availableBackends(): List<GarmentInferenceBackend> =
        registry.availableBackends()

    /** Includes technical and licensing reasons; this does not imply a backend is executable. */
    suspend fun backendAvailability(): Map<GarmentInferenceBackend, EngineAvailability> =
        registry.backendAvailability()

    /**
     * Shared inference entry point for all app surfaces.
     * The caller retains ownership of request bitmaps; the backend must not
     * mutate personFrame and the returned result frame belongs to the caller.
     */
    suspend fun infer(
        backend: GarmentInferenceBackend,
        request: GarmentInferenceRequest
    ): GarmentInferenceResult = registry.infer(backend, request)

    /**
     * Terminal process-owner operation. Once closed, this registry cannot be
     * reinstalled; Android Activity/composable disposal must never call it.
     */
    fun close() = registry.close()
}
