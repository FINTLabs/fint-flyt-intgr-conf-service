package no.novari.flyt.catalog.configuration.validation

import org.springframework.http.HttpStatus
import org.springframework.web.server.ResponseStatusException

class CouldNotFindMetadataException(
    metadataId: Long,
) : ResponseStatusException(HttpStatus.UNPROCESSABLE_CONTENT, "Could not find metadata with id=$metadataId")
