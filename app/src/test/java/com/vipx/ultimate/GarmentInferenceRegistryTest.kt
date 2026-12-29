package com.vipx.ultimate

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class GarmentInferenceRegistryTest {
    @Test
    fun emptyInstallationIsConfiguredButExposesNoBackend() = runBlocking {
        val registry = GarmentInferenceRegistry()

        assertFalse(registry.isConfigured())
        assertTrue(registry.availableBackends().isEmpty())

        registry.install(emptyList())

        assertTrue(registry.isConfigured())
        assertTrue(registry.availableBackends().isEmpty())
        registry.close()
    }

    @Test
    fun installationIsAcceptedOnlyOnce() {
        val registry = GarmentInferenceRegistry()
        registry.install(emptyList())

        assertThrows(IllegalStateException::class.java) {
            registry.install(emptyList())
        }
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
            registry.install(emptyList())
        }
    }

    @Test
    fun reportsOnlyAvailableInstalledBackends() = runBlocking {
        val registry = GarmentInferenceRegistry()
        val available = AvailabilityOnlyEngine(available = true)
        val unavailable = AvailabilityOnlyEngine(available = false)
        registry.install(listOf(available, unavailable))

        assertEquals(
            listOf(GarmentInferenceBackend.EXISTING_3D),
            registry.availableBackends()
        )
        registry.close()
    }

    private class AvailabilityOnlyEngine(
        private val available: Boolean = true
    ) : GarmentInferenceEngine {
        override val backend = GarmentInferenceBackend.EXISTING_3D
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
