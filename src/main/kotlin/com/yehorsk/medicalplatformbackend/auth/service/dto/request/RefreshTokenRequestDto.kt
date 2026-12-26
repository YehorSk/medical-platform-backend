package com.yehorsk.medicalplatformbackend.auth.service.dto.request

import com.yehorsk.medicalplatformbackend.auth.database.entity.UserLang
import com.yehorsk.medicalplatformbackend.common.i18n.RequestWithLanguage
import jakarta.validation.constraints.NotBlank

data class RefreshTokenRequestDto(
    @field:NotBlank(message = "{validation.refresh-token.required}")
    val refreshToken: String,
    override val lang: UserLang? = null,
) : RequestWithLanguage
