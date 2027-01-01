package com.vipx.ultimate

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class GarmentInferenceRegistryTest {
    @Test
    fun emptyRegistryStaysUnconfiguredAndRejectsEmptyInstallation() = runBlocking {
        val registry = GarmentInferenceRegistry()

        assertFalse(registry.isConfigured())
        assertTrue(registry.availableBackends().isEmpty())
        assertThrows(IllegalArgumentException::class.java) {
            registry.install(emptyList())
        }
        assertFalse(registry.isConfigured())
        registry.close()
    }

    @Test
    fun installationIsAcceptedOnlyOnce() {
        val registry = GarmentInferenceRegistry()
        registry.install(listOf(AvailabilityOnlyEngine()))

        assertThrows(IllegalStateException::class.java) {
            registry.install(listOf(AvailabilityOnlyEngine(GarmentInferenceBackend.IDM_VTON)))
        }
        registry.close()
    }

    @Test
    fun duplicateBackendRegistrationIsRejected() {
        val registry = GarmentInferenceRegistry()

        assertThrows(IllegalArgumentException::class.java) {
            registry.install(
                listOf(
                    AvailabilityOnlyEngine(),
                    AvailabilityOnlyEngine(available = false)
                )
            )
        }
        assertFalse(registry.isConfigured())
        registry.close()
    }

    @Test
    fun closeIsTerminalAndClosesInstalledEngines() {
        val registry = GarmentInferenceRegistry()
        val engine = AvailabilityOnlyEngine()
        registry.install(listOf(engine))

        registry.close()
        registry.close()

        assertTrue(engine.closed)
        assertFalse(registry.isConfigured())
        assertThrows(IllegalStateException::class.java) {
            registry.install(listOf(AvailabilityOnlyEngine()))
        }
    }

    @Test
    fun reportsOnlyAvailableInstalledBackends() = runBlocking {
        val registry = GarmentInferenceRegistry()
        val available = AvailabilityOnlyEngine()
        val unavailable = AvailabilityOnlyEngine(
            backend = GarmentInferenceBackend.IDM_VTON,
            available = false
        )
        registry.install(listOf(available, unavailable))

        assertEquals(
            listOf(GarmentInferenceBackend.EXISTING_3D),
            registry.availableBackends()
        )
        registry.close()
    }

    private class AvailabilityOnlyEngine(
        override val backend: GarmentInferenceBackend = GarmentInferenceBackend.EXISTING_3D,
        private val available: Boolean = true
    ) : GarmentInferenceEngine {
        var closed = false
            private set

        override suspend fun isAvailable(): Boolean = available

        override suspend fun infer(
            request: GarmentInferenceRequest
        ): GarmentInferenceResult {
            error("This lifecycle test must not execute inference")
        }

        override fun close() {
            closed = true
        }
    }
}
