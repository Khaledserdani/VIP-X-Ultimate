package com.vipx.ultimate

/**
 * Process-scoped entry point for every VIP X try-on surface.
 *
 * UI surfaces (camera, gallery image, video and screen capture) must call this
 * object rather than constructing their own inference routers. The registry
 * deliberately does not select a network service or silently fall back to 3D:
 * only explicitly installed on-device engines are eligible.
 *
 * The app process owns the installed router. Individual screens must never
 * call close(); they only submit requests and render returned frames.
 */
internal object SharedGarmentInference {
    private val lock = Any()

    @Volatile
    private var router: GarmentInferenceRouter? = null

    /**
     * Installs the process-wide engine set from the application composition
     * root exactly once. Re-installation is rejected to avoid closing a router
     * while another screen is using it.
     *
     * An empty list is a valid "no backend configured" state, not fake success.
     */
    fun install(engines: List<GarmentInferenceEngine>) {
        synchronized(lock) {
            check(router == null) { "Shared garment inference is already installed" }
            router = GarmentInferenceRouter(engines.toList())
        }
    }

    /** True only after an application-level engine set has been installed. */
    fun isConfigured(): Boolean = router != null

    suspend fun availableBackends(): List<GarmentInferenceBackend> {
        val current = router ?: return emptyList()
        return current.availableBackends()
    }

    /**
     * Shared inference entry point for all app surfaces.
     * The caller retains ownership of request bitmaps; the backend must not
     * mutate personFrame and the returned result frame belongs to the caller.
     */
    suspend fun infer(
        backend: GarmentInferenceBackend,
        request: GarmentInferenceRequest
    ): GarmentInferenceResult {
        val current = router
            ?: throw IllegalStateException("محرك التجربة الواقعية لم يُهيأ في التطبيق بعد")
        return current.infer(backend, request)
    }

    /**
     * Called only by the process/application owner during final shutdown,
     * never from an Activity or composable disposal callback.
     */
    fun close() {
        synchronized(lock) {
            router?.close()
            router = null
        }
    }
}
