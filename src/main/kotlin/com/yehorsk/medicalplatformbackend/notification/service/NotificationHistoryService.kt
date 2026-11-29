package com.yehorsk.medicalplatformbackend.notification.service

import com.yehorsk.medicalplatformbackend.audit_logs.database.model.AuditLogAction
import com.yehorsk.medicalplatformbackend.audit_logs.database.model.AuditLogOutcome
import com.yehorsk.medicalplatformbackend.audit_logs.service.AuthEventService
import com.yehorsk.medicalplatformbackend.auth.service.dto.response.PagedResponseDto
import com.yehorsk.medicalplatformbackend.common.domain.type.NotificationId
import com.yehorsk.medicalplatformbackend.common.domain.type.UserId
import com.yehorsk.medicalplatformbackend.common.security.CurrentUserProvider
import com.yehorsk.medicalplatformbackend.notification.controller.dto.NotificationDto
import com.yehorsk.medicalplatformbackend.notification.exceptions.types.NotificationNotFoundException
import com.yehorsk.medicalplatformbackend.notification.infra.database.NotificationRepository
import com.yehorsk.medicalplatformbackend.notification.infra.database.model.NotificationEntity
import com.yehorsk.medicalplatformbackend.notification.infra.database.model.NotificationType
import com.yehorsk.medicalplatformbackend.notification.mappers.toNotificationDto
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Value
import org.springframework.data.domain.PageRequest
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.security.access.prepost.PreAuthorize
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Duration
import java.time.Instant
import java.util.UUID

@Service
class NotificationHistoryService(
    private val notificationRepository: NotificationRepository,
    private val currentUserProvider: CurrentUserProvider,
    private val authEventService: AuthEventService,
    @Value("\${medical-platform.notifications.read-retention:P30D}")
    private val readRetention: Duration,
    @Value("\${medical-platform.notifications.max-retention:P90D}")
    private val maxRetention: Duration
) {

    private val logger = LoggerFactory.getLogger(javaClass)

    @Transactional
    fun record(userIds: Collection<UserId>, type: NotificationType, referenceId: UUID): Map<UserId, NotificationId> {
        val now = Instant.now()
        return userIds.distinct().associateWith { userId ->
            val notification = notificationRepository
                .findFirstByUserIdAndTypeAndReferenceIdAndReadAtIsNull(userId, type, referenceId)
                ?.apply { createdAt = now }
                ?: NotificationEntity(userId = userId, type = type, referenceId = referenceId, createdAt = now)
            requireNotNull(notificationRepository.save(notification).id)
        }
    }

    @Transactional(readOnly = true)
    @PreAuthorize("isAuthenticated()")
    fun getMyNotifications(unreadOnly: Boolean, page: Int, size: Int): PagedResponseDto<NotificationDto> {
        val userId = currentUserProvider.getCurrentUserId()
        val pageRequest = PageRequest.of(page.coerceAtLeast(0), size.coerceIn(1, MAX_PAGE_SIZE))
        val result = if (unreadOnly) {
            notificationRepository.findAllByUserIdAndReadAtIsNullOrderByCreatedAtDesc(userId, pageRequest)
        } else {
            notificationRepository.findAllByUserIdOrderByCreatedAtDesc(userId, pageRequest)
        }

        authEventService.record(userId, AuditLogAction.NOTIFICATIONS_LIST)

        return PagedResponseDto(
            content = result.content.map(NotificationEntity::toNotificationDto),
            page = result.number,
            size = result.size,
            hasNext = result.hasNext(),
            totalElements = result.totalElements,
            totalPages = result.totalPages
        )
    }

    @Transactional
    @PreAuthorize("isAuthenticated()")
    fun markRead(id: NotificationId) {
        val userId = currentUserProvider.getCurrentUserId()
        val updated = notificationRepository.markRead(id, userId, Instant.now())

        // Nothing updated and not the user's own (already read) notification: same 404 whether it exists or not
        if (updated == 0 && !notificationRepository.existsByIdAndUserId(id, userId)) {
            authEventService.record(userId, AuditLogAction.NOTIFICATION_READ, AuditLogOutcome.DENIED)
            throw NotificationNotFoundException()
        }

        authEventService.record(userId, AuditLogAction.NOTIFICATION_READ)
    }

    @Transactional
    @PreAuthorize("isAuthenticated()")
    fun markAllRead() {
        val userId = currentUserProvider.getCurrentUserId()
        notificationRepository.markAllRead(userId, Instant.now())
        authEventService.record(userId, AuditLogAction.NOTIFICATIONS_READ_ALL)
    }

    @Scheduled(
        initialDelayString = "\${medical-platform.notifications.cleanup-initial-delay:PT2M}",
        fixedDelayString = "\${medical-platform.notifications.cleanup-interval:PT6H}"
    )
    @Transactional
    fun cleanUpExpired() {
        val now = Instant.now()
        val removed = notificationRepository.deleteExpired(
            readBefore = now.minus(readRetention),
            createdBefore = now.minus(maxRetention)
        )
        if (removed > 0) {
            logger.info("Notification cleanup removed {} notifications", removed)
        }
    }

    private companion object {
        const val MAX_PAGE_SIZE = 50
    }
}
