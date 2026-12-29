package com.yehorsk.medicalplatformbackend.auth.service

import com.yehorsk.medicalplatformbackend.common.domain.type.SessionId

data class SessionsEndedEvent(val sessionIds: Set<SessionId>)
