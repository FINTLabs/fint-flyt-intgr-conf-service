package no.novari.flyt.catalog.valueconverting.api.exception

import org.springframework.http.HttpStatus
import org.springframework.web.server.ResponseStatusException

class ValueConversionNotFoundException(
    valueConversionId: Long,
) : ResponseStatusException(HttpStatus.NOT_FOUND, "Value conversion with id=$valueConversionId was not found")
