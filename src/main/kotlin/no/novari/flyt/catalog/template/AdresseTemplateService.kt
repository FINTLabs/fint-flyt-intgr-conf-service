package no.novari.flyt.catalog.template

import no.novari.flyt.catalog.template.model.ElementConfig
import no.novari.flyt.catalog.template.model.ObjectTemplate
import no.novari.flyt.catalog.template.model.ValueTemplate
import org.springframework.stereotype.Service

@Service
class AdresseTemplateService {
    fun createTemplate(): ObjectTemplate =
        ObjectTemplate
            .builder()
            .addCollectionTemplate(
                ElementConfig(
                    key = "adresselinje",
                    displayName = "Adresselinjer",
                    description =
                        "Adresseinformasjon. Linjer representeres hver for seg, fra øverst til nederst. \n" +
                            "Dette kan være: Gateadresse, Postboksadresse, Bolignummer, C/O adresse, Attn, Mottak på vegne av andre.",
                ),
                ValueTemplate(
                    type = ValueTemplate.Type.DYNAMIC_STRING,
                ),
            ).addTemplate(
                ElementConfig(
                    key = "postnummer",
                    displayName = "Postnummer",
                    description = "Postnummer",
                ),
                ValueTemplate(
                    type = ValueTemplate.Type.DYNAMIC_STRING,
                ),
            ).addTemplate(
                ElementConfig(
                    key = "poststed",
                    displayName = "Poststed",
                    description = "Poststed",
                ),
                ValueTemplate(
                    type = ValueTemplate.Type.DYNAMIC_STRING,
                ),
            ).build()
}
