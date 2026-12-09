package com.yehorsk.medicalplatformbackend.patient_doctor_access.service.dto.request

import com.yehorsk.medicalplatformbackend.medical_card.database.entity.BloodType
import com.yehorsk.medicalplatformbackend.medical_card.database.entity.Gender
import org.springframework.data.domain.Sort
import java.time.LocalDate

data class GetMyPatientsWithFilterDto(
    // Matches the patient's first name, last name or "first last", case-insensitive
    val search: String? = null,
    val genders: List<Gender>? = null,
    val bloodTypes: List<BloodType>? = null,
    // dateOfBirth >= bornFrom
    val bornFrom: LocalDate? = null,
    // dateOfBirth <= bornTo
    val bornTo: LocalDate? = null,
    // Sorted by last name, then first name
    val sortDirection: Sort.Direction = Sort.Direction.ASC,
)
