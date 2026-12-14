package no.novari.flyt.catalog.template.model

import jakarta.validation.Valid
import jakarta.validation.constraints.NotNull

@Suppress("JpaImmutableNotNullablePropertyInspection")
data class MappingTemplate(
    val displayName: String? = null,
    @field:NotNull
    @field:Valid
    val rootObjectTemplate: ObjectTemplate? = null,
)
