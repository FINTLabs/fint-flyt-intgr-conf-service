package no.novari.flyt.catalog.template

import org.junit.jupiter.api.Test
import org.springframework.http.MediaType
import org.springframework.http.converter.json.JacksonJsonHttpMessageConverter
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.content
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.springframework.test.web.servlet.setup.MockMvcBuilders

class ArchiveTemplateControllerWebMvcTest {
    @Test
    fun `the config endpoint returns the archive mapping template`() {
        val controller = ArchiveTemplateController(TestTemplateServices.archiveTemplateService())
        val mockMvc =
            MockMvcBuilders
                .standaloneSetup(controller)
                .setMessageConverters(JacksonJsonHttpMessageConverter())
                .build()

        val caseType = "$.rootObjectTemplate.selectableValueTemplates[0]"

        mockMvc
            .perform(get("/api/intern/konfigurasjoner/arkiv/template"))
            .andExpect(status().isOk)
            .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
            .andExpect(jsonPath("$caseType.elementConfig.key").value("type"))
            .andExpect(jsonPath("$caseType.template.selectables[0].value").value("NEW"))
    }
}
