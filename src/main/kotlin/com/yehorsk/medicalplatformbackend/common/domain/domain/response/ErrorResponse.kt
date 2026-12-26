package com.yehorsk.medicalplatformbackend.common.domain.domain.response

import com.yehorsk.medicalplatformbackend.common.i18n.LocalizedText
import io.swagger.v3.oas.annotations.media.Schema
import java.time.Instant

data class ErrorResponse(
    val status: Int,
    val errorCode: String,
    @field:Schema(implementation = String::class)
    val message: LocalizedText,
    val timestamp: Instant = Instant.now(),
    val path: String,
    val errors: List<FieldError>? = null,
    /** Stable detail that does not depend on the language, e.g. TOO_SHORT for WEAK_PASSWORD. */
    val reason: String? = null
) {
    data class FieldError(
        val field: String,
        val message: String
    )
}
