package no.novari.flyt.catalog.valueconverting.api.dto

import com.fasterxml.jackson.annotation.JsonInclude
import no.novari.flyt.catalog.template.model.Selectable
import no.novari.flyt.catalog.template.model.SelectableValueTemplate

data class ValueConversionTemplate(
    val translationKeyPrefix: String,
    val name: NameField,
    val from: ApplicationAndType,
    val to: ApplicationAndType,
    val conversions: ConversionRows,
    val targetTypes: List<TargetType> = emptyList(),
) {
    data class TargetType(
        val value: String,
        val displayName: String,
        val archiveFieldKey: String,
        val selection: SelectableValueTemplate,
    )

    data class NameField(
        val key: String,
        val labelKey: String,
        val required: Boolean,
        val unique: Boolean,
        val allowUnchangedOnEdit: Boolean,
    )

    data class ApplicationAndType(
        val labelKey: String,
        val helpKey: String,
        val application: SelectField,
        val type: SelectField,
    )

    @JsonInclude(JsonInclude.Include.NON_NULL)
    data class SelectField(
        val key: String,
        val labelKey: String,
        val required: Boolean,
        val emptyOptionLabelKey: String? = null,
        val selectables: List<Selectable>? = null,
        val optionSource: OptionSource? = null,
    )

    data class OptionSource(
        val type: OptionSourceType,
        val availableOnly: Boolean,
        val retainCurrentOnEdit: Boolean,
        val useIdWhenCurrentNotFound: Boolean,
    )

    enum class OptionSourceType {
        AUTHORIZED_SOURCE_APPLICATIONS,
    }

    data class ConversionRows(
        val key: String,
        val payloadKey: String,
        val labelKey: String,
        val helpKey: String,
        val disabledHelpKey: String,
        val enableRowChangesWhenAllSet: List<String>,
        val minItems: Int,
        val from: ConversionField,
        val to: ConversionField,
    )

    @JsonInclude(JsonInclude.Include.NON_NULL)
    data class ConversionField(
        val key: String,
        val labelKey: String,
        val required: Boolean,
        val input: Input,
        val inputOverride: InputOverride? = null,
    )

    @JsonInclude(JsonInclude.Include.NON_NULL)
    data class Input(
        val type: InputType,
        val optionsUrl: String? = null,
    )

    data class InputOverride(
        val field: String,
        val value: String,
        val input: Input,
    )

    enum class InputType {
        TEXTAREA,
        SEARCH_SELECT,
    }
}
