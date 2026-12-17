package no.novari.flyt.catalog.configuration

import no.novari.flyt.catalog.validation.ValidationErrorsFormattingService
import no.novari.flyt.catalog.web.GlobalExceptionHandler
import org.springframework.core.Ordered
import org.springframework.core.annotation.Order
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.http.HttpStatusCode
import org.springframework.http.ProblemDetail
import org.springframework.http.ResponseEntity
import org.springframework.web.ErrorResponse
import org.springframework.web.bind.annotation.RestControllerAdvice
import org.springframework.web.context.request.ServletWebRequest
import org.springframework.web.context.request.WebRequest
import java.time.Instant

/**
 * The same statuses as [GlobalExceptionHandler], but configuration keeps its [ApiErrorResponse] body until it switches
 * to ProblemDetail (FFS-2485). Ordered first, so it wins over the global advice for these controllers.
 */
@RestControllerAdvice(
    assignableTypes = [
        ConfigurationController::class,
        ConfigurationHistoryController::class,
        ConfigurationInternalClientController::class,
    ],
)
@Order(Ordered.HIGHEST_PRECEDENCE)
class ApiExceptionHandler(
    validationErrorsFormattingService: ValidationErrorsFormattingService,
) : GlobalExceptionHandler(validationErrorsFormattingService) {
    override fun handleExceptionInternal(
        ex: Exception,
        body: Any?,
        headers: HttpHeaders,
        statusCode: HttpStatusCode,
        request: WebRequest,
    ): ResponseEntity<Any>? {
        val detail = ((body as? ProblemDetail) ?: (ex as? ErrorResponse)?.body)?.detail
        val error = HttpStatus.valueOf(statusCode.value()).reasonPhrase
        return super.handleExceptionInternal(
            ex,
            ApiErrorResponse(
                status = statusCode.value(),
                error = error,
                message = detail ?: error,
                path = requestUri(request),
                timestamp = Instant.now(),
            ),
            headers,
            statusCode,
            request,
        )
    }

    private fun requestUri(request: WebRequest): String =
        (request as? ServletWebRequest)?.request?.requestURI
            ?: request.getDescription(false).removePrefix("uri=")
}

data class ApiErrorResponse(
    val status: Int,
    val error: String,
    val message: String,
    val path: String,
    val timestamp: Instant,
)
