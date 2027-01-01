package com.vipx.ultimate

/**
 * Owns one process-lifetime inference router.
 *
 * Kept separate from the singleton facade so its one-time installation and
 * terminal shutdown rules can be tested without mutating global process state.
 */
internal class GarmentInferenceRegistry : AutoCloseable {
    private val lock = Any()
    private var router: GarmentInferenceRouter? = null
    private var closed = false

    fun install(engines: List<GarmentInferenceEngine>) {
        synchronized(lock) {
            check(!closed) { "Shared garment inference registry is closed" }
            check(router == null) { "Shared garment inference is already installed" }
            require(engines.isNotEmpty()) {
                "At least one real inference engine must be installed"
            }
            require(engines.map { it.backend }.distinct().size == engines.size) {
                "Only one engine may be registered for each backend"
            }
            router = GarmentInferenceRouter(engines.toList())
        }
    }

    fun isConfigured(): Boolean = synchronized(lock) {
        !closed && router != null
    }

    suspend fun availableBackends(): List<GarmentInferenceBackend> {
        val current = synchronized(lock) { router }
        return current?.availableBackends() ?: emptyList()
    }

    /** Returns a reason for each registered backend, including license blocks. */
    suspend fun backendAvailability(): Map<GarmentInferenceBackend, EngineAvailability> {
        val current = synchronized(lock) { router }
        return current?.backendAvailability() ?: emptyMap()
    }

    suspend fun infer(
        backend: GarmentInferenceBackend,
        request: GarmentInferenceRequest
    ): GarmentInferenceResult {
        val current = synchronized(lock) { router }
            ?: throw IllegalStateException("محرك التجربة الواقعية لم يُهيأ في التطبيق بعد")
        return current.infer(backend, request)
    }

    override fun close() {
        synchronized(lock) {
            if (closed) return
            closed = true
            router?.close()
            router = null
        }
    }
}
