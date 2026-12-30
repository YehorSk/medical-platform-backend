package com.yehorsk.medicalplatformbackend.notification.infra.database.model

import com.yehorsk.medicalplatformbackend.auth.database.entity.UserEntity
import com.yehorsk.medicalplatformbackend.common.domain.type.NotificationId
import com.yehorsk.medicalplatformbackend.common.domain.type.UserId
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.FetchType
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Index
import jakarta.persistence.JoinColumn
import jakarta.persistence.ManyToOne
import jakarta.persistence.Table
import org.hibernate.annotations.OnDelete
import org.hibernate.annotations.OnDeleteAction
import java.time.Instant
import java.util.UUID

@Entity
@Table(
    name = "notifications",
    indexes = [
        Index(name = "idx_notifications_user_read_created", columnList = "user_id, read_at, created_at"),
        Index(name = "idx_notifications_user_type_reference", columnList = "user_id, notification_type, reference_id")
    ]
)
class NotificationEntity(
    userId: UserId,
    type: NotificationType,
    referenceId: UUID,
    createdAt: Instant = Instant.now(),
) {
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    var id: NotificationId? = null

    @Column(name = "user_id", nullable = false, updatable = false)
    var userId: UserId = userId

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id", nullable = false, insertable = false, updatable = false)
    @OnDelete(action = OnDeleteAction.CASCADE)
    var user: UserEntity? = null

    @Enumerated(EnumType.STRING)
    @Column(name = "notification_type", nullable = false, length = 50, updatable = false)
    var type: NotificationType = type

    @Column(name = "reference_id", nullable = false, updatable = false)
    var referenceId: UUID = referenceId

    @Column(name = "created_at", nullable = false)
    var createdAt: Instant = createdAt

    @Column(name = "read_at")
    var readAt: Instant? = null
}

enum class NotificationType {
    NEW_MESSAGE,
    APPOINTMENT_REQUESTED,
    APPOINTMENT_RESCHEDULED,
    APPOINTMENT_RESCHEDULED_BY_DOCTOR,
    APPOINTMENT_CONFIRMED,
    APPOINTMENT_REJECTED,
    APPOINTMENT_CANCELLED,
    APPOINTMENT_REMINDER,
    ATTACHMENT_SCAN_FAILED,
    MEDICAL_EXPORT_READY,
    MEDICAL_EXPORT_FAILED,
    NEW_SIGN_IN,
    MEDICAL_RECORD_CORRECTED,
    MEDICAL_RECORD_ENTERED_IN_ERROR
}
