package no.novari.flyt.catalog.validation

import jakarta.validation.ConstraintViolation
import org.springframework.stereotype.Service
import org.springframework.validation.BindingResult
import org.springframework.validation.FieldError
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.method.annotation.HandlerMethodValidationException

/** One validation error: [field] is the path to the invalid value, or null when the rule has no single field. */
data class ValidationError(
    val field: String?,
    val message: String?,
) {
    // A function, not a property, so it is not serialized next to field and message.
    fun text(): String = if (field == null) "$message" else "$field $message"
}

@Service
class ValidationErrorsFormattingService {
    /** The violations sorted like [format] lists them. */
    fun <T> errors(violations: Set<ConstraintViolation<T>>): List<ValidationError> =
        violations.map { validationError(it.propertyPath.toString(), it.message) }.sortedBy { it.text() }

    fun <T> format(errors: Set<ConstraintViolation<T>>): String = format(errors(errors))

    fun format(bindingResult: BindingResult): String =
        format(
            bindingResult.allErrors.map { error ->
                val fieldError = error as? FieldError
                // A binding failure's message names Java types and the rejected value.
                val message = if (fieldError?.isBindingFailure == true) "has an invalid value" else error.defaultMessage
                // An @AssertTrue property checks several fields, and its name means nothing to the client.
                val path = if (fieldError?.code == "AssertTrue") null else fieldError?.field ?: error.objectName
                validationError(path, message)
            },
        )

    fun format(exception: HandlerMethodValidationException): String =
        format(
            exception.parameterValidationResults.flatMap { result ->
                val parameter = result.methodParameter
                val name =
                    parameter.getParameterAnnotation(RequestParam::class.java)?.name?.ifBlank { null }
                        ?: parameter.parameterName
                result.resolvableErrors.map { validationError(name, it.defaultMessage) }
            },
        )

    fun format(errors: List<ValidationError>): String {
        val validationErrors =
            errors
                .sortedBy { it.text() }
                .joinToString(prefix = "[", postfix = "]") { "'${it.text()}'" }
        return "Validation error${if (errors.size > 1) "s" else ""}: $validationErrors"
    }

    private fun validationError(
        path: String?,
        message: String?,
    ) = ValidationError(path?.ifBlank { null }, message)
}
