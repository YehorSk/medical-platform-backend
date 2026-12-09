package com.yehorsk.medicalplatformbackend.patient_doctor_access.service.dto.response

import com.yehorsk.medicalplatformbackend.common.domain.type.PatientHasDoctorId
import com.yehorsk.medicalplatformbackend.common.domain.type.UserId
import com.yehorsk.medicalplatformbackend.medical_card.database.entity.Gender
import java.time.Instant
import java.time.LocalDate

data class MyPatientSummaryDto(
    val relationId: PatientHasDoctorId,
    val patientId: UserId,
    val title: String,
    val firstName: String,
    val lastName: String,
    val dateOfBirth: LocalDate?,
    val gender: Gender,
    val accessSince: Instant,
)
