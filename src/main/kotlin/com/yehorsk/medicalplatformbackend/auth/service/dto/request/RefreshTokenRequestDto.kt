package com.yehorsk.medicalplatformbackend.auth.service.dto.request

import jakarta.validation.constraints.NotBlank

data class RefreshTokenRequestDto(
    @field:NotBlank(message = "{validation.refresh-token.required}")
    val refreshToken: String,
)
