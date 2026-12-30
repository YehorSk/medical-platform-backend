package com.yehorsk.medicalplatformbackend.medical_card.service.validation

import com.yehorsk.medicalplatformbackend.medical_card.database.entity.Gender
import jakarta.validation.ConstraintValidator
import jakarta.validation.ConstraintValidatorContext

class KnownGenderValidator : ConstraintValidator<KnownGender, Gender> {

    override fun isValid(gender: Gender?, context: ConstraintValidatorContext): Boolean =
        gender != Gender.UNKNOWN
}
