package com.yehorsk.medicalplatformbackend.notification.infra

import com.yehorsk.medicalplatformbackend.auth.database.repository.UserRepository
import com.yehorsk.medicalplatformbackend.common.domain.events.user.UserEvent
import com.yehorsk.medicalplatformbackend.common.infra.MessageQueues
import com.yehorsk.medicalplatformbackend.common.service.MailService
import com.yehorsk.medicalplatformbackend.notification.service.PushNotificationService
import org.slf4j.LoggerFactory
import org.springframework.amqp.rabbit.annotation.RabbitListener
import org.springframework.stereotype.Component
import java.time.Duration

@Component
class NotificationUserEventListener(
    private val mailService: MailService,
    private val userRepository: UserRepository,
    private val pushNotificationService: PushNotificationService
) {

    private val logger = LoggerFactory.getLogger(javaClass)

    @RabbitListener(queues = [MessageQueues.NOTIFICATION_USER_EVENTS])
    fun handleUserEvent(event: UserEvent) {
        // Never rethrow: RabbitMQ would requeue the message in a tight loop. MailService retries short failures itself.
        // Only the error type is logged, because mail errors can contain the recipient's address.
        try {
            when(event){
                is UserEvent.Created -> {
                    mailService.sendVerificationEmail(
                        email = event.email,
                        username = event.username,
                        token = event.verificationToken,
                        lang = event.lang
                    )
                }
                is UserEvent.RequestResendVerification -> {
                    mailService.sendVerificationEmail(
                        email = event.email,
                        username = event.username,
                        token = event.verificationToken,
                        lang = event.lang
                    )
                }
                is UserEvent.RequestResetPassword -> {
                    mailService.sendPasswordResetEmail(
                        email = event.email,
                        username = event.username,
                        token = event.passwordResetToken,
                        expiresIn = Duration.ofMinutes(event.expiresInMinutes),
                        lang = event.lang
                    )
                }
                is UserEvent.PasswordChanged -> sendPasswordChangedEmail(event)
                is UserEvent.SignedInOnNewDevice -> {
                    // First, because email retries can take a while
                    sendNewSignInPush(event)
                    sendNewSignInEmail(event)
                }
                else -> Unit
            }
        } catch (e: Exception) {
            logger.error("Failed to handle user event {} ({}): {}", event.eventId, event.eventKey, e.javaClass.simpleName)
        }
    }

    // Has its own error handling, so that a failed push can't stop the email
    private fun sendNewSignInPush(event: UserEvent.SignedInOnNewDevice) {
        if (!event.otherDevicesSignedIn) return
        try {
            pushNotificationService.sendNewSignInNotification(event.userId, event.sessionId)
        } catch (e: Exception) {
            logger.error("Failed to send new-sign-in push for event {}: {}", event.eventId, e.javaClass.simpleName)
        }
    }

    private fun sendNewSignInEmail(event: UserEvent.SignedInOnNewDevice) {
        val user = userRepository.findUserEntityById(event.userId)
        if (user == null) {
            logger.warn("New-sign-in email skipped: user {} not found", event.userId)
            return
        }
        mailService.sendNewSignInEmail(
            email = user.email,
            username = "${user.firstName} ${user.lastName}",
            signedInAt = event.occurredAt,
            lang = user.lang
        )
    }

    private fun sendPasswordChangedEmail(event: UserEvent.PasswordChanged) {
        val user = userRepository.findUserEntityById(event.userId)
        if (user == null) {
            logger.warn("Password-changed email skipped: user {} not found", event.userId)
            return
        }
        mailService.sendPasswordChangedEmail(
            email = user.email,
            username = "${user.firstName} ${user.lastName}",
            changedAt = event.occurredAt,
            lang = event.lang ?: user.lang
        )
    }

}
