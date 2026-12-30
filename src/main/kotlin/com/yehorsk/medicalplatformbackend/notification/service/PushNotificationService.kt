package com.yehorsk.medicalplatformbackend.notification.service

import org.springframework.context.MessageSource
import com.yehorsk.medicalplatformbackend.common.i18n.resolve
import com.yehorsk.medicalplatformbackend.common.i18n.localized
import com.yehorsk.medicalplatformbackend.common.i18n.LocalizedText
import com.yehorsk.medicalplatformbackend.auth.database.repository.UserRepository
import com.yehorsk.medicalplatformbackend.auth.database.entity.UserLang
import com.yehorsk.medicalplatformbackend.common.domain.type.AppointmentId
import com.yehorsk.medicalplatformbackend.common.domain.type.ConversationId
import com.yehorsk.medicalplatformbackend.common.domain.type.ExportJobId
import com.yehorsk.medicalplatformbackend.common.domain.type.MedicalRecordAttachmentId
import com.yehorsk.medicalplatformbackend.common.domain.type.MedicalRecordId
import com.yehorsk.medicalplatformbackend.common.domain.type.SessionId
import com.yehorsk.medicalplatformbackend.common.domain.type.UserId
import com.yehorsk.medicalplatformbackend.notification.exceptions.types.InvalidDeviceTokenException
import com.yehorsk.medicalplatformbackend.notification.infra.database.DeviceTokenRepository
import com.yehorsk.medicalplatformbackend.notification.infra.database.model.DeviceTokenEntity
import com.yehorsk.medicalplatformbackend.notification.infra.database.model.NotificationType
import com.yehorsk.medicalplatformbackend.notification.infra.database.model.PlatformEntity
import com.yehorsk.medicalplatformbackend.notification.infra.mappers.toDeviceToken
import com.yehorsk.medicalplatformbackend.notification.infra.notifications.model.AppointmentNotificationType
import com.yehorsk.medicalplatformbackend.notification.infra.notifications.model.DeviceToken
import com.yehorsk.medicalplatformbackend.notification.infra.notifications.model.PushNotification
import com.yehorsk.medicalplatformbackend.notification.infra.notifications.model.UserNotificationEvent
import org.slf4j.LoggerFactory
import org.springframework.context.ApplicationEventPublisher
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Duration
import java.time.Instant
import java.util.UUID
import java.util.concurrent.ConcurrentSkipListMap

