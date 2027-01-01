package com.yehorsk.medicalplatformbackend.chat.service.dto.response

import com.yehorsk.medicalplatformbackend.common.domain.type.ConversationId
import com.yehorsk.medicalplatformbackend.common.domain.type.DoctorId
import java.time.Instant

data class ConversationResponseDto(
    val id: ConversationId,
    val patient: ParticipantDto,
    val doctor: ParticipantDto,
    val doctorId: DoctorId? = null,
    val lastMessageAt: Instant? = null,
    val lastMessage: MessageResponseDto? = null,
    val active: Boolean = true
)