package com.yehorsk.medicalplatformbackend.user.service.dto.request

import com.yehorsk.medicalplatformbackend.auth.service.validation.PasswordMatches
import com.yehorsk.medicalplatformbackend.auth.service.PasswordPolicy
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.Size

@PasswordMatches
data class ChangePasswordRequestDto(
    @field:NotBlank(message = "Current password is required")
    val currentPassword: String,
    @field:NotBlank(message = "New password is required")
    @field:Size(max = PasswordPolicy.MAX_LENGTH, message = "Password is too long")
    val password: String,
    @field:NotBlank(message = "Password confirmation is required")
    val passwordConfirm: String,
)

