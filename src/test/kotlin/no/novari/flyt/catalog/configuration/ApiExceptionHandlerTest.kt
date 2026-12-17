package no.novari.flyt.catalog.configuration

import no.novari.flyt.catalog.configuration.validation.CouldNotFindMetadataException
import no.novari.flyt.catalog.validation.ValidationErrorsFormattingService
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.http.HttpMethod
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.mock.web.MockHttpServletRequest
import org.springframework.mock.web.MockHttpServletResponse
import org.springframework.web.context.request.ServletWebRequest
import org.springframework.web.server.ResponseStatusException
import org.springframework.web.servlet.resource.NoResourceFoundException

class ApiExceptionHandlerTest {
    private val exceptionHandler = ApiExceptionHandler(ValidationErrorsFormattingService())
    private val path = "/ofk-no/api/intern/konfigurasjoner/210"
    private val request = ServletWebRequest(MockHttpServletRequest("PATCH", path), MockHttpServletResponse())

    @Test
    fun `keeps the validation message verbatim in the error response`() {
        val message =
            "Validation error: ['mapping.valueMappingPerKey contains references to instance values that are not " +
                "defined in the metadata: ['skjema.Logic.Kommune_til_tittel1']']"

        val response =
            exceptionHandler.handleException(
                ResponseStatusException(HttpStatus.UNPROCESSABLE_CONTENT, message),
                request,
            )

        assertBody(response, 422, "Unprocessable Content", message)
    }

    @Test
    fun `keeps the message when a metadata lookup fails`() {
        val response = exceptionHandler.handleException(CouldNotFindMetadataException(98L), request)

        assertBody(response, 422, "Unprocessable Content", "Could not find metadata with id=98")
    }

    @Test
    fun `gives 500 without the message for an exception it does not own`() {
        val response =
            exceptionHandler.handleUnexpectedException(
                IllegalArgumentException("connection to jdbc:postgresql://db:5432 refused for user fintlabs"),
                request,
            )

        assertBody(response, 500, "Internal Server Error", "An unexpected error occurred")
    }

    @Test
    fun `keeps the framework status for spring mvc exceptions`() {
        val response =
            exceptionHandler.handleException(
                NoResourceFoundException(HttpMethod.GET, "/ofk-no/api/intern/ukjent", "api/intern/ukjent"),
                request,
            )

        assertBody(
            response,
            404,
            "Not Found",
            "No static resource api/intern/ukjent.",
        )
    }

    private fun assertBody(
        response: ResponseEntity<Any>?,
        status: Int,
        error: String,
        message: String,
    ) {
        assertThat(response?.statusCode?.value()).isEqualTo(status)
        val body = response?.body as ApiErrorResponse
        assertThat(body.status).isEqualTo(status)
        assertThat(body.error).isEqualTo(error)
        assertThat(body.message).isEqualTo(message)
        assertThat(body.path).isEqualTo(path)
    }
}
