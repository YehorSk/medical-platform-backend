package com.yehorsk.medicalplatformbackend.doctor.service.dto.response

import com.yehorsk.medicalplatformbackend.common.domain.type.DoctorId
import java.time.Instant

data class DoctorResponseDto(
    val id: DoctorId?,
    val licenseNumber: String,
    val createdAt: Instant,
    val user: DoctorUserResponseDto? = null,
    val approvedBy: DoctorUserResponseDto? = null,
    val approved: Boolean = false,
    val description: String = "",
    val specialization: SpecializationResponseDto? = null,
    val workplace: WorkplaceResponseDto? = null,
    val schedules: List<DayScheduleResponseDto> = emptyList(),
    val updatedAt: Instant? = null,
    val approvedAt: Instant? = null,
    val currentPatientHasDoctor: Boolean = false
)

