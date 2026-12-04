package no.novari.flyt.catalog.integration.metrics

import io.github.oshai.kotlinlogging.KotlinLogging
import io.micrometer.core.instrument.MeterRegistry
import io.micrometer.core.instrument.MultiGauge
import io.micrometer.core.instrument.Tags
import no.novari.flyt.catalog.discovery.IntegrationMetadataRepository
import no.novari.flyt.catalog.integration.persistence.IntegrationRepository
import no.novari.flyt.catalog.integration.persistence.entity.Integration
import org.springframework.beans.factory.annotation.Value
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component
import java.util.concurrent.TimeUnit

@Component
class IntegrationConfigurationMetricsPublisher(
    private val integrationRepository: IntegrationRepository,
    private val integrationMetadataRepository: IntegrationMetadataRepository,
    meterRegistry: MeterRegistry,
    @Value("\${fint.org-id:\${novari.kafka.topic.org-id:\${novari.kafka.topic.orgId:unknown}}}")
    private val orgId: String,
) {
    private val activeGauge =
        MultiGauge
            .builder("flyt.integration.configuration.active")
            .description("Integration configuration state (1 = active, 0 = not active).")
            .register(meterRegistry)

    @Scheduled(fixedDelay = 1, timeUnit = TimeUnit.HOURS)
    fun refreshMetrics() {
        val integrations = integrationRepository.findAll()
        val sourceApplicationIds = integrations.mapNotNull(Integration::sourceApplicationId).toSet()
        val displayNames =
            if (sourceApplicationIds.isEmpty()) {
                emptyMap()
            } else {
                integrationMetadataRepository
                    .findAllWithLatestVersionsForSourceApplications(sourceApplicationIds)
                    .associate { metadata ->
                        val key = metadata.sourceApplicationId to metadata.sourceApplicationIntegrationId
                        key to metadata.integrationDisplayName
                    }
            }

        val rows =
            integrations.mapNotNull { integration ->
                val id = integration.id ?: return@mapNotNull null
                val sourceApplicationId = integration.sourceApplicationId ?: return@mapNotNull null
                val state = integration.state
                if (state == null) {
                    logger.warn { "Integration $id has no configuration state and is reported as not active" }
                }
                val sourceApplicationIntegrationId = integration.sourceApplicationIntegrationId.orEmpty()
                val displayName =
                    displayNames[sourceApplicationId to sourceApplicationIntegrationId]?.takeIf { it.isNotBlank() }
                        ?: sourceApplicationIntegrationId.ifBlank { id.toString() }

                MultiGauge.Row.of(
                    Tags.of(
                        "org_id",
                        orgId,
                        "sourceapplication_id",
                        sourceApplicationId.toString(),
                        "integration_id",
                        id.toString(),
                        "sourceapplication_integration_id",
                        sourceApplicationIntegrationId,
                        "integration_name",
                        displayName,
                    ),
                    if (state == Integration.State.ACTIVE) 1 else 0,
                )
            }

        if (rows.size != integrations.size) {
            val skippedCount = integrations.size - rows.size
            logger.warn { "Skipped $skippedCount integrations with missing IDs" }
        }
        activeGauge.register(rows, true)
    }

    companion object {
        private val logger = KotlinLogging.logger {}
    }
}
