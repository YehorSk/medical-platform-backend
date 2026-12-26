package com.yehorsk.medicalplatformbackend.doctor.service.dto.response

import com.yehorsk.medicalplatformbackend.common.domain.type.DoctorId

data class DoctorSummaryDto(
    val id: DoctorId,
    val title: String,
    val firstName: String,
    val lastName: String,
    val specialization: String?,
    val clinicName: String?
)
