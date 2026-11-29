package com.yehorsk.medicalplatformbackend.notification.controller.dto

import com.yehorsk.medicalplatformbackend.common.domain.type.NotificationId
import com.yehorsk.medicalplatformbackend.notification.infra.database.model.NotificationType
import java.time.Instant
import java.util.UUID

/** No text: the client renders it from [type] and opens [referenceId] */
data class NotificationDto(
    val id: NotificationId,
    val type: NotificationType,
    val referenceId: UUID,
    val createdAt: Instant,
    val read: Boolean
)
