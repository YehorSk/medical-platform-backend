package com.yehorsk.medicalplatformbackend.user.service.dto.request

import com.yehorsk.medicalplatformbackend.auth.database.entity.UserLang
import com.yehorsk.medicalplatformbackend.common.validation.ProfileRules
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.Pattern
import jakarta.validation.constraints.Size

data class UpdateUserRequestDto(
    @field:NotBlank(message = "{validation.first-name.required}")
    @field:Size(max = ProfileRules.NAME_MAX, message = "{validation.text.too-long}")
    @field:Pattern(regexp = ProfileRules.NAME_PATTERN, message = "{validation.name.invalid}")
    val firstName: String,
    @field:NotBlank(message = "{validation.last-name.required}")
    @field:Size(max = ProfileRules.NAME_MAX, message = "{validation.text.too-long}")
    @field:Pattern(regexp = ProfileRules.NAME_PATTERN, message = "{validation.name.invalid}")
    val lastName: String,
    @field:Size(max = ProfileRules.TITLE_MAX, message = "{validation.text.too-long}")
    val title: String? = null,
    @field:Size(max = ProfileRules.TEXT_MAX, message = "{validation.text.too-long}")
    val address: String? = null,
    @field:Size(max = ProfileRules.PHONE_MAX, message = "{validation.text.too-long}")
    val phone: String? = null,
    @field:Size(max = ProfileRules.CONTACT_NAME_MAX, message = "{validation.text.too-long}")
    val emergencyContactName: String? = null,
    @field:Size(max = ProfileRules.PHONE_MAX, message = "{validation.text.too-long}")
    val emergencyContactPhone: String? = null,
    val lang: UserLang? = null,
)

