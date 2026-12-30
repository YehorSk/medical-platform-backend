package com.yehorsk.medicalplatformbackend.auth.service.validation

import com.yehorsk.medicalplatformbackend.auth.service.dto.request.RegisterRequestDto
import com.yehorsk.medicalplatformbackend.medical_card.database.entity.Gender
import jakarta.validation.ConstraintValidator
import jakarta.validation.ConstraintValidatorContext

class GenderRequiredForPatientValidator : ConstraintValidator<GenderRequiredForPatient, RegisterRequestDto> {

    override fun isValid(dto: RegisterRequestDto?, context: ConstraintValidatorContext): Boolean {
        if (dto == null || dto.role.uppercase() != "PATIENT") return true

        val valid = dto.gender != null && dto.gender != Gender.UNKNOWN

        if (!valid) {
            context.disableDefaultConstraintViolation()
            context.buildConstraintViolationWithTemplate(context.defaultConstraintMessageTemplate)
                .addPropertyNode("gender")
                .addConstraintViolation()
        }

        return valid
    }
}
