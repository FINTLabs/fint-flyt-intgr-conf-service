package no.novari.flyt.catalog.validation

import jakarta.validation.ConstraintViolation
import org.springframework.stereotype.Service
import org.springframework.validation.BindingResult
import org.springframework.validation.FieldError
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.method.annotation.HandlerMethodValidationException

@Service
class ValidationErrorsFormattingService {
    fun <T> format(errors: Set<ConstraintViolation<T>>): String =
        format(errors.map { it.propertyPath.toString() to it.message })

    fun format(bindingResult: BindingResult): String =
        format(
            bindingResult.allErrors.map { error ->
                val fieldError = error as? FieldError
                // A binding failure's message names Java types and the rejected value.
                val message = if (fieldError?.isBindingFailure == true) "has an invalid value" else error.defaultMessage
                // An @AssertTrue property checks several fields, and its name means nothing to the client.
                val path = if (fieldError?.code == "AssertTrue") null else fieldError?.field ?: error.objectName
                path to message
            },
        )

    fun format(exception: HandlerMethodValidationException): String =
        format(
            exception.parameterValidationResults.flatMap { result ->
                val parameter = result.methodParameter
                val name =
                    parameter.getParameterAnnotation(RequestParam::class.java)?.name?.ifBlank { null }
                        ?: parameter.parameterName
                result.resolvableErrors.map { name to it.defaultMessage }
            },
        )

    private fun format(errors: List<Pair<String?, String?>>): String {
        val validationErrors =
            errors
                .map { (path, message) ->
                    val formattedPath = if (path.isNullOrBlank()) "" else "$path "
                    "'$formattedPath$message'"
                }.sorted()
                .joinToString(prefix = "[", postfix = "]")

        return "Validation error${if (errors.size > 1) "s" else ""}: $validationErrors"
    }
}
