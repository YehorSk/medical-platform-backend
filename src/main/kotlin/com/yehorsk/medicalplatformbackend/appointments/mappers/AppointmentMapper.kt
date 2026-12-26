package com.yehorsk.medicalplatformbackend.appointments.mappers

import com.yehorsk.medicalplatformbackend.appointments.database.model.AppointmentEntity
import com.yehorsk.medicalplatformbackend.appointments.service.dto.response.AdminAppointmentResponseDto
import com.yehorsk.medicalplatformbackend.appointments.service.dto.response.AppointmentDoctorDto
import com.yehorsk.medicalplatformbackend.appointments.service.dto.response.AppointmentPatientDto
import com.yehorsk.medicalplatformbackend.appointments.service.dto.response.AppointmentResponseDto
import com.yehorsk.medicalplatformbackend.appointments.service.dto.response.DoctorAppointmentResponseDto
import com.yehorsk.medicalplatformbackend.appointments.service.dto.response.PatientAppointmentResponseDto
import com.yehorsk.medicalplatformbackend.auth.database.entity.UserEntity
import com.yehorsk.medicalplatformbackend.medical_card.database.entity.MedicalCardEntity
import com.yehorsk.medicalplatformbackend.medical_card.database.entity.BloodType
import com.yehorsk.medicalplatformbackend.medical_card.database.entity.Gender
import com.yehorsk.medicalplatformbackend.auth.database.entity.UserRole
import com.yehorsk.medicalplatformbackend.auth.service.mappers.toUserResponseDto
import com.yehorsk.medicalplatformbackend.common.domain.type.MedicalRecordId
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

fun LocalDate.toInstantAtTime(time: LocalTime): Instant {
    return this.atTime(time)
        .atZone(ZoneId.systemDefault())
        .toInstant()
}

fun UserEntity.toAppointmentPatientDto(medicalCard: MedicalCardEntity? = null) = AppointmentPatientDto(
    id = id!!,
    firstName = firstName,
    lastName = lastName,
    title = title ?: "",
    dateOfBirth = medicalCard?.dateOfBirth?.toString() ?: "",
    gender = medicalCard?.gender,
    bloodType = medicalCard?.bloodType
)

fun UserEntity.toAppointmentDoctorDto() = AppointmentDoctorDto(
    id = doctor!!.id!!,
    firstName = firstName,
    lastName = lastName,
    title = title ?: "",
    specialization = doctor?.specialization?.name ?: ""
)

fun AppointmentEntity.toDoctorAppointmentResponseDto(
    medicalCard: MedicalCardEntity? = null,
    medicalRecordId: MedicalRecordId? = null
): DoctorAppointmentResponseDto {
    val zonedDateTime = dateTime.atZone(ZoneId.systemDefault())

    return DoctorAppointmentResponseDto(
        id = id!!,
        doctor = doctor.toAppointmentDoctorDto(),
        patient = patient.toAppointmentPatientDto(medicalCard),
        status = status,
        note = note,
        date = zonedDateTime.toLocalDate(),
        time = zonedDateTime.toLocalTime(),
        createdAt = createdAt,
        updatedAt = updatedAt,
        medicalRecordId = medicalRecordId
    )
}

fun AppointmentEntity.toPatientAppointmentResponseDto(medicalRecordId: MedicalRecordId? = null): PatientAppointmentResponseDto {
    val zonedDateTime = dateTime.atZone(ZoneId.systemDefault())

    return PatientAppointmentResponseDto(
        id = id!!,
        doctor = doctor.toAppointmentDoctorDto(),
        status = status,
        note = note,
        date = zonedDateTime.toLocalDate(),
        time = zonedDateTime.toLocalTime(),
        createdAt = createdAt,
        updatedAt = updatedAt,
        medicalRecordId = medicalRecordId
    )
}

fun AppointmentEntity.toAdminAppointmentResponseDto(): AdminAppointmentResponseDto {
    val zonedDateTime = dateTime.atZone(ZoneId.systemDefault())

    return AdminAppointmentResponseDto(
        id = id!!,

        doctor = doctor.toAppointmentDoctorDto(),

        patient = patient.toAppointmentPatientDto(),

        status = status,
        note = note,

        date = zonedDateTime.toLocalDate(),
        time = zonedDateTime.toLocalTime(),

        createdAt = createdAt,
        updatedAt = updatedAt
    )
}