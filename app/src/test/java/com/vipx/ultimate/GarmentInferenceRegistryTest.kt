package com.vipx.ultimate

import kotlinx.coroutines.CancellationException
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
        assertTrue(registry.backendAvailability().isEmpty())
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
            registry.install(listOf(AvailabilityOnlyEngine(GarmentInferenceBackend.STABLE_DIFFUSION_XL)))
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
            backend = GarmentInferenceBackend.STABLE_DIFFUSION_XL,
            available = false
        )
        registry.install(listOf(available, unavailable))

        assertEquals(
            listOf(GarmentInferenceBackend.IDM_VTON),
            registry.availableBackends()
        )
        registry.close()
    }

    @Test
    fun licenseRestrictedEngineIsNotReportedAsAvailable() = runBlocking {
        val registry = GarmentInferenceRegistry()
        registry.install(
            listOf(
                AvailabilityOnlyEngine(
                    backend = GarmentInferenceBackend.IDM_VTON,
                    availability = EngineAvailability.LicenseRestricted(
                        component = "fashn-human-parser",
                        reason = "NVIDIA SegFormer license is restricted"
                    )
                )
            )
        )

        assertTrue(registry.availableBackends().isEmpty())
        registry.close()
    }

    @Test
    fun backendAvailabilityExposesLicenseRestrictionReason() = runBlocking {
        val registry = GarmentInferenceRegistry()
        val restricted = EngineAvailability.LicenseRestricted(
            component = "fashn-human-parser",
            reason = "NVIDIA SegFormer license is restricted"
        )
        registry.install(
            listOf(
                AvailabilityOnlyEngine(
                    backend = GarmentInferenceBackend.IDM_VTON,
                    availability = restricted
                )
            )
        )

        assertEquals(
            restricted,
            registry.backendAvailability()[GarmentInferenceBackend.IDM_VTON]
        )
        registry.close()
    }

    @Test
    fun availabilityFailureBecomesUnavailableButCancellationPropagates() = runBlocking {
        val failedRegistry = GarmentInferenceRegistry()
        failedRegistry.install(
            listOf(AvailabilityOnlyEngine(failure = IllegalStateException("model files missing")))
        )
        assertEquals(
            EngineAvailability.Unavailable("model files missing"),
            failedRegistry.backendAvailability()[GarmentInferenceBackend.IDM_VTON]
        )
        failedRegistry.close()

        val cancelledRegistry = GarmentInferenceRegistry()
        cancelledRegistry.install(
            listOf(AvailabilityOnlyEngine(failure = CancellationException("cancelled")))
        )
        assertThrows(CancellationException::class.java) {
            runBlocking { cancelledRegistry.availableBackends() }
        }
        cancelledRegistry.close()
    }

    private class AvailabilityOnlyEngine(
        override val backend: GarmentInferenceBackend = GarmentInferenceBackend.IDM_VTON,
        private val available: Boolean = true,
        private val availability: EngineAvailability? = null,
        private val failure: Exception? = null
    ) : GarmentInferenceEngine {
        var closed = false
            private set

        override suspend fun availability(): EngineAvailability {
            failure?.let { throw it }
            return availability ?: if (available) {
                EngineAvailability.Available
            } else {
                EngineAvailability.Unavailable("disabled in test")
            }
        }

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
