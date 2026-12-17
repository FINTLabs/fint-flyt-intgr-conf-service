package no.novari.flyt.catalog.web

import io.github.oshai.kotlinlogging.KotlinLogging
import no.novari.flyt.catalog.validation.ValidationErrorsFormattingService
import org.springframework.beans.TypeMismatchException
import org.springframework.data.core.PropertyReferenceException
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.http.HttpStatusCode
import org.springframework.http.ProblemDetail
import org.springframework.http.ResponseEntity
import org.springframework.http.converter.HttpMessageNotReadableException
import org.springframework.security.access.AccessDeniedException
import org.springframework.security.core.AuthenticationException
import org.springframework.web.bind.MethodArgumentNotValidException
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.RestControllerAdvice
import org.springframework.web.context.request.WebRequest
import org.springframework.web.method.annotation.HandlerMethodValidationException
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler
import tools.jackson.databind.exc.MismatchedInputException

/**
 * The service's error responses: ProblemDetail, with the status rules from FFS-2281. Global, so errors raised before a
 * controller is chosen (unknown route, wrong method, missing parameter) get the same format. Every response goes
 * through [handleExceptionInternal], which [no.novari.flyt.catalog.configuration.ApiExceptionHandler] overrides.
 */
@RestControllerAdvice
class GlobalExceptionHandler(
    private val validationErrorsFormattingService: ValidationErrorsFormattingService,
) : ResponseEntityExceptionHandler() {
    private val log = KotlinLogging.logger {}

    override fun handleMethodArgumentNotValid(
        ex: MethodArgumentNotValidException,
        headers: HttpHeaders,
        status: HttpStatusCode,
        request: WebRequest,
    ): ResponseEntity<Any>? =
        problem(ex, validationErrorsFormattingService.format(ex.bindingResult), status, request, headers)

    override fun handleHandlerMethodValidationException(
        ex: HandlerMethodValidationException,
        headers: HttpHeaders,
        status: HttpStatusCode,
        request: WebRequest,
    ): ResponseEntity<Any>? = problem(ex, validationErrorsFormattingService.format(ex), status, request, headers)

    override fun handleHttpMessageNotReadable(
        ex: HttpMessageNotReadableException,
        headers: HttpHeaders,
        status: HttpStatusCode,
        request: WebRequest,
    ): ResponseEntity<Any>? {
        val field = (ex.mostSpecificCause as? MismatchedInputException)?.path?.lastOrNull()?.propertyName
        val detail = if (field.isNullOrBlank()) "Malformed request body" else "Missing or invalid value for '$field'"
        return problem(ex, detail, status, request, headers)
    }

    override fun handleTypeMismatch(
        ex: TypeMismatchException,
        headers: HttpHeaders,
        status: HttpStatusCode,
        request: WebRequest,
    ): ResponseEntity<Any>? {
        val parameterName = (ex as? MethodArgumentTypeMismatchException)?.name ?: ex.propertyName
        return problem(ex, "Invalid value for request parameter '$parameterName'", status, request, headers)
    }

    // Thrown by Spring Data for a sort property the entity does not have.
    @ExceptionHandler(PropertyReferenceException::class)
    fun handlePropertyReference(
        exception: PropertyReferenceException,
        request: WebRequest,
    ): ResponseEntity<Any>? =
        problem(exception, "Unknown sort property '${exception.propertyName}'", HttpStatus.BAD_REQUEST, request)

    @ExceptionHandler(Exception::class)
    fun handleUnexpectedException(
        exception: Exception,
        request: WebRequest,
    ): ResponseEntity<Any>? {
        if (exception is AccessDeniedException || exception is AuthenticationException) throw exception
        log.error(exception) { "Unexpected exception" }
        return problem(exception, "An unexpected error occurred", HttpStatus.INTERNAL_SERVER_ERROR, request)
    }

    private fun problem(
        exception: Exception,
        detail: String,
        status: HttpStatusCode,
        request: WebRequest,
        headers: HttpHeaders = HttpHeaders(),
    ): ResponseEntity<Any>? =
        handleExceptionInternal(
            exception,
            ProblemDetail.forStatusAndDetail(status, detail),
            headers,
            status,
            request,
        )
}
