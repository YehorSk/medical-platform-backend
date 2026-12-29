package com.yehorsk.medicalplatformbackend.auth.service.dto.request

import com.yehorsk.medicalplatformbackend.common.i18n.RequestWithLanguage
import com.yehorsk.medicalplatformbackend.auth.database.entity.DEVICE_NAME_MAX_LENGTH
import com.yehorsk.medicalplatformbackend.auth.database.entity.UserLang
import jakarta.validation.constraints.Email
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.Size
import java.util.UUID

data class LoginRequestDto(
    @field:NotBlank(message = "{validation.email.required}")
    @field:Email(message = "{validation.email.invalid}")
    val email: String,
    @field:NotBlank(message = "{validation.password.required}")
    val password: String,
    // Set only if the user picked a language on the login screen; otherwise the saved one is kept
    override val lang: UserLang? = null,
    // Random ID made by the app on first launch; signing in again on the same device replaces its old session
    val deviceId: UUID? = null,
    // Shown to the user in their list of sessions, for example "Pixel 8"
    @field:Size(max = DEVICE_NAME_MAX_LENGTH, message = "{validation.device-name.too-long}")
    val deviceName: String? = null,
) : RequestWithLanguage
