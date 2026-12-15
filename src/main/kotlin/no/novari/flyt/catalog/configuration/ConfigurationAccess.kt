package no.novari.flyt.catalog.configuration

import no.novari.flyt.catalog.integration.persistence.IntegrationRepository
import no.novari.flyt.catalog.security.AuthorizationService
import org.springframework.data.repository.findByIdOrNull
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Service
import org.springframework.web.server.ResponseStatusException

/**
 * A configuration belongs to the source application of its integration (FFS-2431). The check is against the stored
 * integration, so a request cannot choose which source application is checked.
 */
@Service
class ConfigurationAccess(
    private val integrationRepository: IntegrationRepository,
    private val authorizationService: AuthorizationService,
) {
    /**
     * The user's access to integrations, with the source application access fetched now (see
     * [AuthorizationService.sourceApplicationAccess]). False when the integration or its source application is unknown,
     * or the user lacks the source application.
     */
    fun integrationAccess(): (Long) -> Boolean {
        val hasSourceApplication = authorizationService.sourceApplicationAccess()
        return { integrationId ->
            integrationRepository
                .findByIdOrNull(integrationId)
                ?.sourceApplicationId
                ?.let(hasSourceApplication) == true
        }
    }

    /**
     * For an integration named in the request: the same 403 whether the integration is unknown or the user lacks
     * access, so the answer does not show whether it exists.
     */
    fun checkAccessToIntegration(integrationId: Long) {
        if (!integrationAccess()(integrationId)) {
            throw ResponseStatusException(
                HttpStatus.FORBIDDEN,
                "You do not have access to integration with id=$integrationId",
            )
        }
    }

    fun authorizedIntegrationIds(): Set<Long> {
        val sourceApplicationIds =
            authorizationService.getUserAuthorizedSourceApplicationIds(
                integrationRepository.findDistinctSourceApplicationIds(),
            )
        return if (sourceApplicationIds.isEmpty()) {
            emptySet()
        } else {
            integrationRepository.findIdsBySourceApplicationIdIn(sourceApplicationIds)
        }
    }
}
