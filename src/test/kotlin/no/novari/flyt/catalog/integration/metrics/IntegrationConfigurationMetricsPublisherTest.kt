package no.novari.flyt.catalog.integration.metrics

import io.micrometer.core.instrument.simple.SimpleMeterRegistry
import no.novari.flyt.catalog.discovery.IntegrationMetadataRepository
import no.novari.flyt.catalog.discovery.model.entities.IntegrationMetadata
import no.novari.flyt.catalog.integration.persistence.IntegrationRepository
import no.novari.flyt.catalog.integration.persistence.entity.Integration
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import org.mockito.kotlin.mock
import org.mockito.kotlin.whenever

class IntegrationConfigurationMetricsPublisherTest {
    private val integrationRepository = mock<IntegrationRepository>()
    private val metadataRepository = mock<IntegrationMetadataRepository>()
    private val registry = SimpleMeterRegistry()
    private val publisher =
        IntegrationConfigurationMetricsPublisher(integrationRepository, metadataRepository, registry, "ra.no")

    @AfterEach
    fun closeRegistry() {
        registry.close()
    }

    @Test
    fun `publishes each configured integration with its own state and name`() {
        whenever(integrationRepository.findAll()).thenReturn(
            listOf(
                Integration(id = 1L, sourceApplicationId = 3L, sourceApplicationIntegrationId = "3333"),
                Integration(id = 2L, sourceApplicationId = 3L, sourceApplicationIntegrationId = "KBF"),
                Integration(
                    id = 3L,
                    sourceApplicationId = 4L,
                    sourceApplicationIntegrationId = "KBF",
                    state = Integration.State.ACTIVE,
                ),
            ),
        )
        whenever(metadataRepository.findAllWithLatestVersionsForSourceApplications(setOf(3L, 4L))).thenReturn(
            listOf(metadata("3333", "Kirkebevaringsfondet"), metadata("KBF", "Kirkebevaringsfondet")),
        )

        publisher.refreshMetrics()

        val gauges = registry.find(METRIC).gauges().associateBy { it.id.getTag("integration_id") }
        assertEquals(setOf("1", "2", "3"), gauges.keys)
        assertEquals(0.0, gauges.getValue("1").value())
        assertEquals(0.0, gauges.getValue("2").value())
        assertEquals(1.0, gauges.getValue("3").value())
        assertEquals("ra.no", gauges.getValue("1").id.getTag("org_id"))
        assertEquals("3", gauges.getValue("1").id.getTag("sourceapplication_id"))
        assertEquals("3333", gauges.getValue("1").id.getTag("sourceapplication_integration_id"))
        assertEquals("KBF", gauges.getValue("2").id.getTag("sourceapplication_integration_id"))
        assertEquals("Kirkebevaringsfondet", gauges.getValue("1").id.getTag("integration_name"))
        assertEquals("Kirkebevaringsfondet", gauges.getValue("2").id.getTag("integration_name"))
        assertEquals("KBF", gauges.getValue("3").id.getTag("integration_name"))
    }

    @Test
    fun `publishes integrations without a configuration state as not active`() {
        val integration =
            Integration(id = 1L, sourceApplicationId = 3L, sourceApplicationIntegrationId = "KBF", state = null)
        whenever(integrationRepository.findAll()).thenReturn(listOf(integration))
        whenever(metadataRepository.findAllWithLatestVersionsForSourceApplications(setOf(3L))).thenReturn(emptyList())

        publisher.refreshMetrics()

        val gauge =
            registry
                .get(METRIC)
                .tags("org_id", "ra.no", "sourceapplication_id", "3", "integration_id", "1")
                .gauge()
        assertEquals(0.0, gauge.value())
    }

    @Test
    fun `updates published values and removes stale names and integrations`() {
        val integration = Integration(id = 1L, sourceApplicationId = 3L, sourceApplicationIntegrationId = "KBF")
        whenever(integrationRepository.findAll()).thenReturn(listOf(integration))
        whenever(metadataRepository.findAllWithLatestVersionsForSourceApplications(setOf(3L))).thenReturn(emptyList())
        publisher.refreshMetrics()

        integration.state = Integration.State.ACTIVE
        publisher.refreshMetrics()
        val activeGauge = registry.get(METRIC).tag("integration_name", "KBF").gauge()
        assertEquals(1.0, activeGauge.value())

        whenever(metadataRepository.findAllWithLatestVersionsForSourceApplications(setOf(3L))).thenReturn(
            listOf(metadata("KBF", "Kirkebevaringsfondet")),
        )
        publisher.refreshMetrics()
        assertNull(registry.find(METRIC).tag("integration_name", "KBF").gauge())
        val renamedGauge = registry.get(METRIC).tag("integration_name", "Kirkebevaringsfondet").gauge()
        assertEquals(1.0, renamedGauge.value())

        whenever(integrationRepository.findAll()).thenReturn(emptyList())
        publisher.refreshMetrics()
        assertEquals(0, registry.find(METRIC).gauges().size)
    }

    private fun metadata(
        sourceApplicationIntegrationId: String,
        name: String,
    ): IntegrationMetadata =
        IntegrationMetadata(
            sourceApplicationId = 3L,
            sourceApplicationIntegrationId = sourceApplicationIntegrationId,
            integrationDisplayName = name,
        )

    companion object {
        private const val METRIC = "flyt.integration.configuration.active"
    }
}
