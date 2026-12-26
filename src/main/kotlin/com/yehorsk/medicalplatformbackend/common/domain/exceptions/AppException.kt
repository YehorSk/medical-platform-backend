package com.yehorsk.medicalplatformbackend.common.domain.exceptions

import com.yehorsk.medicalplatformbackend.common.domain.domain.response.ErrorResponse
import com.yehorsk.medicalplatformbackend.common.i18n.LocalizedText
import jakarta.servlet.http.HttpServletRequest
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity

/**
 * @param text what the client sees, translated when the response is written. The exception's own message holds
 *   only the key, so arguments such as file names never reach the logs.
 * @param reason optional stable detail for clients, e.g. which password rule failed
 */
open class AppException(
    val errorCode: String,
    val httpStatus: HttpStatus,
    val text: LocalizedText,
    val reason: String? = null
) : RuntimeException(text.key)

fun AppException.toResponse(request: HttpServletRequest) =
    ResponseEntity
        .status(httpStatus)
        .body(
            ErrorResponse(
                status = httpStatus.value(),
                errorCode = errorCode,
                message = text,
                path = request.requestURI,
                reason = reason
            )
        )
