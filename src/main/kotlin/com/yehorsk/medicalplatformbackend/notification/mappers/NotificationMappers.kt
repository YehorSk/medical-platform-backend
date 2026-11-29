package com.yehorsk.medicalplatformbackend.notification.mappers

import com.yehorsk.medicalplatformbackend.notification.controller.dto.DeviceTokenDto
import com.yehorsk.medicalplatformbackend.notification.controller.dto.NotificationDto
import com.yehorsk.medicalplatformbackend.notification.controller.dto.PlatformDto
import com.yehorsk.medicalplatformbackend.notification.infra.database.model.DeviceTokenEntity
import com.yehorsk.medicalplatformbackend.notification.infra.database.model.NotificationEntity
import com.yehorsk.medicalplatformbackend.notification.infra.database.model.PlatformEntity
import com.yehorsk.medicalplatformbackend.notification.infra.notifications.model.DeviceToken

fun DeviceToken.toDeviceTokenDto(): DeviceTokenDto {
    return DeviceTokenDto(
        userId = userId,
        token = token,
        createdAt = createdAt
    )
}

fun NotificationEntity.toNotificationDto(): NotificationDto {
    return NotificationDto(
        id = requireNotNull(id),
        type = type,
        referenceId = referenceId,
        createdAt = createdAt,
        read = readAt != null
    )
}

fun PlatformDto.toPlatformEntity(): PlatformEntity {
    return when(this) {
        PlatformDto.ANDROID -> PlatformEntity.ANDROID
    }
}