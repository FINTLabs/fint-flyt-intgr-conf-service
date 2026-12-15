package no.novari.flyt.catalog.integration.web

import org.springframework.http.HttpStatus
import org.springframework.web.server.ResponseStatusException

class IntegrationAlreadyExistsException : ResponseStatusException(HttpStatus.CONFLICT, "Integration already exists")
