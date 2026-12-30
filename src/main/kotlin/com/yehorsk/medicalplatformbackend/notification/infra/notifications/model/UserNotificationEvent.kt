package com.yehorsk.medicalplatformbackend.notification.infra.notifications.model

import com.yehorsk.medicalplatformbackend.common.domain.type.SessionId
import com.yehorsk.medicalplatformbackend.common.domain.type.UserId

// In-process Spring event for clients without FCM (desktop), delivered over their open WebSocket sessions
data class UserNotificationEvent(
    val userIds: Collection<UserId>,
    val title: String,
    val body: String,
    val data: Map<String, String>,
    // This session is left out, for example the one the notification is about
    val exceptSessionId: SessionId? = null
)
