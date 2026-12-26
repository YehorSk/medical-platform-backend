package com.yehorsk.medicalplatformbackend.appointments.service.dto.response

import com.yehorsk.medicalplatformbackend.appointments.database.model.AppointmentStatus
import com.yehorsk.medicalplatformbackend.common.domain.type.AppointmentId
import com.yehorsk.medicalplatformbackend.common.domain.type.MedicalRecordId
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime


data class PatientAppointmentResponseDto(
    val id: AppointmentId,
    val doctor: AppointmentDoctorDto,
    val status: AppointmentStatus,
    val note: String,
    val date: LocalDate,
    val time: LocalTime,
    val createdAt: Instant,
    val updatedAt: Instant,
    // Filled only in appointment details; always null in lists
    val medicalRecordId: MedicalRecordId? = null
): AppointmentResponseDto