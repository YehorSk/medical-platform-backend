package com.yehorsk.medicalplatformbackend.medical_card

import com.yehorsk.medicalplatformbackend.medical_card.database.entity.Gender
import com.yehorsk.medicalplatformbackend.medical_card.service.dto.request.UpdateMedicalCardRequestDto
import jakarta.validation.Validation
import kotlin.test.Test
import kotlin.test.assertEquals

class UpdateMedicalCardRequestDtoTest {

    private fun invalidFields(gender: Gender?) =
        Validation.buildDefaultValidatorFactory().use { factory ->
            factory.validator.validate(UpdateMedicalCardRequestDto(gender = gender)).map { it.propertyPath.toString() }
        }

    @Test
    fun `gender can be changed or left out but not cleared to unknown`() {
        listOf(null, Gender.MALE, Gender.FEMALE).forEach { assertEquals(emptyList(), invalidFields(it)) }
        assertEquals(listOf("gender"), invalidFields(Gender.UNKNOWN))
    }
}
