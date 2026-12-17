package no.novari.flyt.catalog.web

import no.novari.flyt.catalog.integration.api.IntegrationController
import no.novari.flyt.catalog.integration.application.IntegrationService
import no.novari.flyt.catalog.integration.application.IntegrationUpdateValidationService
import no.novari.flyt.catalog.security.AuthorizationService
import no.novari.flyt.catalog.validation.ValidationErrorsFormattingService
import org.junit.jupiter.api.Test
import org.mockito.kotlin.any
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.doThrow
import org.mockito.kotlin.mock
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.content
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.springframework.test.web.servlet.setup.MockMvcBuilders

class GlobalExceptionHandlerMvcTest {
    private val mockMvc: MockMvc =
        MockMvcBuilders
            .standaloneSetup(
                IntegrationController(
                    mock<IntegrationService> {
                        on { findById(any(), any()) } doThrow
                            IllegalStateException("connection to jdbc:postgresql://db refused")
                    },
                    mock<IntegrationUpdateValidationService>(),
                    mock<AuthorizationService> { on { sourceApplicationAccess() } doReturn { true } },
                ),
            ).setControllerAdvice(GlobalExceptionHandler(ValidationErrorsFormattingService()))
            .build()

    @Test
    fun `malformed request body returns 400 problem detail`() {
        mockMvc
            .perform(
                post("/api/intern/integrasjoner")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{ not valid json"),
            ).andExpect(status().isBadRequest)
            .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
            .andExpect(jsonPath("$.status").value(400))
    }

    @Test
    fun `path variable type mismatch returns 400 problem detail`() {
        mockMvc
            .perform(get("/api/intern/integrasjoner/not-a-number"))
            .andExpect(status().isBadRequest)
            .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
            .andExpect(jsonPath("$.status").value(400))
    }

    @Test
    fun `invalid request body returns 400 with formatted validation errors`() {
        mockMvc
            .perform(
                post("/api/intern/integrasjoner")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("""{"sourceApplicationIntegrationId":"id","destination":"arkiv"}"""),
            ).andExpect(status().isBadRequest)
            .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
            .andExpect(jsonPath("$.detail").value("Validation error: ['sourceApplicationId must not be null']"))
    }

    @Test
    fun `unsupported content type returns 415 problem detail`() {
        mockMvc
            .perform(
                post("/api/intern/integrasjoner")
                    .contentType(MediaType.TEXT_PLAIN)
                    .content("tekst"),
            ).andExpect(status().isUnsupportedMediaType)
            .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
            .andExpect(jsonPath("$.status").value(415))
    }

    @Test
    fun `unexpected exception returns 500 without its message`() {
        mockMvc
            .perform(get("/api/intern/integrasjoner/1"))
            .andExpect(status().isInternalServerError)
            .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
            .andExpect(jsonPath("$.detail").value("An unexpected error occurred"))
    }
}
