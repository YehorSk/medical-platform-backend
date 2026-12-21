package com.yehorsk.medicalplatformbackend.export.infra

import com.yehorsk.medicalplatformbackend.common.domain.events.export.ExportEvent
import com.yehorsk.medicalplatformbackend.common.infra.MessageQueues
import com.yehorsk.medicalplatformbackend.export.service.ExportGenerationService
import org.slf4j.LoggerFactory
import org.springframework.amqp.rabbit.annotation.RabbitListener
import org.springframework.stereotype.Component

@Component
class ExportEventListener(
    private val exportGenerationService: ExportGenerationService
) {

    private val logger = LoggerFactory.getLogger(javaClass)

    // concurrency = how many PDFs render at once; the rest wait in the queue
    @RabbitListener(
        queues = [MessageQueues.EXPORT_GENERATE],
        concurrency = "\${medical-platform.exports.worker-concurrency:2}"
    )
    fun handleExportEvent(event: ExportEvent) {
        // Never rethrow: RabbitMQ would requeue the message in a tight loop.
        // Retries happen in ExportGenerationService; stuck jobs are picked up by ExportCleanupService.
        try {
            when (event) {
                is ExportEvent.Requested -> exportGenerationService.generate(event.exportId)
                else -> logger.debug("Ignoring {} on {}", event.eventKey, MessageQueues.EXPORT_GENERATE)
            }
        } catch (e: Exception) {
            logger.error("Failed to process export event {}", event.eventId, e)
        }
    }
}
