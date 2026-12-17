package no.novari.flyt.catalog.valueconverting.api

import no.novari.flyt.catalog.template.TestTemplateServices
import no.novari.flyt.catalog.template.model.ObjectTemplate
import no.novari.flyt.catalog.template.model.SelectableValueTemplate
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

class ValueConversionTargetTypesTest {
    private val archive = TestTemplateServices.archiveTemplateService()
    private val targets = ValueConversionTemplateController(archive).getTemplate().targetTypes

    @Test
    fun `target types cover every archive resource and codelist with their original definitions`() {
        val root = requireNotNull(archive.createTemplate().rootObjectTemplate)
        val rootResources = root.selectableValueTemplates.filterNot { it.elementConfig?.key == "type" }
        val archiveSelections = archiveSelections(root.copy(selectableValueTemplates = rootResources))

        assertThat(targets.map { it.selection }.toSet()).isEqualTo(archiveSelections.toSet())
        assertThat(targets.map { it.value }).doesNotHaveDuplicates().doesNotContain("text", "type")

        val fileFormat = targets.single { it.value == "filformat" }.selection
        assertThat(fileFormat.referenceTemplate?.urlTemplate)
            .isEqualTo("${TestTemplateServices.FINT_BASE_URL}/arkiv/kodeverk/format/{identifierType}/{identifierValue}")

        val archiveClass = targets.single { it.value == "klasse" }.selection
        val classLookup = archiveClass.selectablesSources?.single()
        assertThat(classLookup?.valueRefPerRequestParamKey)
            .containsEntry("klassifikasjonssystemLink", "klassifikasjonssystem")

        val dispositionMethod = targets.single { it.value == "avskrivningsmate" }.selection
        assertThat(dispositionMethod.selectables?.map { it.value })
            .containsExactly("BU", "BE", "TLF", "TE", "TO")
    }

    private fun archiveSelections(template: ObjectTemplate): List<SelectableValueTemplate> =
        buildList {
            template.selectableValueTemplates.forEach { add(requireNotNull(it.template)) }
            template.objectTemplates.forEach { addAll(archiveSelections(requireNotNull(it.template))) }
            template.objectCollectionTemplates.forEach {
                addAll(archiveSelections(requireNotNull(it.template?.elementTemplate)))
            }
        }
}
