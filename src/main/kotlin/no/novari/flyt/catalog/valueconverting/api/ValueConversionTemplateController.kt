package no.novari.flyt.catalog.valueconverting.api

import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import no.novari.flyt.catalog.template.model.Selectable
import no.novari.flyt.catalog.valueconverting.api.dto.ValueConversionTemplate
import no.novari.flyt.catalog.valueconverting.api.dto.ValueConversionTemplate.ApplicationAndType
import no.novari.flyt.catalog.valueconverting.api.dto.ValueConversionTemplate.ConversionField
import no.novari.flyt.catalog.valueconverting.api.dto.ValueConversionTemplate.ConversionRows
import no.novari.flyt.catalog.valueconverting.api.dto.ValueConversionTemplate.Input
import no.novari.flyt.catalog.valueconverting.api.dto.ValueConversionTemplate.InputOverride
import no.novari.flyt.catalog.valueconverting.api.dto.ValueConversionTemplate.InputType.SEARCH_SELECT
import no.novari.flyt.catalog.valueconverting.api.dto.ValueConversionTemplate.InputType.TEXTAREA
import no.novari.flyt.catalog.valueconverting.api.dto.ValueConversionTemplate.NameField
import no.novari.flyt.catalog.valueconverting.api.dto.ValueConversionTemplate.OptionSource
import no.novari.flyt.catalog.valueconverting.api.dto.ValueConversionTemplate.OptionSourceType.AUTHORIZED_SOURCE_APPLICATIONS
import no.novari.flyt.catalog.valueconverting.api.dto.ValueConversionTemplate.SelectField
import no.novari.flyt.security.UrlPaths.INTERNAL_API
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

@RestController
@RequestMapping("$INTERNAL_API/value-convertings/template")
@Tag(name = "Value conversions", description = "Administrasjon av verdikonverteringer mellom applikasjoner.")
class ValueConversionTemplateController {
    @GetMapping
    @Operation(summary = "Hent skjemamal for verdikonverteringer")
    fun getTemplate(): ValueConversionTemplate = template

    private companion object {
        val template =
            ValueConversionTemplate(
                translationKeyPrefix = "pages.valueConverting",
                name =
                    NameField(
                        key = "displayName",
                        labelKey = "displayName",
                        required = true,
                        unique = true,
                        allowUnchangedOnEdit = true,
                    ),
                from =
                    ApplicationAndType(
                        labelKey = "from",
                        helpKey = "help.from",
                        application =
                            SelectField(
                                key = "fromApplicationId",
                                labelKey = "fromApplicationId",
                                required = true,
                                emptyOptionLabelKey = "selectOption",
                                optionSource =
                                    OptionSource(
                                        type = AUTHORIZED_SOURCE_APPLICATIONS,
                                        availableOnly = true,
                                        retainCurrentOnEdit = true,
                                        useIdWhenCurrentNotFound = true,
                                    ),
                            ),
                        type =
                            SelectField(
                                key = "fromTypeId",
                                labelKey = "fromTypeId",
                                required = true,
                                emptyOptionLabelKey = "selectOption",
                                selectables = listOf(Selectable("Mediatype", "mediatype"), Selectable("Tekst", "text")),
                            ),
                    ),
                to =
                    ApplicationAndType(
                        labelKey = "to",
                        helpKey = "help.to",
                        application =
                            SelectField(
                                key = "toApplicationId",
                                labelKey = "toApplicationId",
                                required = true,
                                selectables = listOf(Selectable("Arkivsystem", "fylkesrad")),
                            ),
                        type =
                            SelectField(
                                key = "toTypeId",
                                labelKey = "toTypeId",
                                required = true,
                                emptyOptionLabelKey = "selectOption",
                                selectables = listOf(Selectable("Filformat", "filformat"), Selectable("Tekst", "text")),
                            ),
                    ),
                conversions =
                    ConversionRows(
                        key = "convertingArray",
                        payloadKey = "convertingMap",
                        labelKey = "convertingMap",
                        helpKey = "help.convertingMap",
                        disabledHelpKey = "help.convertingMapDisabled",
                        enableRowChangesWhenAllSet =
                            listOf(
                                "fromApplicationId",
                                "fromTypeId",
                                "toApplicationId",
                                "toTypeId",
                            ),
                        minItems = 1,
                        from =
                            ConversionField(
                                key = "from",
                                labelKey = "from",
                                required = true,
                                input = Input(TEXTAREA),
                            ),
                        to =
                            ConversionField(
                                key = "to",
                                labelKey = "to",
                                required = true,
                                input = Input(SEARCH_SELECT, optionsUrl = "$INTERNAL_API/arkiv/kodeverk/format"),
                                inputOverride =
                                    InputOverride(
                                        field = "toTypeId",
                                        value = "text",
                                        input = Input(TEXTAREA),
                                    ),
                            ),
                    ),
            )
    }
}
