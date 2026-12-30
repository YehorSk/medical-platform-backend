package com.yehorsk.medicalplatformbackend.notification.infra

import com.yehorsk.medicalplatformbackend.common.domain.events.medical_record.MedicalRecordEvent
import com.yehorsk.medicalplatformbackend.common.infra.MessageQueues
import com.yehorsk.medicalplatformbackend.notification.service.PushNotificationService
import org.slf4j.LoggerFactory
import org.springframework.amqp.rabbit.annotation.RabbitListener
import org.springframework.stereotype.Component

@Component
class NotificationMedicalRecordEventListener(
    private val pushNotificationService: PushNotificationService
) {

    private val logger = LoggerFactory.getLogger(javaClass)

    @RabbitListener(queues = [MessageQueues.NOTIFICATION_MEDICAL_RECORD_EVENTS])
    fun handleMedicalRecordEvent(event: MedicalRecordEvent) {
        // Never rethrow: RabbitMQ would requeue the event and resend the push in an endless loop.
        // Failed devices are already retried by PushNotificationService.
        try {
            when (event) {
                is MedicalRecordEvent.Corrected ->
                    pushNotificationService.sendMedicalRecordCorrectedNotification(event.patientId, event.medicalRecordId)

                is MedicalRecordEvent.EnteredInError ->
                    pushNotificationService.sendMedicalRecordEnteredInErrorNotification(event.patientId, event.medicalRecordId)
            }
        } catch (e: Exception) {
            logger.error("Failed to send push notification for event {}", event.eventId, e)
        }
    }
}
