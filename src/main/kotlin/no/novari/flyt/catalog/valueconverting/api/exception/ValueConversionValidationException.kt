package no.novari.flyt.catalog.valueconverting.api.exception

import org.springframework.http.HttpStatus
import org.springframework.web.server.ResponseStatusException

class ValueConversionValidationException(
    message: String,
) : ResponseStatusException(HttpStatus.UNPROCESSABLE_CONTENT, message)
