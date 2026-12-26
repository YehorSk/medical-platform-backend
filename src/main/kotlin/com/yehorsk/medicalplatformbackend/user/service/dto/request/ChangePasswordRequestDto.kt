package com.yehorsk.medicalplatformbackend.user.service.dto.request

import com.yehorsk.medicalplatformbackend.auth.service.validation.PasswordMatches
import com.yehorsk.medicalplatformbackend.auth.service.PasswordPolicy
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.Size

@PasswordMatches
data class ChangePasswordRequestDto(
    @field:NotBlank(message = "{validation.password.current-required}")
    val currentPassword: String,
    @field:NotBlank(message = "{validation.password.new-required}")
    @field:Size(max = PasswordPolicy.MAX_LENGTH, message = "{validation.password.too-long}")
    val password: String,
    @field:NotBlank(message = "{validation.password.confirmation-required}")
    val passwordConfirm: String,
)

