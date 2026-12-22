package com.yehorsk.medicalplatformbackend.patient_doctor_access.service.mappers

import com.yehorsk.medicalplatformbackend.patient_doctor_access.database.entity.PatientHasDoctorEntity
import com.yehorsk.medicalplatformbackend.patient_doctor_access.service.dto.response.PatientHasDoctorResponse
import com.yehorsk.medicalplatformbackend.doctor.mappers.toDoctorUserResponseDto
import com.yehorsk.medicalplatformbackend.medical_card.service.mappers.toMedicalCardResponseDto
import com.yehorsk.medicalplatformbackend.patient_doctor_access.service.dto.response.MyPatientSummaryDto

fun PatientHasDoctorEntity.toPatientHasDoctorResponse() = PatientHasDoctorResponse(
    id = id!!,
    medicalCard = medicalCard.toMedicalCardResponseDto(),
    doctor = doctor.toDoctorUserResponseDto(),
    status = status,
    createdAt = createdAt
)

// Only called for relations whose card has a patient (the search joins on medicalCard.patient)
fun PatientHasDoctorEntity.toMyPatientSummaryDto(): MyPatientSummaryDto {
    val patient = requireNotNull(medicalCard.patient)
    return MyPatientSummaryDto(
        relationId = id!!,
        patientId = patient.id!!,
        title = patient.title ?: "",
        firstName = patient.firstName,
        lastName = patient.lastName,
        dateOfBirth = medicalCard.dateOfBirth,
        gender = medicalCard.gender,
        accessSince = createdAt
    )
}