@Service
class PushNotificationService(
    private val tokenRepository: DeviceTokenRepository,
    private val firebaseService: FirebaseNotificationService,
    private val eventPublisher: ApplicationEventPublisher,
    private val notificationHistoryService: NotificationHistoryService,
    private val userRepository: UserRepository,
    private val messageSource: MessageSource
) {

    companion object {
        private val RETRY_INTERVALS = longArrayOf(30, 60, 120, 300, 600)
        private const val RETRY_EXPIRATION_MINUTES = 30L
    }

    private val pendingRetries =
        ConcurrentSkipListMap<Long, MutableList<RetryData>>()

    private val log = LoggerFactory.getLogger(PushNotificationService::class.java)

    @Transactional
    fun registerDevice(
        userId: UserId,
        sessionId: SessionId,
        token: String,
        platform: PlatformEntity
    ): DeviceToken {
        val normalizedToken = token.trim()
        val storedToken = tokenRepository.findByToken(normalizedToken)

        if (storedToken == null &&
            !firebaseService.isValidToken(normalizedToken)
        ) {
            throw InvalidDeviceTokenException()
        }

        val saved = storedToken?.let { existing ->
            existing.userId = userId
            existing.sessionId = sessionId
            tokenRepository.save(existing)
        } ?: tokenRepository.save(
            DeviceTokenEntity(
                userId = userId,
                sessionId = sessionId,
                token = normalizedToken,
                platform = platform
            )
        )

        return saved.toDeviceToken()
    }

    @Transactional
    fun unregisterDevice(userId: UserId, token: String) {
        tokenRepository.deleteByTokenAndUserId(token.trim(), userId)
    }

    @Transactional
    fun unregisterSessionDevices(sessionId: SessionId) {
        tokenRepository.deleteBySessionId(sessionId)
    }

    @Transactional
    fun unregisterDevicesWithoutActiveSession(now: Instant): Int =
        tokenRepository.deleteWithoutActiveSession(now)

    fun sendNewMessageNotifications(
        recipientUserIds: List<UserId>,
        senderUserId: UserId,
        senderUsername: String,
        conversationId: ConversationId
    ) {
        notifyUsers(
            userIds = recipientUserIds - senderUserId,
            title = localized("push.new-message.title", senderUsername),
            message = localized("push.new-message.body"),
            type = NotificationType.NEW_MESSAGE,
            referenceId = conversationId,
            collapseKey = conversationId.toString(),
            data = mapOf(
                "conversationId" to conversationId.toString()
            )
        )
    }

    fun sendAttachmentScanFailedNotification(
        doctorId: UserId,
        medicalRecordId: MedicalRecordId,
        attachmentId: MedicalRecordAttachmentId,
        status: String
    ) {
        notifyUsers(
            userIds = listOf(doctorId),
            title = localized("push.attachment-scan-failed.title"),
            message = localized("push.attachment-scan-failed.body"),
            type = NotificationType.ATTACHMENT_SCAN_FAILED,
            referenceId = medicalRecordId,
            collapseKey = "medical-record-$medicalRecordId",
            data = mapOf(
                "medicalRecordId" to medicalRecordId.toString(),
                "attachmentId" to attachmentId.toString(),
                "status" to status
            )
        )
    }

    fun sendExportReadyNotification(requesterId: UserId, exportId: ExportJobId) {
        notifyUsers(
            userIds = listOf(requesterId),
            title = localized("push.export-ready.title"),
            message = localized("push.export-ready.body"),
            type = NotificationType.MEDICAL_EXPORT_READY,
            referenceId = exportId,
            collapseKey = "export-$exportId",
            data = mapOf("exportId" to exportId.toString())
        )
    }

    fun sendExportFailedNotification(requesterId: UserId, exportId: ExportJobId) {
        notifyUsers(
            userIds = listOf(requesterId),
            title = localized("push.export-failed.title"),
            message = localized("push.export-failed.body"),
            type = NotificationType.MEDICAL_EXPORT_FAILED,
            referenceId = exportId,
            collapseKey = "export-$exportId",
            data = mapOf("exportId" to exportId.toString())
        )
    }

    fun sendMedicalRecordCorrectedNotification(patientId: UserId, medicalRecordId: MedicalRecordId) {
        notifyUsers(
            userIds = listOf(patientId),
            title = localized("push.medical-record-corrected.title"),
            message = localized("push.medical-record-corrected.body"),
            type = NotificationType.MEDICAL_RECORD_CORRECTED,
            referenceId = medicalRecordId,
            collapseKey = "medical-record-$medicalRecordId",
            data = mapOf("medicalRecordId" to medicalRecordId.toString())
        )
    }

    fun sendMedicalRecordEnteredInErrorNotification(patientId: UserId, medicalRecordId: MedicalRecordId) {
        notifyUsers(
            userIds = listOf(patientId),
            title = localized("push.medical-record-entered-in-error.title"),
            message = localized("push.medical-record-entered-in-error.body"),
            type = NotificationType.MEDICAL_RECORD_ENTERED_IN_ERROR,
            referenceId = medicalRecordId,
            collapseKey = "medical-record-$medicalRecordId",
            data = mapOf("medicalRecordId" to medicalRecordId.toString())
        )
    }

    /** Tells the user's other devices; the new one already knows. */
    fun sendNewSignInNotification(userId: UserId, newSessionId: SessionId) {
        notifyUsers(
            userIds = listOf(userId),
            title = localized("push.new-sign-in.title"),
            message = localized("push.new-sign-in.body"),
            type = NotificationType.NEW_SIGN_IN,
            referenceId = newSessionId,
            collapseKey = "sign-in-$newSessionId",
            data = mapOf("sessionId" to newSessionId.toString()),
            exceptSessionId = newSessionId
        )
    }

    fun sendAppointmentNotification(
        recipientId: UserId,
        appointmentId: AppointmentId,
        dateTime: Instant,
        type: AppointmentNotificationType,
        counterpartName: String
    ) {
        val notificationType = when (type) {
            AppointmentNotificationType.REQUESTED -> NotificationType.APPOINTMENT_REQUESTED
            AppointmentNotificationType.RESCHEDULED -> NotificationType.APPOINTMENT_RESCHEDULED
            AppointmentNotificationType.RESCHEDULED_BY_DOCTOR -> NotificationType.APPOINTMENT_RESCHEDULED_BY_DOCTOR
            AppointmentNotificationType.CONFIRMED -> NotificationType.APPOINTMENT_CONFIRMED
            AppointmentNotificationType.REJECTED -> NotificationType.APPOINTMENT_REJECTED
            AppointmentNotificationType.CANCELLED -> NotificationType.APPOINTMENT_CANCELLED
            AppointmentNotificationType.REMINDER -> NotificationType.APPOINTMENT_REMINDER
        }

        notifyUsers(
            userIds = listOf(recipientId),
            title = localized("push.appointment.${type.name}.title"),
            message = localized("push.appointment.${type.name}.body", counterpartName),
            type = notificationType,
            referenceId = appointmentId,
            collapseKey = "appointment-$appointmentId",
            data = mapOf(
                "appointmentId" to appointmentId.toString(),
                "dateTime" to dateTime.toString()
            )
        )
    }

    private fun notifyUsers(
        userIds: Collection<UserId>,
        title: LocalizedText,
        message: LocalizedText,
        type: NotificationType,
        referenceId: UUID,
        collapseKey: String,
        data: Map<String, String>,
        exceptSessionId: SessionId? = null
    ) {
        val recipientIds = userIds.distinct()
        if (recipientIds.isEmpty()) return

        // A failed history write must not block the push itself
        val notificationIds = try {
            notificationHistoryService.record(recipientIds, type, referenceId)
        } catch (e: Exception) {
            log.error("Failed to store notification {} for reference {}", type, referenceId, e)
            emptyMap()
        }

        // "type" always matches NotificationType.name, the same value the history API returns
        val typedData = data + ("type" to type.name)

        val languages = languagesOf(recipientIds)

        recipientIds.forEach { userId ->
            val locale = (languages[userId] ?: UserLang.EN).locale
            val localTitle = messageSource.resolve(title, locale)
            val localMessage = messageSource.resolve(message, locale)
            val userData = notificationIds[userId]
                ?.let { typedData + ("notificationId" to it.toString()) }
                ?: typedData

            // Before the token lookup: desktop clients have no FCM token and rely on this alone
            eventPublisher.publishEvent(
                UserNotificationEvent(
                    userIds = listOf(userId), title = localTitle, body = localMessage, data = userData,
                    exceptSessionId = exceptSessionId
                )
            )

            val recipients = tokenRepository.findByUserIdIn(listOf(userId))
                .filter { exceptSessionId == null || it.sessionId != exceptSessionId }
                .map(DeviceTokenEntity::toDeviceToken)

            if (recipients.isEmpty()) {
                log.debug("No device tokens found for user {}", userId)
                return@forEach
            }

            sendWithRetry(
                PushNotification(
                    title = localTitle,
                    recipients = recipients,
                    message = localMessage,
                    collapseKey = collapseKey,
                    data = userData
                )
            )
        }
    }

    // Falls back to English: a failed lookup must not block the push itself
    private fun languagesOf(userIds: List<UserId>): Map<UserId, UserLang> =
        try {
            userRepository.findLanguages(userIds).associate { it.id to it.lang }
        } catch (e: Exception) {
            log.error("Failed to load notification languages", e)
            emptyMap()
        }

    private fun sendWithRetry(
        notification: PushNotification,
        attempt: Int = 0
    ) {
        val response = firebaseService.sendNotification(notification)

        response.permanentFailures
            .map { it.token }
            .forEach(tokenRepository::deleteByToken)

        val failures = response.temporaryFailures

        if (failures.isNotEmpty() && attempt < RETRY_INTERVALS.size) {
            enqueue(
                notification.copy(recipients = failures),
                attempt + 1
            )
        }

        response.succeeded
            .takeIf { it.isNotEmpty() }
            ?.let {
                log.info(
                    "Successfully sent notification to ${it.size} devices"
                )
            }
    }

    private fun enqueue(
        notification: PushNotification,
        attempt: Int
    ) {
        val retryIndex = (attempt - 1).coerceIn(0, RETRY_INTERVALS.lastIndex)
        val delaySeconds = RETRY_INTERVALS[retryIndex]

        val scheduledAt = Instant.now()
            .plusSeconds(delaySeconds)
            .toEpochMilli()

        val retry = RetryData(
            notification = notification,
            attempt = attempt,
            createdAt = Instant.now()
        )

        pendingRetries.merge(
            scheduledAt,
            mutableListOf(retry)
        ) { current, incoming ->
            current.apply { addAll(incoming) }
        }

        log.info(
            "Scheduled retry $attempt for ${notification.id} in $delaySeconds seconds"
        )
    }

    @Scheduled(fixedDelay = 15_000L)
    fun processRetries() {
        val currentTime = Instant.now()
        val dueRetries = pendingRetries
            .headMap(currentTime.toEpochMilli(), true)
            .entries
            .toList()

        if (dueRetries.isEmpty()) {
            return
        }

        dueRetries.forEach { (timestamp, retries) ->
            pendingRetries.remove(timestamp)

            retries.forEach { retry ->
                try {
                    val elapsed = Duration.between(
                        retry.createdAt,
                        currentTime
                    )

                    if (elapsed.toMinutes() > RETRY_EXPIRATION_MINUTES) {
                        log.warn(
                            "Dropping old retry (${elapsed.toMinutes()} old)"
                        )
                    } else {
                        val recipients = stillRegistered(retry.notification.recipients)
                        if (recipients.isNotEmpty()) {
                            sendWithRetry(
                                retry.notification.copy(recipients = recipients),
                                retry.attempt
                            )
                        }
                    }
                } catch (exception: Exception) {
                    log.warn(
                        "Error processing retry ${retry.notification.id}",
                        exception
                    )
                }
            }
        }
    }

    // The user may have signed out of a device, or another user in to it, since the first attempt
    private fun stillRegistered(devices: List<DeviceToken>): List<DeviceToken> {
        val registered = tokenRepository.findByUserIdIn(devices.map { it.userId }.distinct())
            .map { it.userId to it.token }.toSet()
        return devices.filter { (it.userId to it.token) in registered }
    }

    private data class RetryData(
        val notification: PushNotification,
        val attempt: Int,
        val createdAt: Instant
    )
}