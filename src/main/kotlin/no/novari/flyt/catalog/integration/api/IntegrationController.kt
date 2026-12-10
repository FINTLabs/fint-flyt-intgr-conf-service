package no.novari.flyt.catalog.integration.api

import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.Parameter
import io.swagger.v3.oas.annotations.responses.ApiResponse
import io.swagger.v3.oas.annotations.responses.ApiResponses
import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.validation.Valid
import jakarta.validation.constraints.Min
import no.novari.flyt.catalog.integration.api.dto.IntegrationDto
import no.novari.flyt.catalog.integration.api.dto.IntegrationPageResponse
import no.novari.flyt.catalog.integration.api.dto.IntegrationPatchDto
import no.novari.flyt.catalog.integration.api.dto.IntegrationPostDto
import no.novari.flyt.catalog.integration.application.IntegrationService
import no.novari.flyt.catalog.integration.application.IntegrationService.Companion.INTEGRATION_SORT_FIELDS
import no.novari.flyt.catalog.integration.application.IntegrationUpdateValidationService
import no.novari.flyt.catalog.integration.persistence.entity.Integration
import no.novari.flyt.catalog.integration.web.ConflictException
import no.novari.flyt.catalog.integration.web.ForbiddenWithoutBodyException
import no.novari.flyt.catalog.integration.web.NotFoundException
import no.novari.flyt.catalog.security.AuthorizationService
import no.novari.flyt.security.UrlPaths.INTERNAL_API
import org.springframework.data.domain.PageRequest
import org.springframework.data.domain.Sort
import org.springframework.http.HttpStatus
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PatchMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.server.ResponseStatusException

