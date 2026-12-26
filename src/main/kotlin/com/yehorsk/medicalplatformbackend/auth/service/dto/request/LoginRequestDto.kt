package com.yehorsk.medicalplatformbackend.auth.service.dto.request

import com.yehorsk.medicalplatformbackend.common.i18n.RequestWithLanguage
import com.yehorsk.medicalplatformbackend.auth.database.entity.UserLang
import jakarta.validation.constraints.Email
import jakarta.validation.constraints.NotBlank

data class LoginRequestDto(
    @field:NotBlank(message = "{validation.email.required}")
    @field:Email(message = "{validation.email.invalid}")
    val email: String,
    @field:NotBlank(message = "{validation.password.required}")
    val password: String,
    // Set only if the user picked a language on the login screen; otherwise the saved one is kept
    override val lang: UserLang? = null,
) : RequestWithLanguage
