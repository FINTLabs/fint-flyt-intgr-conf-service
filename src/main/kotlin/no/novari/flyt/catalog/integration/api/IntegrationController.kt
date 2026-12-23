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
import no.novari.flyt.catalog.integration.web.IntegrationAlreadyExistsException
import no.novari.flyt.catalog.integration.web.NotFoundException
import no.novari.flyt.catalog.security.AuthorizationService
import no.novari.flyt.catalog.security.SourceApplicationForbiddenException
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
    @ApiResponses(
        value = [
            ApiResponse(responseCode = "200", description = "Integrations the user has access to"),
            ApiResponse(responseCode = "400", description = "Paging or sorting parameters without side"),
            ApiResponse(responseCode = "403", description = "Source application access denied for a requested filter"),
        ],
    )
    fun listIntegrations(
        @Parameter(description = "Filter by source application identifier")
        @RequestParam(required = false) sourceApplicationId: Long?,
        @Parameter(hidden = true)
        @RequestParam requestParams: Map<String, String>,
    ): Collection<IntegrationDto> {
        // Without this, a page request that lacks `side` would silently get the whole list.
        val pageParams = requestParams.keys.filter { it in PAGE_ONLY_PARAMS }
        if (pageParams.isNotEmpty()) {
            throw ResponseStatusException(
                HttpStatus.BAD_REQUEST,
                "Request parameter 'side' is required with ${pageParams.joinToString { "'$it'" }}",
            )
        }
        val sourceApplicationIds = resolveAuthorizedSourceApplicationIds(setOfNotNull(sourceApplicationId))
        return integrationService.findAllBySourceApplicationIds(sourceApplicationIds)
    }

    @GetMapping(params = ["side"])
    @Operation(summary = "List integrations with pagination", operationId = "listIntegrationsPaginated")
    @ApiResponses(
        value = [
            ApiResponse(responseCode = "200", description = "Integrations the user has access to"),
            ApiResponse(responseCode = "400", description = "Invalid paging or sorting"),
            ApiResponse(responseCode = "403", description = "Source application access denied for a requested filter"),
        ],
    )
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
            ApiResponse(responseCode = "404", description = "Integration not found or no access to it"),
        ],
    )
    fun getIntegrationById(
        @Parameter(description = "Integration identifier")
        @PathVariable integrationId: Long,
    ): IntegrationDto = findAccessibleIntegration(integrationId)

    @PostMapping
    @Operation(summary = "Create an integration")
    @ApiResponses(
        value = [
            ApiResponse(responseCode = "200", description = "Integration created"),
            ApiResponse(responseCode = "403", description = "Source application access denied"),
            ApiResponse(responseCode = "400", description = "Invalid integration"),
            ApiResponse(responseCode = "409", description = "Integration already exists"),
        ],
    )
    fun createIntegration(
        @Valid @RequestBody integrationPostDto: IntegrationPostDto,
    ): IntegrationDto {
        // Access first, so a 409 cannot tell a user without access that the integration exists.
        authorizationService.checkIfUserHasAccessToSourceApplication(
            requireNotNull(integrationPostDto.sourceApplicationId),
        )

        ensureIntegrationDoesNotAlreadyExist(integrationPostDto)

        return integrationService.save(integrationPostDto)
    }

    @PatchMapping("{integrationId}")
    @Operation(summary = "Update an integration")
    @ApiResponses(
        value = [
            ApiResponse(responseCode = "200", description = "Integration updated"),
            ApiResponse(responseCode = "404", description = "Integration not found or no access to it"),
            ApiResponse(responseCode = "400", description = "Malformed request body"),
            ApiResponse(responseCode = "422", description = "The update breaks an integration rule"),
        ],
    )
    fun updateIntegration(
        @Parameter(description = "Integration identifier")
        @PathVariable integrationId: Long,
        @RequestBody integrationPatchDto: IntegrationPatchDto,
    ): IntegrationDto {
        val existingIntegration = findAccessibleIntegration(integrationId)

        val updatedIntegration =
            existingIntegration.copy(
                destination = integrationPatchDto.destination ?: existingIntegration.destination,
                state = integrationPatchDto.state ?: existingIntegration.state,
                activeConfigurationId =
                    integrationPatchDto.resolveActiveConfigurationId(existingIntegration.activeConfigurationId),
            )

        integrationUpdateValidationService.validate(integrationId, updatedIntegration)

        return integrationService.updateById(integrationId, integrationPatchDto)
    }

    // The same 404 with and without access, so the status does not tell a user without access that the id exists.
    private fun findAccessibleIntegration(integrationId: Long): IntegrationDto =
        integrationService.findById(integrationId, authorizationService.sourceApplicationAccess())
            ?: throw NotFoundException()

    private fun resolveAuthorizedSourceApplicationIds(requestedIds: Set<Long>): Set<Long> {
        val candidateSourceApplicationIds =
            requestedIds.ifEmpty { integrationService.findDistinctSourceApplicationIds() }
        val authorizedSourceApplicationIds =
            authorizationService.getUserAuthorizedSourceApplicationIds(candidateSourceApplicationIds)

        (requestedIds - authorizedSourceApplicationIds).firstOrNull()?.let {
            throw SourceApplicationForbiddenException(it)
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
            throw IntegrationAlreadyExistsException()
        }
    }

    private companion object {
        val PAGE_ONLY_PARAMS =
            setOf("antall", "sorteringFelt", "sorteringRetning", "sort", "sourceApplicationIds", "state")
    }
}
