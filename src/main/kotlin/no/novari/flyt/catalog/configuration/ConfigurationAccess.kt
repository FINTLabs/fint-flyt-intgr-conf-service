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
    /** For an existing configuration: 403 unless the integration exists and the user has its source application. */
    fun checkAccessToIntegration(integrationId: Long) {
        val integration = integrationRepository.findByIdOrNull(integrationId) ?: throw unknownSourceApplication()
        checkAccessToSourceApplication(integration.sourceApplicationId)
    }

    /** For a new configuration: an unknown integration is left to validation, which gives 422. */
    fun checkAccessToNewConfiguration(integrationId: Long) {
        val integration = integrationRepository.findByIdOrNull(integrationId) ?: return
        checkAccessToSourceApplication(integration.sourceApplicationId)
    }

    private fun checkAccessToSourceApplication(sourceApplicationId: Long?) =
        authorizationService.checkIfUserHasAccessToSourceApplication(
            sourceApplicationId ?: throw unknownSourceApplication(),
        )

    private fun unknownSourceApplication() =
        ResponseStatusException(HttpStatus.FORBIDDEN, "The configuration's source application cannot be determined")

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
