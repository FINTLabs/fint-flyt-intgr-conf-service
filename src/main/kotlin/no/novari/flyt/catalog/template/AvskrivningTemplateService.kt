package no.novari.flyt.catalog.template

import no.novari.flyt.catalog.template.model.ElementConfig
import no.novari.flyt.catalog.template.model.ObjectTemplate
import no.novari.flyt.catalog.template.model.Selectable
import no.novari.flyt.catalog.template.model.SelectableValueTemplate
import no.novari.flyt.catalog.template.model.ValueTemplate
import org.springframework.stereotype.Service

@Service
class AvskrivningTemplateService {
    fun createTemplate(): ObjectTemplate =
        ObjectTemplate
            .builder()
            .addTemplate(
                ElementConfig(
                    key = "avskrivningsdato",
                    displayName = "Avskrivningsdato",
                    description =
                        "Dato og klokkeslett for avskrivning. Bruk ISO 8601 med sekunder og tidssone " +
                            "(Z eller +/-hh:mm), for eksempel 2026-08-24T09:12:48Z eller " +
                            "2026-08-24T11:12:48.123+02:00. Datoen sendes til arkivet i UTC på formatet " +
                            "YYYY-MM-DDThh:mm:ssZ. Millisekunder utelates. Hvis feltet er tomt og " +
                            "avskrivningsmåte er fylt ut, brukes dagens dato og klokkeslett ved utsending til arkivet.",
                ),
                ValueTemplate(
                    type = ValueTemplate.Type.DYNAMIC_STRING,
                ),
            ).addTemplate(
                ElementConfig(
                    key = "avskrivningsmate",
                    displayName = "Avskrivningsmåte",
                    description =
                        "Hvordan journalposten avskrives. Kun aktuelt når journalposttype er I (Inngående brev).",
                ),
                SelectableValueTemplate(
                    type = SelectableValueTemplate.Type.DYNAMIC_STRING_OR_SEARCH_SELECT,
                    selectables =
                        listOf(
                            Selectable(displayName = "[BU] Besvart med brev", value = "BU"),
                            Selectable(displayName = "[BE] Besvart med e-post", value = "BE"),
                            Selectable(displayName = "[TLF] Besvart på telefon", value = "TLF"),
                            Selectable(displayName = "[TE] Tatt til etterretning", value = "TE"),
                            Selectable(displayName = "[TO] Tatt til orientering", value = "TO"),
                        ),
                ),
            ).build()
}
