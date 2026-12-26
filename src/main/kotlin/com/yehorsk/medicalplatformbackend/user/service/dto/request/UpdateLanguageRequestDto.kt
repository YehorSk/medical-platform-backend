package com.yehorsk.medicalplatformbackend.user.service.dto.request

import com.yehorsk.medicalplatformbackend.auth.database.entity.UserLang
import jakarta.validation.constraints.NotNull

data class UpdateLanguageRequestDto(
    @field:NotNull(message = "{validation.required}")
    val lang: UserLang?
)
