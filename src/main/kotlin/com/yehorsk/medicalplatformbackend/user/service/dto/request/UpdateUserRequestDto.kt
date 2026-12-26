package com.yehorsk.medicalplatformbackend.user.service.dto.request

import com.yehorsk.medicalplatformbackend.auth.database.entity.UserLang
import jakarta.validation.constraints.NotBlank

data class UpdateUserRequestDto(
    @field:NotBlank(message = "{validation.first-name.required}")
    val firstName: String,
    @field:NotBlank(message = "{validation.last-name.required}")
    val lastName: String,
    val title: String? = null,
    val address: String? = null,
    val phone: String? = null,
    val emergencyContactName: String? = null,
    val emergencyContactPhone: String? = null,
    val lang: UserLang? = null,
)

