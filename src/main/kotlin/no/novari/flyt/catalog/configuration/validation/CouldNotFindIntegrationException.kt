package no.novari.flyt.catalog.configuration.validation

import org.springframework.http.HttpStatus
import org.springframework.web.server.ResponseStatusException

class CouldNotFindIntegrationException(
    integrationId: Long,
) : ResponseStatusException(HttpStatus.UNPROCESSABLE_CONTENT, "Could not find integration with id=$integrationId")
