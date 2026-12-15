package no.novari.flyt.catalog.security

import no.novari.flyt.security.FlytAccess
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Service
import org.springframework.web.server.ResponseStatusException

/**
 * The user's access to source applications, through [FlytAccess] (one call to authorization-service per request). The
 * 403 message is the one fint-flyt-web-resource-server gave, which the contract fixtures pin down.
 */
@Service
class AuthorizationService(
    private val flytAccess: FlytAccess,
) {
    fun hasAccessToSourceApplication(sourceApplicationId: Long): Boolean =
        flytAccess.hasSourceApplication(sourceApplicationId)

    fun checkIfUserHasAccessToSourceApplication(sourceApplicationId: Long) {
        if (!hasAccessToSourceApplication(sourceApplicationId)) {
            throw ResponseStatusException(
                HttpStatus.FORBIDDEN,
                "You do not have permission to access or modify data that is related to source application " +
                    "with id=$sourceApplicationId",
            )
        }
    }

    // Nothing to filter needs no call to authorization-service, so an empty list does not fail when it is down.
    fun getUserAuthorizedSourceApplicationIds(sourceApplicationIds: Set<Long>): Set<Long> =
        if (sourceApplicationIds.isEmpty()) {
            emptySet()
        } else {
            (sourceApplicationIds intersect flytAccess.sourceApplicationIds()).toSortedSet()
        }
}
