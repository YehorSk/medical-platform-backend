package com.yehorsk.medicalplatformbackend.auth.service.dto.request

import com.yehorsk.medicalplatformbackend.auth.database.entity.UserLang
import com.yehorsk.medicalplatformbackend.common.i18n.RequestWithLanguage
import jakarta.validation.constraints.NotBlank

data class VerifyEmailRequest(
    @field:NotBlank(message = "{validation.verification-token.required}")
    val token: String,
    override val lang: UserLang? = null,
) : RequestWithLanguage
