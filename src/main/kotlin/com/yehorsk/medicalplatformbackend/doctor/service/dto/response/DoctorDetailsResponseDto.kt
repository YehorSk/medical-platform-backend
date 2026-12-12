package com.yehorsk.medicalplatformbackend.doctor.service.dto.response

import com.yehorsk.medicalplatformbackend.common.domain.type.ConversationId

data class DoctorDetailsResponseDto(
    val doctor: DoctorResponseDto,
    val access: PatientHasDoctorResponseDto? = null,
    val conversationId: ConversationId? = null
)
