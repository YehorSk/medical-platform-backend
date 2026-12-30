package com.yehorsk.medicalplatformbackend.auth.service.dto.request

import com.yehorsk.medicalplatformbackend.common.i18n.RequestWithLanguage
import com.yehorsk.medicalplatformbackend.auth.database.entity.UserLang
import com.yehorsk.medicalplatformbackend.auth.service.validation.GenderRequiredForPatient
import com.yehorsk.medicalplatformbackend.auth.service.validation.PasswordMatches
import com.yehorsk.medicalplatformbackend.auth.service.validation.RoleMatches
import com.yehorsk.medicalplatformbackend.medical_card.database.entity.Gender
import jakarta.validation.constraints.AssertTrue
import jakarta.validation.constraints.Email
import com.yehorsk.medicalplatformbackend.auth.service.PasswordPolicy
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.Size
import jakarta.validation.constraints.NotNull

@PasswordMatches
@RoleMatches
@GenderRequiredForPatient
data class RegisterRequestDto(
    @field:NotBlank(message = "{validation.email.required}")
    @field:Email(message = "{validation.email.invalid}")
    val email: String,
    @field:NotBlank(message = "{validation.password.required}")
    @field:Size(max = PasswordPolicy.MAX_LENGTH, message = "{validation.password.too-long}")
    val password: String,
    @field:NotBlank(message = "{validation.password.confirmation-required}")
    val passwordConfirm: String,
    @field:NotBlank(message = "{validation.first-name.required}")
    val firstName: String,
    @field:NotBlank(message = "{validation.last-name.required}")
    val lastName: String,
    @field:NotBlank(message = "{validation.phone.required}")
    val phone: String,
    @field:NotNull(message = "{validation.role.required}")
    var role: String,
    val licenseNumber: String? = null,
    /** Required for patients, ignored for doctors. */
    val gender: Gender? = null,
    @field:AssertTrue(message = "{validation.terms.required}")
    val termsAccepted: Boolean = false,
    override val lang: UserLang? = null
) : RequestWithLanguage
