package com.yehorsk.medicalplatformbackend.doctor.service.dto.response

import com.yehorsk.medicalplatformbackend.common.domain.type.UserId

data class DoctorUserResponseDto(
    val id: UserId,
    val title: String = "",
    val firstName: String,
    val lastName: String,
    val email: String,
    val phone: String = ""
)
