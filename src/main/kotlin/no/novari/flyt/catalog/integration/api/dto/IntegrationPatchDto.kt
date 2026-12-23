package no.novari.flyt.catalog.integration.api.dto

import io.swagger.v3.oas.annotations.media.Schema
import no.novari.flyt.catalog.integration.persistence.entity.Integration

@Schema(description = "Fields that can be changed on a Flyt integration.")
data class IntegrationPatchDto(
    val destination: String? = null,
    val state: Integration.State? = null,
    @field:Schema(description = "Configuration to activate. Setting state to DEACTIVATED clears this ID.")
    val activeConfigurationId: Long? = null,
) {
    fun resolveActiveConfigurationId(currentId: Long?): Long? =
        if (state == Integration.State.DEACTIVATED) null else activeConfigurationId ?: currentId
}
