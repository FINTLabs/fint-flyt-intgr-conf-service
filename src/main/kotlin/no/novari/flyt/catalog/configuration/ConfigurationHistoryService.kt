package no.novari.flyt.catalog.configuration

import jakarta.persistence.EntityManager
import no.novari.flyt.audit.actor.ActorDisplayResolver
import no.novari.flyt.audit.history.EnversHistoryService
import no.novari.flyt.catalog.configuration.mapping.ConfigurationMappingService
import no.novari.flyt.catalog.configuration.model.configuration.dtos.ConfigurationSnapshot
import no.novari.flyt.catalog.configuration.model.configuration.entities.Configuration
import org.hibernate.envers.AuditReaderFactory
import org.hibernate.envers.query.AuditEntity
import org.springframework.beans.factory.annotation.Qualifier
import org.springframework.stereotype.Service

@Service
class ConfigurationHistoryService(
    @Qualifier("configurationEntityManager") private val entityManager: EntityManager,
    displayResolver: ActorDisplayResolver,
    private val configurationMappingService: ConfigurationMappingService,
) : EnversHistoryService<Configuration, Long, ConfigurationSnapshot>(
        Configuration::class.java,
        entityManager,
        displayResolver,
    ) {
    public override fun mapSnapshot(entity: Configuration) = configurationMappingService.toSnapshot(entity)

    /** The integration in the newest revision that has one, also after the configuration is deleted. */
    fun findAuditedIntegrationId(configurationId: Long): Long? =
        // A short-lived EntityManager, as in EnversHistoryService: the shared proxy is closed outside a transaction.
        entityManager.entityManagerFactory.createEntityManager().use { readerEntityManager ->
            AuditReaderFactory
                .get(readerEntityManager)
                .createQuery()
                .forRevisionsOfEntity(Configuration::class.java, true, true)
                .add(AuditEntity.id().eq(configurationId))
                .add(AuditEntity.property("integrationId").isNotNull())
                .addProjection(AuditEntity.property("integrationId"))
                .addOrder(AuditEntity.revisionNumber().desc())
                .setMaxResults(1)
                .resultList
                .firstOrNull() as Long?
        }
}
