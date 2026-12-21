package com.yehorsk.medicalplatformbackend.notification.infra

import com.yehorsk.medicalplatformbackend.common.domain.events.export.ExportEvent
import com.yehorsk.medicalplatformbackend.common.infra.MessageQueues
import com.yehorsk.medicalplatformbackend.notification.service.PushNotificationService
import org.slf4j.LoggerFactory
import org.springframework.amqp.rabbit.annotation.RabbitListener
import org.springframework.stereotype.Component

@Component
class NotificationExportEventListener(
    private val pushNotificationService: PushNotificationService
) {

    private val logger = LoggerFactory.getLogger(javaClass)

    @RabbitListener(queues = [MessageQueues.NOTIFICATION_EXPORT_EVENTS])
    fun handleExportEvent(event: ExportEvent) {
        // Never rethrow: RabbitMQ would requeue the event and resend the push in an endless loop.
        // Failed devices are already retried by PushNotificationService.
        try {
            when (event) {
                is ExportEvent.Ready ->
                    pushNotificationService.sendExportReadyNotification(event.requesterId, event.exportId)

                is ExportEvent.Failed ->
                    pushNotificationService.sendExportFailedNotification(event.requesterId, event.exportId)

                // Not routed to this queue; the export worker handles it
                is ExportEvent.Requested -> Unit
            }
        } catch (e: Exception) {
            logger.error("Failed to send push notification for event {}", event.eventId, e)
        }
    }
}
