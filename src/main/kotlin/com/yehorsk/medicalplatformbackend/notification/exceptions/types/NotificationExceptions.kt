package com.yehorsk.medicalplatformbackend.notification.exceptions.types

import com.yehorsk.medicalplatformbackend.common.i18n.localized
import com.yehorsk.medicalplatformbackend.common.domain.exceptions.AppException
import org.springframework.http.HttpStatus

class NotificationNotFoundException : AppException("NOTIFICATION_NOT_FOUND", HttpStatus.NOT_FOUND, localized("error.notification.not-found"))
