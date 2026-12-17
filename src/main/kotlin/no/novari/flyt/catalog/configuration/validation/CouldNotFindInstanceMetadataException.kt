package no.novari.flyt.catalog.configuration.validation

import org.springframework.http.HttpStatus
import org.springframework.web.server.ResponseStatusException

class CouldNotFindInstanceMetadataException(
    metadataId: Long,
) : ResponseStatusException(
        HttpStatus.UNPROCESSABLE_CONTENT,
        "Could not find instance metadata for metadataId=$metadataId",
    )
