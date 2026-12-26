package com.yehorsk.medicalplatformbackend.auth.service.dto.request

import com.yehorsk.medicalplatformbackend.auth.database.entity.UserLang
import com.yehorsk.medicalplatformbackend.common.i18n.RequestWithLanguage
import com.yehorsk.medicalplatformbackend.auth.service.validation.PasswordMatches
import jakarta.validation.constraints.Email
import com.yehorsk.medicalplatformbackend.auth.service.PasswordPolicy
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.Size

@PasswordMatches
data class ResetPasswordRequestDto(
    @field:NotBlank(message = "{validation.email.required}")
    @field:Email(message = "{validation.email.invalid}")
    val email: String,
    @field:NotBlank(message = "{validation.password.required}")
    @field:Size(max = PasswordPolicy.MAX_LENGTH, message = "{validation.password.too-long}")
    val password: String,
    @field:NotBlank(message = "{validation.password.confirmation-required}")
    val passwordConfirm: String,
    @field:NotBlank(message = "{validation.code.required}")
    val code: String,
    override val lang: UserLang? = null,
) : RequestWithLanguage
