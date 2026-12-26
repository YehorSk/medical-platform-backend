package com.yehorsk.medicalplatformbackend.audit_logs.service

import com.yehorsk.medicalplatformbackend.audit_logs.database.model.AuditSubject
import com.yehorsk.medicalplatformbackend.audit_logs.database.model.AuditLogAction
import com.yehorsk.medicalplatformbackend.audit_logs.database.model.AuditLogEntity
import com.yehorsk.medicalplatformbackend.audit_logs.database.model.AuditLogOutcome
import com.yehorsk.medicalplatformbackend.audit_logs.database.repository.AuditLogRepository
import com.yehorsk.medicalplatformbackend.auth.database.entity.UserEntity
import com.yehorsk.medicalplatformbackend.common.domain.type.MedicalCardId
import com.yehorsk.medicalplatformbackend.common.domain.type.UserId
import com.yehorsk.medicalplatformbackend.medical_card.database.entity.MedicalCardEntity
import com.yehorsk.medicalplatformbackend.medical_card.database.repository.MedicalCardRepository
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.annotation.Transactional

@Service
class AuditLogService(
    private val auditLogRepository: AuditLogRepository,
    private val medicalCardRepository: MedicalCardRepository,
    private val clientResolver: AuditClientResolver
) {

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    fun record(
        user: UserEntity,
        medicalCard: MedicalCardEntity,
        action: AuditLogAction,
        subject: AuditSubject,
        outcome: AuditLogOutcome,
        detail: String,
        targetUserId: UserId? = null
    ) {
        save(
            requireNotNull(user.id), requireNotNull(medicalCard.id), action, subject, outcome, detail,
            clientResolver.current(), targetUserId
        )
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    fun recordForPatient(
        userId: UserId,
        patientId: UserId,
        action: AuditLogAction,
        subject: AuditSubject,
        outcome: AuditLogOutcome,
        detail: String,
        client: AuditClient? = null
    ) {
        val medicalCardId = medicalCardRepository.findIdByPatientId(patientId)
        save(userId, medicalCardId, action, subject, outcome, detail, client ?: clientResolver.current())
    }

    private fun save(
        userId: UserId,
        medicalCardId: MedicalCardId?,
        action: AuditLogAction,
        subject: AuditSubject,
        outcome: AuditLogOutcome,
        detail: String,
        client: AuditClient?,
        targetUserId: UserId? = null
    ) {
        auditLogRepository.save(
            AuditLogEntity(
                accessedById = userId,
                medicalCardId = medicalCardId,
                targetUserId = targetUserId,
                action = action,
                subject = subject,
                outcome = outcome,
                detail = detail,
                ipAddress = client?.ipAddress?.take(AuditLogEntity.MAX_IP_LENGTH),
                userAgent = client?.userAgent?.take(AuditLogEntity.MAX_USER_AGENT_LENGTH)
            )
        )
    }
}