@RestController
@RequestMapping("$INTERNAL_API/integrasjoner")
@Tag(name = "Integrations", description = "Management of Flyt integration definitions.")
class IntegrationController(
    private val integrationService: IntegrationService,
    private val integrationUpdateValidationService: IntegrationUpdateValidationService,
    private val authorizationService: AuthorizationService,
) {
    @GetMapping
    @Operation(summary = "List integrations", operationId = "listIntegrations")
    fun listIntegrations(
        @Parameter(description = "Filter by source application identifier")
        @RequestParam(required = false) sourceApplicationId: Long?,
    ): Collection<IntegrationDto> {
        val sourceApplicationIds = resolveAuthorizedSourceApplicationIds(setOfNotNull(sourceApplicationId))
        return integrationService.findAllBySourceApplicationIds(sourceApplicationIds)
    }

    @GetMapping(params = ["side"])
    @Operation(summary = "List integrations with pagination", operationId = "listIntegrationsPaginated")
    fun listIntegrationsPaginated(
        @Parameter(description = "Zero-based page number")
        @RequestParam(name = "side")
        @Min(0)
        page: Int,
        @Parameter(description = "Number of integrations per page")
        @RequestParam(name = "antall", defaultValue = "50")
        @Min(1)
        size: Int,
        @Parameter(description = "Sort property. Defaults to status, source application and integration name.")
        @RequestParam(name = "sorteringFelt", required = false) sortProperty: String?,
        @Parameter(description = "Direction for the requested sort property")
        @RequestParam(name = "sorteringRetning", defaultValue = "ASC") sortDirection: Sort.Direction,
        @Parameter(description = "Filter by source application identifier")
        @RequestParam(required = false) sourceApplicationId: Long?,
        @Parameter(description = "Filter by any of these source application identifiers")
        @RequestParam(required = false) sourceApplicationIds: Set<Long>? = null,
        @Parameter(description = "Filter by integration state. Omit to include both states.")
        @RequestParam(required = false) state: Integration.State? = null,
        @Parameter(description = "Repeatable field:direction criteria in priority order.")
        @RequestParam(name = "sort", required = false) criteria: List<String>? = null,
    ): IntegrationPageResponse {
        val authorizedIds =
            resolveAuthorizedSourceApplicationIds(sourceApplicationIds.orEmpty() + setOfNotNull(sourceApplicationId))
        val sort =
            parseSort(criteria)
                ?: sortProperty?.takeIf { it.isNotBlank() }?.let { property ->
                    val requestedSort = Sort.by(sortDirection, property)
                    if (property == "id") requestedSort else requestedSort.and(Sort.by("id"))
                } ?: Sort.unsorted()
        val pageRequest = PageRequest.of(page, size, sort)
        val integrations = integrationService.findAllBySourceApplicationIds(authorizedIds, pageRequest, state)
        return IntegrationPageResponse(
            content = integrations.content,
            totalElements = integrations.totalElements,
            totalPages = integrations.totalPages,
        )
    }

    private fun parseSort(criteria: List<String>?): Sort? {
        if (criteria.isNullOrEmpty()) return null

        val orders =
            criteria.map { criterion ->
                val field = criterion.substringBefore(':')
                val direction = Sort.Direction.fromOptionalString(criterion.substringAfter(':', "")).orElse(null)
                if (field !in INTEGRATION_SORT_FIELDS || direction == null) {
                    throw ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid sort criterion")
                }
                Sort.Order(direction, field)
            }
        if (orders.distinctBy { it.property }.size != orders.size) {
            throw ResponseStatusException(HttpStatus.BAD_REQUEST, "Sort fields must be unique")
        }
        return Sort.by(if (orders.any { it.property == "id" }) orders else orders + Sort.Order.asc("id"))
    }

    @GetMapping("{integrationId}")
    @Operation(summary = "Get an integration")
    @ApiResponses(
        value = [
            ApiResponse(responseCode = "200", description = "Integration found"),
            ApiResponse(responseCode = "403", description = "Source application access denied"),
            ApiResponse(responseCode = "404", description = "Integration not found"),
        ],
    )
    fun getIntegrationById(
        @Parameter(description = "Integration identifier")
        @PathVariable integrationId: Long,
    ): IntegrationDto {
        val integration =
            integrationService.findById(integrationId)
                ?: throw NotFoundException()

        authorizationService.checkIfUserHasAccessToSourceApplication(integration.sourceApplicationId)

        return integration
    }

    @PostMapping
    @Operation(summary = "Create an integration")
    @ApiResponses(
        value = [
            ApiResponse(responseCode = "200", description = "Integration created"),
            ApiResponse(responseCode = "403", description = "Source application access denied"),
            ApiResponse(responseCode = "409", description = "Integration already exists"),
            ApiResponse(responseCode = "422", description = "Invalid integration"),
        ],
    )
    fun createIntegration(
        @Valid @RequestBody integrationPostDto: IntegrationPostDto,
    ): IntegrationDto {
        ensureIntegrationDoesNotAlreadyExist(integrationPostDto)

        authorizationService.checkIfUserHasAccessToSourceApplication(
            requireNotNull(integrationPostDto.sourceApplicationId),
        )

        return integrationService.save(integrationPostDto)
    }

    @PatchMapping("{integrationId}")
    @Operation(summary = "Update an integration")
    @ApiResponses(
        value = [
            ApiResponse(responseCode = "200", description = "Integration updated"),
            ApiResponse(responseCode = "403", description = "Source application access denied"),
            ApiResponse(responseCode = "404", description = "Integration not found"),
            ApiResponse(responseCode = "422", description = "Invalid integration"),
        ],
    )
    fun updateIntegration(
        @Parameter(description = "Integration identifier")
        @PathVariable integrationId: Long,
        @RequestBody integrationPatchDto: IntegrationPatchDto,
    ): IntegrationDto {
        val existingIntegration =
            integrationService.findById(integrationId)
                ?: throw NotFoundException()

        authorizationService.checkIfUserHasAccessToSourceApplication(existingIntegration.sourceApplicationId)

        val updatedIntegration =
            existingIntegration.copy(
                destination = integrationPatchDto.destination ?: existingIntegration.destination,
                state = integrationPatchDto.state ?: existingIntegration.state,
                activeConfigurationId =
                    integrationPatchDto.activeConfigurationId ?: existingIntegration.activeConfigurationId,
            )

        integrationUpdateValidationService.validate(integrationId, updatedIntegration)

        return integrationService.updateById(integrationId, integrationPatchDto)
    }

    private fun resolveAuthorizedSourceApplicationIds(requestedIds: Set<Long>): Set<Long> {
        val candidateSourceApplicationIds =
            requestedIds.ifEmpty { integrationService.findDistinctSourceApplicationIds() }
        val authorizedSourceApplicationIds =
            authorizationService.getUserAuthorizedSourceApplicationIds(candidateSourceApplicationIds)

        if (!authorizedSourceApplicationIds.containsAll(requestedIds)) {
            throw ForbiddenWithoutBodyException()
        }

        return authorizedSourceApplicationIds
    }

    private fun ensureIntegrationDoesNotAlreadyExist(integrationPostDto: IntegrationPostDto) {
        if (
            integrationService.existsIntegrationBySourceApplicationIdAndSourceApplicationIntegrationId(
                requireNotNull(integrationPostDto.sourceApplicationId),
                requireNotNull(integrationPostDto.sourceApplicationIntegrationId),
            )
        ) {
            throw ConflictException()
        }
    }
}
