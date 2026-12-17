package no.novari.flyt.catalog.valueconverting.api.exception

import org.springframework.http.HttpStatus
import org.springframework.web.server.ResponseStatusException

class InvalidRequestParameterException(
    message: String,
) : ResponseStatusException(HttpStatus.BAD_REQUEST, message)
