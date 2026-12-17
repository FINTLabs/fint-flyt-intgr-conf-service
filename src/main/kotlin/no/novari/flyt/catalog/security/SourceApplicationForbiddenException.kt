package no.novari.flyt.catalog.security

import org.springframework.http.HttpStatus
import org.springframework.web.server.ResponseStatusException

class SourceApplicationForbiddenException(
    sourceApplicationId: Long,
) : ResponseStatusException(
        HttpStatus.FORBIDDEN,
        "You do not have permission to access or modify data that is related to source application " +
            "with id=$sourceApplicationId",
    )
