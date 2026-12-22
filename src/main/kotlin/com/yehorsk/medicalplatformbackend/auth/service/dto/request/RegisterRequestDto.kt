package com.yehorsk.medicalplatformbackend.auth.service.dto.request

import com.yehorsk.medicalplatformbackend.auth.service.validation.PasswordMatches
import com.yehorsk.medicalplatformbackend.auth.service.validation.RoleMatches
import jakarta.validation.constraints.AssertTrue
import jakarta.validation.constraints.Email
import com.yehorsk.medicalplatformbackend.auth.service.PasswordPolicy
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.Size
import jakarta.validation.constraints.NotNull

@PasswordMatches
@RoleMatches
data class RegisterRequestDto(
    @field:NotBlank(message = "Email is required")
    @field:Email
    val email: String,
    @field:NotBlank(message = "Password is required")
    @field:Size(max = PasswordPolicy.MAX_LENGTH, message = "Password is too long")
    val password: String,
    @field:NotBlank(message = "Password confirmation is required")
    val passwordConfirm: String,
    @field:NotBlank(message = "First name is required")
    val firstName: String,
    @field:NotBlank(message = "Last name is required")
    val lastName: String,
    @field:NotBlank(message = "Phone is required")
    val phone: String,
    @field:NotNull(message = "Role is required")
    var role: String,
    val licenseNumber: String? = null,
    @field:AssertTrue(message = "Terms of Use must be accepted")
    val termsAccepted: Boolean = false
)
