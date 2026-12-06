package com.yehorsk.medicalplatformbackend.auth.service.dto.request

import com.yehorsk.medicalplatformbackend.auth.service.validation.PasswordMatches
import jakarta.validation.constraints.Email
import com.yehorsk.medicalplatformbackend.auth.service.PasswordPolicy
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.Size

@PasswordMatches
data class ResetPasswordRequestDto(
    @field:NotBlank(message = "Email is required")
    @field:Email
    val email: String,
    @field:NotBlank(message = "Password is required")
    @field:Size(max = PasswordPolicy.MAX_LENGTH, message = "Password is too long")
    val password: String,
    @field:NotBlank(message = "Password confirmation is required")
    val passwordConfirm: String,
    @field:NotBlank(message = "Code is required")
    val code: String,
)