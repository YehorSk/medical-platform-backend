package com.yehorsk.medicalplatformbackend.auth.service.dto.request

import com.yehorsk.medicalplatformbackend.auth.database.entity.UserLang
import com.yehorsk.medicalplatformbackend.common.i18n.RequestWithLanguage
import jakarta.validation.constraints.Email
import jakarta.validation.constraints.NotBlank

data class VerifyResetTokenRequestDto(
    @field:NotBlank(message = "{validation.email.required}")
    @field:Email(message = "{validation.email.invalid}")
    val email: String,
    @field:NotBlank(message = "{validation.code.required}")
    val code: String,
    override val lang: UserLang? = null,
) : RequestWithLanguage
