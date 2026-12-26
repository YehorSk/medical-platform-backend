package com.yehorsk.medicalplatformbackend.doctor.mappers

import com.yehorsk.medicalplatformbackend.auth.database.entity.UserEntity
import com.yehorsk.medicalplatformbackend.doctor.database.entity.DoctorEntity
import com.yehorsk.medicalplatformbackend.doctor.service.dto.response.ClinicResponseDto
import com.yehorsk.medicalplatformbackend.doctor.service.dto.response.DoctorResponseDto
import com.yehorsk.medicalplatformbackend.doctor.service.dto.response.DoctorSummaryDto
import com.yehorsk.medicalplatformbackend.doctor.service.dto.response.DoctorUserResponseDto
import com.yehorsk.medicalplatformbackend.doctor.service.dto.response.PatientHasDoctorResponseDto
import com.yehorsk.medicalplatformbackend.doctor.service.dto.response.SpecializationResponseDto
import com.yehorsk.medicalplatformbackend.doctor.service.dto.response.WorkplaceResponseDto
import com.yehorsk.medicalplatformbackend.doctor.service.mappers.toDayScheduleResponseDto
import com.yehorsk.medicalplatformbackend.patient_doctor_access.database.entity.PatientHasDoctorEntity

fun DoctorEntity.toDoctorResponseDto(getUser: Boolean = true): DoctorResponseDto {
    return DoctorResponseDto(
        id = this.id,
        licenseNumber = this.licenseNumber,
        createdAt = this.createdAt,
        user = if (getUser) this.user?.toDoctorUserResponseDto() else null,
        approved = this.approved,
        description = this.description,
        specialization = this.specialization?.let { spec ->
            SpecializationResponseDto(
                id = spec.id,
                name = spec.name
            )
        },
        workplace = this.workplace?.let { wp ->
            WorkplaceResponseDto(
                id = wp.id,
                roomNumber = wp.roomNumber,
                clinic = ClinicResponseDto(
                    id = wp.clinic.id,
                    name = wp.clinic.name,
                    address = wp.clinic.address,
                    phone = wp.clinic.phone,
                    city = wp.clinic.city
                )
            )
        },
        schedules = this.schedules.map { it.toDayScheduleResponseDto() },
        updatedAt = this.updatedAt,
        approvedAt = this.approvedAt
    )
}

fun PatientHasDoctorEntity.toPatientHasDoctorResponseDto() = PatientHasDoctorResponseDto(
    id = id!!,
    status = status,
    initiatedBy = initiatedBy,
    createdAt = createdAt.toString(),
    updatedAt = updatedAt.toString()
)

fun DoctorEntity.toDoctorSummaryDto() = DoctorSummaryDto(
    id = id!!,
    title = user?.title ?: "",
    firstName = user?.firstName ?: "",
    lastName = user?.lastName ?: "",
    specialization = specialization?.name,
    clinicName = workplace?.clinic?.name
)

fun UserEntity.toDoctorUserResponseDto() = DoctorUserResponseDto(
    id = id!!,
    title = title ?: "",
    firstName = firstName,
    lastName = lastName,
    email = email,
    phone = phone ?: ""
)
