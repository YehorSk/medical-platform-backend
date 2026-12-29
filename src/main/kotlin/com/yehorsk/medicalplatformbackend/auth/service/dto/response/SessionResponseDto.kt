package com.yehorsk.medicalplatformbackend.auth.service.dto.response

import com.yehorsk.medicalplatformbackend.common.domain.type.SessionId
import java.time.Instant

data class SessionResponseDto(
    val id: SessionId,
    val deviceName: String?,
    val signedInAt: Instant,
    // Updated when the app refreshes its tokens, so up to one access token lifetime old
    val lastActiveAt: Instant,
    val current: Boolean
)
