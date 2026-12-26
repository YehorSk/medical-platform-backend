package com.yehorsk.medicalplatformbackend.common.exceptions

import com.yehorsk.medicalplatformbackend.common.i18n.localized
import com.yehorsk.medicalplatformbackend.common.i18n.resolve
import com.yehorsk.medicalplatformbackend.common.domain.domain.response.ErrorResponse
import com.yehorsk.medicalplatformbackend.common.domain.exceptions.AppException
import com.yehorsk.medicalplatformbackend.common.domain.exceptions.toResponse
import com.yehorsk.medicalplatformbackend.common.exceptions.types.AccessDeniedException
import jakarta.servlet.http.HttpServletRequest
import org.springframework.context.MessageSource
import org.springframework.context.i18n.LocaleContextHolder
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.validation.FieldError
import org.springframework.validation.ObjectError
import org.springframework.web.bind.MethodArgumentNotValidException
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.RestControllerAdvice

@RestControllerAdvice
class GlobalExceptionHandler(
    private val messageSource: MessageSource
) {

    @ExceptionHandler(MethodArgumentNotValidException::class)
    fun onValidationException(
        e: MethodArgumentNotValidException,
        request: HttpServletRequest
    ): ResponseEntity<ErrorResponse> {
        val fieldErrors = e.bindingResult.fieldErrors.map { fe ->
            ErrorResponse.FieldError(
                field = fe.field,
                message = textOf(fe)
            )
        }

        val objectErrors = e.bindingResult.globalErrors.map { oe ->
            ErrorResponse.FieldError(
                field = oe.objectName,
                message = textOf(oe)
            )
        }

        val errors = fieldErrors + objectErrors
        return ResponseEntity.status(HttpStatus.UNPROCESSABLE_ENTITY).body(
            ErrorResponse(
                status = 422,
                errorCode = "VALIDATION_ERROR",
                message = localized("error.validation-failed"),
                path = request.requestURI,
                errors = errors
            )
        )
    }

    @ExceptionHandler(AccessDeniedException::class)
    fun onAccessDenied(e: AccessDeniedException, request: HttpServletRequest) =
        e.toResponse(request)

    @ExceptionHandler(AppException::class)
    fun onAppException(e: AppException, request: HttpServletRequest) =
        e.toResponse(request)

    // Conversion errors carry an internal English text, so they get a generic one instead
    private fun textOf(error: ObjectError): String =
        error.defaultMessage
            ?.takeUnless { error is FieldError && error.isBindingFailure }
            ?: messageSource.resolve(localized("validation.invalid"), LocaleContextHolder.getLocale())
}
