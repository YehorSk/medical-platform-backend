package com.yehorsk.medicalplatformbackend.auth.service

import com.yehorsk.medicalplatformbackend.audit_logs.database.model.AuditLogAction
import com.yehorsk.medicalplatformbackend.audit_logs.database.model.AuditLogOutcome
import com.yehorsk.medicalplatformbackend.audit_logs.service.AuthEventService
import com.yehorsk.medicalplatformbackend.auth.database.entity.SessionEndReason
import com.yehorsk.medicalplatformbackend.auth.database.entity.UserEntity
import com.yehorsk.medicalplatformbackend.auth.database.entity.UserSessionEntity
import com.yehorsk.medicalplatformbackend.auth.database.repository.UserSessionRepository
import com.yehorsk.medicalplatformbackend.auth.exceptions.types.SessionNotFoundException
import com.yehorsk.medicalplatformbackend.auth.service.dto.response.SessionResponseDto
import com.yehorsk.medicalplatformbackend.common.domain.events.user.UserEvent
import com.yehorsk.medicalplatformbackend.common.domain.type.SessionId
import com.yehorsk.medicalplatformbackend.common.domain.type.UserId
import com.yehorsk.medicalplatformbackend.common.infra.EventPublisher
import com.yehorsk.medicalplatformbackend.common.util.JwtService
import com.yehorsk.medicalplatformbackend.notification.service.PushNotificationService
import org.springframework.context.ApplicationEventPublisher
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.security.MessageDigest
import java.time.Duration
import java.time.Instant
import java.util.Base64
import java.util.UUID

data class SessionTokens(val accessToken: String, val refreshToken: String)

