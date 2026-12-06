package com.yehorsk.medicalplatformbackend.notification.infra.notifications.model

enum class AppointmentNotificationType {
    REQUESTED,
    RESCHEDULED,
    RESCHEDULED_BY_DOCTOR,
    CONFIRMED,
    REJECTED,
    CANCELLED,
    REMINDER
}
