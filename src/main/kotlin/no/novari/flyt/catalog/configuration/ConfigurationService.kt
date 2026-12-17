package no.novari.flyt.catalog.configuration

import no.novari.flyt.catalog.configuration.mapping.ConfigurationMappingService
import no.novari.flyt.catalog.configuration.model.configuration.dtos.ConfigurationDto
import no.novari.flyt.catalog.configuration.model.configuration.dtos.ConfigurationPatchDto
import no.novari.flyt.catalog.configuration.model.configuration.entities.Configuration
import org.springframework.data.domain.Example
import org.springframework.data.domain.Page
import org.springframework.data.domain.PageImpl
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.convert.QueryByExamplePredicateBuilder
import org.springframework.data.jpa.domain.Specification
import org.springframework.data.repository.findByIdOrNull
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Service
import org.springframework.web.server.ResponseStatusException

@Service
class ConfigurationService(
    private val configurationRepository: ConfigurationRepository,
    private val configurationMappingService: ConfigurationMappingService,
    private val objectMappingRepository: ObjectMappingRepository,
) {
    fun findById(
        configurationId: Long,
        excludeMapping: Boolean,
    ): ConfigurationDto? =
        configurationRepository.findByIdOrNull(configurationId)?.let {
            configurationMappingService.toDto(it, excludeMapping)
        }

    fun findAll(
        filter: ConfigurationFilter,
        excludeMapping: Boolean,
        pageable: Pageable,
    ): Page<ConfigurationDto> {
        val configurationExample =
            Configuration().apply {
                filter.integrationId?.let { integrationId = it }
                filter.completed?.let { completed = it }
            }

        val example = Example.of(configurationExample)
        val integrationIds = filter.integrationIds
        val configurations =
            when {
                integrationIds == null -> {
                    configurationRepository.findAll(example, pageable)
                }

                integrationIds.isEmpty() -> {
                    return PageImpl(emptyList(), pageable, 0)
                }

                else -> {
                    configurationRepository.findAll(
                        matching(example).and(integrationIdIn(integrationIds)),
                        pageable,
                    )
                }
            }
        val dtos = configurationMappingService.toDtos(configurations.content, excludeMapping)

        return PageImpl(dtos, pageable, configurations.totalElements)
    }

    fun save(configurationDto: ConfigurationDto): ConfigurationDto =
        configurationMappingService.toDto(
            configurationRepository.saveWithVersion(configurationMappingService.toEntity(configurationDto)),
            false,
        )

    fun updateById(
        configurationId: Long,
        configurationPatchDto: ConfigurationPatchDto,
    ): ConfigurationDto {
        // Deleted after the controller found it: the same 404 as for an unknown id.
        val configuration =
            configurationRepository.findByIdOrNull(configurationId)
                ?: throw ResponseStatusException(HttpStatus.NOT_FOUND)

        configurationPatchDto.integrationMetadataId?.let { configuration.integrationMetadataId = it }
        configurationPatchDto.completed?.takeIf { it }?.let { configuration.completed = it }
        configurationPatchDto.comment?.let { configuration.comment = it }
        configurationPatchDto.mapping
            ?.let(configurationMappingService::toEntity)
            ?.let(objectMappingRepository::save)
            ?.let { configuration.mapping = it }

        return configurationMappingService.toDto(
            configurationRepository.saveWithVersion(configuration),
            false,
        )
    }

    fun deleteById(configurationId: Long) = configurationRepository.deleteById(configurationId)

    // The same predicates as findAll(example), with the user's integrations added.
    private fun matching(example: Example<Configuration>) =
        Specification<Configuration> { root, _, builder ->
            QueryByExamplePredicateBuilder.getPredicate(root, builder, example)
        }

    private fun integrationIdIn(integrationIds: Set<Long>) =
        Specification<Configuration> { root, _, _ -> root.get<Long>("integrationId").`in`(integrationIds) }
}
