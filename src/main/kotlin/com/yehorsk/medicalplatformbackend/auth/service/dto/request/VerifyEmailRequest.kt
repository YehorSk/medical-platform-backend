package com.yehorsk.medicalplatformbackend.auth.service.dto.request

import jakarta.validation.constraints.NotBlank

data class VerifyEmailRequest(
    @field:NotBlank(message = "{validation.verification-token.required}")
    val token: String
)