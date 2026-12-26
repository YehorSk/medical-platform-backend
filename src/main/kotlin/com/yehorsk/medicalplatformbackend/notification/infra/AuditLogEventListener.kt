package com.yehorsk.medicalplatformbackend.notification.infra

import com.yehorsk.medicalplatformbackend.auth.database.repository.UserRepository
import com.yehorsk.medicalplatformbackend.common.domain.events.audit.AuditLogEvent
import com.yehorsk.medicalplatformbackend.common.infra.MessageQueues
import com.yehorsk.medicalplatformbackend.common.service.MailService
import org.slf4j.LoggerFactory
import org.springframework.amqp.rabbit.annotation.RabbitListener
import org.springframework.stereotype.Component

@Component
class AuditLogEventListener(
    private val mailService: MailService,
    private val userRepository: UserRepository
) {

    private val logger = LoggerFactory.getLogger(javaClass)

    @RabbitListener(queues = [MessageQueues.NOTIFICATION_AUDIT_LOG_EVENTS])
    fun handle(event: AuditLogEvent) {
        when (event) {
            is AuditLogEvent.MedicalCardAccessed -> sendMedicalCardAccessedEmail(event)
        }
    }

    private fun sendMedicalCardAccessedEmail(event: AuditLogEvent.MedicalCardAccessed) {
        try {
            val patient = userRepository.findUserEntityById(event.patientId)
            val doctor = userRepository.findUserEntityById(event.doctorId)
            if (patient == null || doctor == null) {
                logger.warn(
                    "Medical-card-accessed email skipped: patient {} or doctor {} not found",
                    event.patientId, event.doctorId
                )
                return
            }
            mailService.sendMedicalCardAccessedEmail(
                email = patient.email,
                username = "${patient.firstName} ${patient.lastName}".trim(),
                doctorUsername = "${doctor.firstName} ${doctor.lastName}".trim(),
                lang = patient.lang
            )
        } catch (e: Exception) {
            // Only the error type: mail errors can contain the recipient's address
            logger.error(
                "Failed to send medical-card-accessed email for patient {} (doctor {}): {}",
                event.patientId, event.doctorId, e.javaClass.simpleName
            )
        }
    }
}
