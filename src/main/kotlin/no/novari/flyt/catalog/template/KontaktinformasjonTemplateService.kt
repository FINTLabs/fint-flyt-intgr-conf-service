package no.novari.flyt.catalog.template

import no.novari.flyt.catalog.template.model.ElementConfig
import no.novari.flyt.catalog.template.model.ObjectTemplate
import no.novari.flyt.catalog.template.model.ValueTemplate
import org.springframework.stereotype.Service

@Service
class KontaktinformasjonTemplateService {
    fun createTemplate(): ObjectTemplate =
        ObjectTemplate
            .builder()
            .addTemplate(
                ElementConfig(
                    key = "epostadresse",
                    displayName = "E-post",
                    description = "E-postadresse",
                ),
                ValueTemplate(
                    type = ValueTemplate.Type.DYNAMIC_STRING,
                ),
            ).addTemplate(
                ElementConfig(
                    key = "mobiltelefonnummer",
                    displayName = "Mobiltelefonnummer",
                    description = "Mobiltelefonnummer",
                ),
                ValueTemplate(
                    type = ValueTemplate.Type.DYNAMIC_STRING,
                ),
            ).addTemplate(
                ElementConfig(
                    key = "telefonnummer",
                    displayName = "Telefonnummer",
                    description = "Telefonnummer",
                ),
                ValueTemplate(
                    type = ValueTemplate.Type.DYNAMIC_STRING,
                ),
            ).build()
}
