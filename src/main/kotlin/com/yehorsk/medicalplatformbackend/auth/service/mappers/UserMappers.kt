package com.yehorsk.medicalplatformbackend.auth.service.mappers

import com.yehorsk.medicalplatformbackend.auth.database.entity.UserEntity
import com.yehorsk.medicalplatformbackend.auth.database.entity.UserRole
import com.yehorsk.medicalplatformbackend.auth.service.dto.response.UserResponseDto
import com.yehorsk.medicalplatformbackend.doctor.mappers.toDoctorResponseDto

fun UserEntity.toUserResponseDto(getDoctor: Boolean = false) = UserResponseDto(
    id = id!!,
    email = email,
    doctor = if (getDoctor) this.doctor?.toDoctorResponseDto(getUser = false) else null,
    firstName = firstName,
    lastName = lastName,
    role = role,
    phone = phone ?: "",
    address = address ?: "",
    title = title ?: "",
    emergencyContactName = emergencyContactName ?: "",
    emergencyContactPhone = emergencyContactPhone ?: "",
    termsAccepted = termsAcceptedAt != null,
    lang = lang,
)

fun String.toUserRole(): UserRole{
    return when(this.trim().uppercase()){
        "PATIENT" -> UserRole.PATIENT
        "DOCTOR" -> UserRole.DOCTOR
        else -> UserRole.PATIENT
    }
}