/** Starts, renews and ends sessions. An ended session is refused at once, even with an unexpired access token. */
@Service
class SessionService(
    private val sessionRepository: UserSessionRepository,
    private val jwtService: JwtService,
    private val pushNotificationService: PushNotificationService,
    private val authEventService: AuthEventService,
    private val eventPublisher: EventPublisher,
    private val applicationEventPublisher: ApplicationEventPublisher
) {

    companion object {
        val REUSE_GRACE: Duration = Duration.ofSeconds(30)
    }

    @Transactional
    fun start(user: UserEntity, deviceId: UUID?, deviceName: String? = null): SessionTokens {
        val userId = user.id!!
        sessionRepository.lockUser(userId)
        val now = Instant.now()
        val sessionId = UUID.randomUUID()
        val active = sessionRepository.findActive(userId, now)

        if (deviceId != null && sessionRepository.existsByUserIdAndDeviceId(userId, deviceId)) {
            end(active.filter { it.deviceId == deviceId }, SessionEndReason.SAME_DEVICE_LOGIN, now)
        } else {
            eventPublisher.publishAfterCommit(UserEvent.SignedInOnNewDevice(userId, sessionId, active.isNotEmpty()))
        }

        val tokens = issueTokens(user, sessionId)
        sessionRepository.save(
            UserSessionEntity(
                id = sessionId,
                userId = userId,
                refreshTokenHash = hash(tokens.refreshToken),
                deviceId = deviceId,
                deviceName = cleanName(deviceName),
                createdAt = now,
                expiresAt = now.plusMillis(jwtService.refreshTokenValidityMs)
            )
        )
        return tokens
    }

    @Transactional
    fun refresh(user: UserEntity, refreshToken: String): SessionTokens? {
        val userId = user.id!!
        val now = Instant.now()
        val session = sessionRepository.findForUpdate(jwtService.getSessionIdFromToken(refreshToken), userId)
            ?.takeIf { it.isActive(now) }
        val hash = hash(refreshToken)

        if (session == null || session.refreshTokenHash != hash) {
            authEventService.recordInTransaction(
                userId, AuditLogAction.SESSION_REFRESH, AuditLogOutcome.DENIED,
                detail = "Refresh token already used or revoked"
            )
            val isRetry = session?.previousTokenHash == hash && now < session.refreshedAt + REUSE_GRACE
            if (session != null && !isRetry) end(listOf(session), SessionEndReason.TOKEN_REUSED, now)
            return null
        }

        val tokens = issueTokens(user, session.id)
        session.previousTokenHash = hash
        session.refreshTokenHash = hash(tokens.refreshToken)
        session.refreshedAt = now
        session.expiresAt = now.plusMillis(jwtService.refreshTokenValidityMs)
        sessionRepository.save(session)
        return tokens
    }

    fun isActive(sessionId: SessionId, userId: UserId): Boolean =
        sessionRepository.existsByIdAndUserIdAndEndedAtIsNullAndExpiresAtAfter(sessionId, userId, Instant.now())

    @Transactional
    fun logout(sessionId: SessionId, userId: UserId) {
        val now = Instant.now()
        val session = sessionRepository.findForUpdate(sessionId, userId)?.takeIf { it.isActive(now) } ?: return
        end(listOf(session), SessionEndReason.LOGOUT, now)
    }

    @Transactional(readOnly = true)
    fun list(userId: UserId, currentSessionId: SessionId): List<SessionResponseDto> =
        sessionRepository.findActive(userId, Instant.now())
            .sortedByDescending { it.refreshedAt }
            .map {
                SessionResponseDto(
                    id = it.id,
                    deviceName = it.deviceName,
                    signedInAt = it.createdAt,
                    lastActiveAt = it.refreshedAt,
                    current = it.id == currentSessionId
                )
            }

    @Transactional
    fun endOne(sessionId: SessionId, userId: UserId) {
        val now = Instant.now()
        val session = sessionRepository.findForUpdate(sessionId, userId)?.takeIf { it.isActive(now) }
            ?: throw SessionNotFoundException()
        end(listOf(session), SessionEndReason.LOGOUT, now)
        auditRevoked(session, SessionEndReason.LOGOUT)
    }

    @Transactional
    fun endOthers(userId: UserId, currentSessionId: SessionId) {
        sessionRepository.lockUser(userId)
        val now = Instant.now()
        val others = sessionRepository.findActive(userId, now).filter { it.id != currentSessionId }
        end(others, SessionEndReason.LOGOUT, now)
        others.forEach { auditRevoked(it, SessionEndReason.LOGOUT) }
    }

    @Transactional
    fun endAll(userId: UserId, reason: SessionEndReason) {
        sessionRepository.lockUser(userId)
        val now = Instant.now()
        end(sessionRepository.findActive(userId, now), reason, now)
    }

    private fun end(sessions: List<UserSessionEntity>, reason: SessionEndReason, now: Instant) {
        if (sessions.isEmpty()) return
        sessions.forEach {
            it.endedAt = now
            it.endReason = reason
            sessionRepository.save(it)
            pushNotificationService.unregisterSessionDevices(it.id)
            if (reason in AUDITED_REASONS) auditRevoked(it, reason)
        }
        applicationEventPublisher.publishEvent(SessionsEndedEvent(sessions.map { it.id }.toSet()))
    }

    private fun auditRevoked(session: UserSessionEntity, reason: SessionEndReason) =
        authEventService.recordInTransaction(
            session.userId, AuditLogAction.SESSION_REVOKED, detail = "session=${session.id}, reason=$reason"
        )

    private fun cleanName(name: String?): String? =
        name?.filterNot { it.isISOControl() }?.trim()?.takeIf { it.isNotEmpty() }

    private fun issueTokens(user: UserEntity, sessionId: SessionId) = SessionTokens(
        accessToken = jwtService.generateAccessToken(user.id!!, user.role, sessionId),
        refreshToken = jwtService.generateRefreshToken(user.id!!, user.role, sessionId)
    )

    private fun hash(token: String): String =
        Base64.getEncoder().encodeToString(MessageDigest.getInstance("SHA-256").digest(token.encodeToByteArray()))
}

private val AUDITED_REASONS = setOf(SessionEndReason.SAME_DEVICE_LOGIN, SessionEndReason.TOKEN_REUSED)
