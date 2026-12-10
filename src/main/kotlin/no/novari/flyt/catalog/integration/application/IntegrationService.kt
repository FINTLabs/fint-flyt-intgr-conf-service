package no.novari.flyt.catalog.integration.application

import no.novari.flyt.catalog.discovery.IntegrationMetadataRepository
import no.novari.flyt.catalog.integration.api.dto.IntegrationDto
import no.novari.flyt.catalog.integration.api.dto.IntegrationPatchDto
import no.novari.flyt.catalog.integration.api.dto.IntegrationPostDto
import no.novari.flyt.catalog.integration.persistence.IntegrationRepository
import no.novari.flyt.catalog.integration.persistence.entity.Integration
import no.novari.flyt.security.SourceApplication
import org.springframework.data.domain.Page
import org.springframework.data.domain.PageImpl
import org.springframework.data.domain.Pageable
import org.springframework.data.repository.findByIdOrNull
import org.springframework.stereotype.Service
import java.text.Collator
import java.util.Locale

@Service
class IntegrationService(
    private val integrationRepository: IntegrationRepository,
    private val integrationMappingService: IntegrationMappingService,
    private val integrationMetadataRepository: IntegrationMetadataRepository,
) {
    fun findDistinctSourceApplicationIds(): Set<Long> = integrationRepository.findDistinctSourceApplicationIds()

    fun findAll(): Collection<IntegrationDto> {
        return integrationMappingService.toDtos(integrationRepository.findAll())
    }

    fun findAll(pageable: Pageable): Page<IntegrationDto> {
        return integrationRepository.findAll(pageable).map(integrationMappingService::toDto)
    }

    fun findAllBySourceApplicationIds(sourceApplicationIds: Set<Long>): Collection<IntegrationDto> {
        return integrationMappingService.toDtos(
            integrationRepository.findIntegrationsBySourceApplicationIdIn(sourceApplicationIds),
        )
    }

    fun findAllBySourceApplicationIds(
        sourceApplicationIds: Set<Long>,
        pageable: Pageable,
        state: Integration.State?,
    ): Page<IntegrationDto> {
        if (sourceApplicationIds.isEmpty()) {
            return Page.empty(pageable)
        }

        val useDefaultSort = pageable.isPaged && pageable.sort.isUnsorted
        // shortcut: default sorting loads filtered rows across persistence units, move it to SQL for larger lists.
        val queryPageable = if (useDefaultSort) Pageable.unpaged() else pageable
        val integrations =
            if (state == null) {
                integrationRepository.findIntegrationsBySourceApplicationIdIn(sourceApplicationIds, queryPageable)
            } else {
                integrationRepository.findIntegrationsBySourceApplicationIdInAndState(
                    sourceApplicationIds,
                    state,
                    queryPageable,
                )
            }
        return if (useDefaultSort) {
            pageInDefaultOrder(integrations.content, pageable)
        } else {
            integrations.map(integrationMappingService::toDto)
        }
    }

    private fun pageInDefaultOrder(
        integrations: List<Integration>,
        pageable: Pageable,
    ): Page<IntegrationDto> {
        if (integrations.isEmpty()) {
            return Page.empty(pageable)
        }

        val sourceApplicationIds = integrations.mapNotNull(Integration::sourceApplicationId).toSet()
        val integrationNames =
            integrationMetadataRepository
                .findAllWithLatestVersionsForSourceApplications(sourceApplicationIds)
                .associate { metadata ->
                    val integrationKey = metadata.sourceApplicationId to metadata.sourceApplicationIntegrationId
                    integrationKey to metadata.integrationDisplayName?.takeIf { it.isNotBlank() }
                }
        val collator = Collator.getInstance(Locale.forLanguageTag("nb-NO")).apply { strength = Collator.SECONDARY }
        val nameOrder = nullsLast<String>(collator)
        val defaultOrder =
            compareBy<Integration> { it.state != Integration.State.ACTIVE }
                .thenBy(nameOrder) { sourceApplicationNames[it.sourceApplicationId] }
                .thenBy(nameOrder) { integrationNames[it.sourceApplicationId to it.sourceApplicationIntegrationId] }
                .thenBy { it.id }
        val sorted = integrations.sortedWith(defaultOrder)

        val start = pageable.offset.coerceAtMost(sorted.size.toLong()).toInt()
        val end = start + minOf(pageable.pageSize, sorted.size - start)
        return PageImpl(integrationMappingService.toDtos(sorted.subList(start, end)), pageable, sorted.size.toLong())
    }

    fun existsById(integrationId: Long): Boolean {
        return integrationRepository.existsById(integrationId)
    }

    fun findById(integrationId: Long): IntegrationDto? {
        return integrationRepository
            .findByIdOrNull(integrationId)
            ?.let(integrationMappingService::toDto)
    }

    fun findIntegrationBySourceApplicationIdAndSourceApplicationIntegrationId(
        sourceApplicationId: Long,
        sourceApplicationIntegrationId: String,
    ): IntegrationDto? {
        return integrationRepository
            .findIntegrationBySourceApplicationIdAndSourceApplicationIntegrationId(
                sourceApplicationId,
                sourceApplicationIntegrationId,
            )?.let(integrationMappingService::toDto)
    }

    fun existsIntegrationBySourceApplicationIdAndSourceApplicationIntegrationId(
        sourceApplicationId: Long,
        sourceApplicationIntegrationId: String,
    ): Boolean {
        return integrationRepository.existsIntegrationBySourceApplicationIdAndSourceApplicationIntegrationId(
            sourceApplicationId,
            sourceApplicationIntegrationId,
        )
    }

    fun findActiveConfigurationIdByIntegrationId(integrationId: Long): Long? {
        return integrationRepository.findByIdOrNull(integrationId)?.activeConfigurationId
    }

    fun save(integrationPostDto: IntegrationPostDto): IntegrationDto {
        return integrationMappingService.toDto(
            integrationRepository.save(integrationMappingService.toIntegration(integrationPostDto)),
        )
    }

    fun updateById(
        integrationId: Long,
        integrationPatchDto: IntegrationPatchDto,
    ): IntegrationDto {
        val integration = integrationRepository.getReferenceById(integrationId)

        integrationPatchDto.destination?.let { integration.destination = it }
        integrationPatchDto.state?.let { integration.state = it }
        integrationPatchDto.activeConfigurationId?.let { integration.activeConfigurationId = it }

        return integrationMappingService.toDto(integrationRepository.save(integration))
    }

    companion object {
        private val sourceApplicationNames = SourceApplication.entries.associate { it.id to it.displayName }
    }
}
