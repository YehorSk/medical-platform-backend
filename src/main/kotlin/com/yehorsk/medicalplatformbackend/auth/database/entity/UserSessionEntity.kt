package com.yehorsk.medicalplatformbackend.auth.database.entity

import com.yehorsk.medicalplatformbackend.common.domain.type.SessionId
import com.yehorsk.medicalplatformbackend.common.domain.type.UserId
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.Id
import jakarta.persistence.Index
import jakarta.persistence.Table
import java.time.Instant
import java.util.UUID

/** One signed-in device. Tokens carry the [id] and stop working as soon as the session ends. */
@Entity
@Table(
    name = "user_sessions",
    indexes = [Index(name = "idx_user_sessions_user", columnList = "user_id")]
)
class UserSessionEntity(

    // Set by the application, because the first tokens must already contain it
    @Id
    var id: SessionId,

    @Column(name = "user_id", nullable = false, updatable = false)
    var userId: UserId,

    @Column(name = "refresh_token_hash", nullable = false, length = 64)
    var refreshTokenHash: String,

    @Column(name = "previous_token_hash", length = 64)
    var previousTokenHash: String? = null,

    /** Random ID made by the client. Only tells the user's own devices apart, never proves identity. */
    @Column(name = "device_id", updatable = false)
    var deviceId: UUID? = null,

    /** Name sent by the client, shown to the user in their list of sessions. */
    @Column(name = "device_name", updatable = false, length = DEVICE_NAME_MAX_LENGTH)
    var deviceName: String? = null,

    @Column(name = "created_at", nullable = false, updatable = false)
    var createdAt: Instant,

    @Column(name = "refreshed_at", nullable = false)
    var refreshedAt: Instant = createdAt,

    @Column(name = "expires_at", nullable = false)
    var expiresAt: Instant,

    @Column(name = "ended_at")
    var endedAt: Instant? = null,

    @Enumerated(EnumType.STRING)
    @Column(name = "end_reason", length = 40)
    var endReason: SessionEndReason? = null,
) {
    fun isActive(now: Instant) = endedAt == null && expiresAt > now
}

const val DEVICE_NAME_MAX_LENGTH = 100

enum class SessionEndReason {
    LOGOUT,
    SAME_DEVICE_LOGIN,
    /** No longer used: sessions are unlimited. Kept because older rows may still have it. */
    SESSION_LIMIT,
    TOKEN_REUSED,
    PASSWORD_CHANGED,
    APPROVAL_WITHDRAWN
}
