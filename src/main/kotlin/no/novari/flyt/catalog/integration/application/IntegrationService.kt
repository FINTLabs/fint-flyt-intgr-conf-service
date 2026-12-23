package no.novari.flyt.catalog.integration.application

import no.novari.flyt.catalog.discovery.IntegrationMetadataRepository
import no.novari.flyt.catalog.integration.api.dto.IntegrationDto
import no.novari.flyt.catalog.integration.api.dto.IntegrationPatchDto
import no.novari.flyt.catalog.integration.api.dto.IntegrationPostDto
import no.novari.flyt.catalog.integration.persistence.IntegrationRepository
import no.novari.flyt.catalog.integration.persistence.entity.Integration
import no.novari.flyt.catalog.integration.web.UnprocessableEntityException
import no.novari.flyt.security.SourceApplication
import org.springframework.data.domain.Page
import org.springframework.data.domain.PageImpl
import org.springframework.data.domain.Pageable
import org.springframework.data.domain.Sort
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

        val sort = pageable.sort
        val useDisplaySort = pageable.isPaged && (sort.isUnsorted || sort.any { it.property in DISPLAY_SORT_FIELDS })
        // shortcut: display sorting loads filtered rows across persistence units, move it to SQL for larger lists.
        val queryPageable = if (useDisplaySort) Pageable.unpaged() else pageable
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
        return if (useDisplaySort) {
            pageInDisplayOrder(integrations.content, pageable)
        } else {
            integrations.map(integrationMappingService::toDto)
        }
    }

    private fun pageInDisplayOrder(
        integrations: List<Integration>,
        pageable: Pageable,
    ): Page<IntegrationDto> {
        if (integrations.isEmpty()) {
            return Page.empty(pageable)
        }

        val sort = if (pageable.sort.isSorted) pageable.sort else DEFAULT_SORT
        val integrationNames =
            if (sort.getOrderFor("integrationName") != null) {
                val sourceApplicationIds = integrations.mapNotNull(Integration::sourceApplicationId).toSet()
                integrationMetadataRepository
                    .findAllWithLatestVersionsForSourceApplications(sourceApplicationIds)
                    .associate { metadata ->
                        val integrationKey = metadata.sourceApplicationId to metadata.sourceApplicationIntegrationId
                        integrationKey to metadata.integrationDisplayName?.takeIf { it.isNotBlank() }
                    }
            } else {
                emptyMap()
            }
        val collator = Collator.getInstance(Locale.forLanguageTag("nb-NO")).apply { strength = Collator.SECONDARY }
        val order =
            sort
                .toList()
                .map { criterion ->
                    val textOrder = nullsLast<String>(if (criterion.isAscending) collator else collator.reversed())
                    val comparator: Comparator<Integration> =
                        when (criterion.property) {
                            "sourceApplicationName" -> {
                                compareBy(textOrder) { sourceApplicationNames[it.sourceApplicationId] }
                            }

                            "integrationName" -> {
                                compareBy(
                                    textOrder,
                                ) { integrationNames[it.sourceApplicationId to it.sourceApplicationIntegrationId] }
                            }

                            "sourceApplicationIntegrationId" -> {
                                compareBy(textOrder) { it.sourceApplicationIntegrationId }
                            }

                            else -> {
                                compareStoredValue(criterion)
                            }
                        }
                    comparator
                }.reduce { first, next -> first.thenComparing(next) }
        val sorted = integrations.sortedWith(order)

        val start = pageable.offset.coerceAtMost(sorted.size.toLong()).toInt()
        val end = start + minOf(pageable.pageSize, sorted.size - start)
        return PageImpl(integrationMappingService.toDtos(sorted.subList(start, end)), pageable, sorted.size.toLong())
    }

    private fun compareStoredValue(order: Sort.Order): Comparator<Integration> {
        val comparator: Comparator<Integration> =
            when (order.property) {
                "id" -> compareBy { it.id }

                "state" -> compareBy { it.state != Integration.State.ACTIVE }

                // Matches the archive system / unknown labels in the integration table.
                "destinationLabel" -> compareBy { it.destination != "fylkesrad" }

                else -> error("Unsupported integration sort field ${order.property}")
            }
        return if (order.isAscending) comparator else comparator.reversed()
    }

    fun existsById(integrationId: Long): Boolean {
        return integrationRepository.existsById(integrationId)
    }

    fun findById(integrationId: Long): IntegrationDto? {
        return integrationRepository
            .findByIdOrNull(integrationId)
            ?.let(integrationMappingService::toDto)
    }

    /** Null also without access or source application, checked before mapping (which requires a source application). */
    fun findById(
        integrationId: Long,
        hasSourceApplication: (Long) -> Boolean,
    ): IntegrationDto? =
        integrationRepository
            .findByIdOrNull(integrationId)
            ?.takeIf { it.sourceApplicationId?.let(hasSourceApplication) == true }
            ?.let(integrationMappingService::toDto)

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
        return integrationRepository
            .findByIdOrNull(integrationId)
            ?.takeIf { it.state == Integration.State.ACTIVE }
            ?.activeConfigurationId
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
        val state = integrationPatchDto.state ?: integration.state
        val activeConfigurationId = integrationPatchDto.resolveActiveConfigurationId(integration.activeConfigurationId)

        // A deactivation can clear the configuration after the controller validates the update.
        if (state == Integration.State.ACTIVE && activeConfigurationId == null) {
            throw UnprocessableEntityException("state cannot be set to ACTIVE without an active configuration")
        }

        integrationPatchDto.destination?.let { integration.destination = it }
        integration.state = state
        integration.activeConfigurationId = activeConfigurationId

        return integrationMappingService.toDto(integrationRepository.save(integration))
    }

    companion object {
        private val DISPLAY_SORT_FIELDS = setOf("sourceApplicationName", "integrationName", "destinationLabel")
        internal val INTEGRATION_SORT_FIELDS =
            DISPLAY_SORT_FIELDS + setOf("id", "state", "sourceApplicationIntegrationId")
        private val DEFAULT_SORT = Sort.by("state", "sourceApplicationName", "integrationName", "id")
        private val sourceApplicationNames = SourceApplication.entries.associate { it.id to it.displayName }
    }
}
