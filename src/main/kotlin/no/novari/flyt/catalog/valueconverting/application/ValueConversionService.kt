package no.novari.flyt.catalog.valueconverting.application

import no.novari.flyt.audit.actor.ActorDisplayResolver
import no.novari.flyt.catalog.security.SourceApplicationForbiddenException
import no.novari.flyt.catalog.valueconverting.api.dto.ValueConversionRequest
import no.novari.flyt.catalog.valueconverting.api.dto.ValueConversionResponse
import no.novari.flyt.catalog.valueconverting.api.exception.ValueConversionNotFoundException
import no.novari.flyt.catalog.valueconverting.domain.ValueConversion
import no.novari.flyt.catalog.valueconverting.domain.ValueConversionMapper
import no.novari.flyt.catalog.valueconverting.infrastructure.persistence.ValueConversionRepository
import no.novari.flyt.catalog.valueconverting.infrastructure.persistence.ValueConversionSpecifications
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.data.repository.findByIdOrNull
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

@Service
class ValueConversionService(
    private val valueConversionMapper: ValueConversionMapper,
    private val valueConversionRepository: ValueConversionRepository,
    private val actorDisplayResolver: ActorDisplayResolver,
) {
    fun findDistinctSourceApplicationIds(): Set<Long> = valueConversionRepository.findDistinctSourceApplicationIds()

    fun findAllBySourceApplicationIds(
        pageable: Pageable,
        includeConversionMap: Boolean,
        authorizedSourceApplicationIds: Set<Long>,
        filter: ValueConversionFilter,
    ): Page<ValueConversionResponse> {
        val page =
            valueConversionRepository.findAll(
                ValueConversionSpecifications.matchingFilter(authorizedSourceApplicationIds, filter),
                pageable,
            )
        val createdByDisplays = actorDisplayResolver.resolveAll(page.content.map { it.createdBy })
        val lastModifiedByDisplays = actorDisplayResolver.resolveAll(page.content.map { it.lastModifiedBy })

        return page.map { valueConversion ->
            valueConversionMapper.toResponse(
                valueConversion = valueConversion,
                includeConversionMap = includeConversionMap,
                createdByDisplay = createdByDisplays[valueConversion.createdBy],
                lastModifiedByDisplay = lastModifiedByDisplays[valueConversion.lastModifiedBy],
            )
        }
    }

    /** Null also without access or source application, checked before mapping (which requires a source application). */
    fun findById(
        valueConversionId: Long,
        hasSourceApplication: (Long) -> Boolean,
    ): ValueConversionResponse? =
        valueConversionRepository
            .findByIdOrNull(valueConversionId)
            ?.takeIf { it.fromApplicationId?.let(hasSourceApplication) == true }
            ?.let(::toHydratedResponse)

    fun save(request: ValueConversionRequest): ValueConversionResponse {
        val saved = valueConversionRepository.save(valueConversionMapper.toEntity(request))
        return toHydratedResponse(saved)
    }

    @Transactional("valueConvertingTransactionManager")
    fun update(
        valueConversionId: Long,
        request: ValueConversionRequest,
        hasSourceApplication: (Long) -> Boolean,
    ): ValueConversionResponse {
        val valueConversion = findAccessibleForUpdate(valueConversionId, hasSourceApplication)
        // Checked after the row, so an unknown or inaccessible id gives 404 whatever the request moves it to.
        if (!hasSourceApplication(request.fromApplicationId)) {
            throw SourceApplicationForbiddenException(request.fromApplicationId)
        }

        valueConversionMapper.updateEntity(valueConversion, request)
        val saved = valueConversionRepository.save(valueConversion)

        return toHydratedResponse(saved)
    }

    @Transactional("valueConvertingTransactionManager")
    fun delete(
        valueConversionId: Long,
        hasSourceApplication: (Long) -> Boolean,
    ) {
        valueConversionRepository.delete(findAccessibleForUpdate(valueConversionId, hasSourceApplication))
    }

    // Locked, so the source application checked is the one the change applies to: a concurrent move cannot slip in.
    // Without access it is the same as unknown.
    private fun findAccessibleForUpdate(
        valueConversionId: Long,
        hasSourceApplication: (Long) -> Boolean,
    ): ValueConversion =
        valueConversionRepository
            .findForUpdateById(valueConversionId)
            ?.takeIf { it.fromApplicationId?.let(hasSourceApplication) == true }
            ?: throw ValueConversionNotFoundException(valueConversionId)

    private fun toHydratedResponse(valueConversion: ValueConversion) =
        valueConversionMapper.toResponse(
            valueConversion = valueConversion,
            includeConversionMap = true,
            createdByDisplay = actorDisplayResolver.resolve(valueConversion.createdBy),
            lastModifiedByDisplay = actorDisplayResolver.resolve(valueConversion.lastModifiedBy),
        )
}
