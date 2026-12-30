package com.yehorsk.medicalplatformbackend.medical_records.service

import com.yehorsk.medicalplatformbackend.audit_logs.database.model.AuditLogAction
import com.yehorsk.medicalplatformbackend.audit_logs.database.model.AuditLogOutcome
import com.yehorsk.medicalplatformbackend.audit_logs.database.model.AuditSubject
import com.yehorsk.medicalplatformbackend.audit_logs.service.AuditLogService
import com.yehorsk.medicalplatformbackend.auth.database.entity.UserEntity
import com.yehorsk.medicalplatformbackend.common.domain.events.medical_record.MedicalRecordEvent
import com.yehorsk.medicalplatformbackend.common.domain.type.MedicalRecordId
import com.yehorsk.medicalplatformbackend.common.infra.EventPublisher
import com.yehorsk.medicalplatformbackend.common.security.CurrentUserProvider
import com.yehorsk.medicalplatformbackend.medical_records.database.entity.MedicalRecordEntity
import com.yehorsk.medicalplatformbackend.medical_records.database.entity.MedicalRecordStatus
import com.yehorsk.medicalplatformbackend.medical_records.database.entity.MedicalRecordVersionEntity
import com.yehorsk.medicalplatformbackend.medical_records.database.repository.MedicalRecordRepository
import com.yehorsk.medicalplatformbackend.medical_records.database.repository.MedicalRecordVersionRepository
import com.yehorsk.medicalplatformbackend.medical_records.exceptions.types.MedicalRecordEnteredInErrorException
import com.yehorsk.medicalplatformbackend.medical_records.exceptions.types.MedicalRecordNotChangedException
import com.yehorsk.medicalplatformbackend.medical_records.exceptions.types.MedicalRecordNotFoundException
import com.yehorsk.medicalplatformbackend.medical_records.exceptions.types.MedicalRecordVersionConflictException
import com.yehorsk.medicalplatformbackend.medical_records.exceptions.types.MedicalRecordVersionNotFoundException
import com.yehorsk.medicalplatformbackend.medical_records.mappers.toBodyPartSelection
import com.yehorsk.medicalplatformbackend.medical_records.service.dto.request.CorrectMedicalRecordRequestDto
import com.yehorsk.medicalplatformbackend.medical_records.service.dto.request.MarkEnteredInErrorRequestDto
import com.yehorsk.medicalplatformbackend.medical_records.service.dto.response.MedicalRecordStateDto
import com.yehorsk.medicalplatformbackend.medical_records.service.dto.response.MedicalRecordVersionDetailsDto
import com.yehorsk.medicalplatformbackend.medical_records.service.dto.response.MedicalRecordVersionSummaryDto
import org.slf4j.LoggerFactory
import org.springframework.security.access.prepost.PreAuthorize
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Instant

/**
 * Medical records are never overwritten or deleted: a correction keeps the old version,
 * and a wrong record is marked as entered in error. The reasons are medical content: never log or audit them.
 */
@Service
class MedicalRecordCorrectionService(
    private val medicalRecordRepository: MedicalRecordRepository,
    private val versionRepository: MedicalRecordVersionRepository,
    private val attachmentService: MedicalRecordAttachmentService,
    private val currentUserProvider: CurrentUserProvider,
    private val auditLogService: AuditLogService,
    private val eventPublisher: EventPublisher,
) {

    private val logger = LoggerFactory.getLogger(javaClass)

    @Transactional
    @PreAuthorize("hasRole('DOCTOR')")
    fun correct(recordId: MedicalRecordId, request: CorrectMedicalRecordRequestDto): MedicalRecordStateDto {
        val doctor = currentUserProvider.getCurrentUserEntity()
        val record = lockForChange(doctor, recordId, request.expectedVersion!!, AuditLogAction.UPDATE, "correct")

        val bodyParts = request.bodyParts!!.map { it.toBodyPartSelection() }.toMutableSet()
        val changed = listOfNotNull(
            "title".takeIf { record.title != request.title },
            "type".takeIf { record.type != request.type },
            "diagnosis".takeIf { record.diagnosis != request.diagnosis },
            "description".takeIf { record.description != request.description },
            "recommendations".takeIf { record.recommendations != request.recommendations },
            "bodyParts".takeIf { record.bodyParts != bodyParts },
        )
        if (changed.isEmpty()) throw MedicalRecordNotChangedException()

        val now = Instant.now()
        versionRepository.save(
            MedicalRecordVersionEntity(
                medicalRecord = record,
                versionNumber = record.versionNumber,
                title = record.title,
                type = record.type,
                diagnosis = record.diagnosis,
                description = record.description,
                recommendations = record.recommendations,
                bodyParts = record.bodyParts.toSet(),
                replacedBy = doctor,
                replacedAt = now,
                reason = request.reason!!.trim(),
            )
        )

        record.title = request.title!!
        record.type = request.type!!
        record.diagnosis = request.diagnosis!!
        record.description = request.description!!
        record.recommendations = request.recommendations!!
        record.bodyParts = bodyParts
        record.versionNumber += 1
        record.correctedAt = now

        medicalRecordRepository.flush()
        auditLogService.record(
            doctor, record.medicalCard, AuditLogAction.UPDATE, AuditSubject.MEDICAL_RECORD, AuditLogOutcome.SUCCESS,
            "Corrected medical record $recordId to version ${record.versionNumber}: ${changed.joinToString()}"
        )
        record.medicalCard.patient?.id?.let { patientId ->
            eventPublisher.publishAfterCommit(MedicalRecordEvent.Corrected(medicalRecordId = recordId, patientId = patientId))
        }
        logger.info("Doctor {} corrected medical record {} to version {}", doctor.id, recordId, record.versionNumber)
        return record.toState()
    }

    @Transactional
    @PreAuthorize("hasRole('DOCTOR')")
    fun markEnteredInError(recordId: MedicalRecordId, request: MarkEnteredInErrorRequestDto): MedicalRecordStateDto {
        val doctor = currentUserProvider.getCurrentUserEntity()
        val record = lockForChange(
            doctor, recordId, request.expectedVersion!!, AuditLogAction.DELETE, "mark as entered in error"
        )

        record.status = MedicalRecordStatus.ENTERED_IN_ERROR
        record.enteredInErrorAt = Instant.now()
        record.errorReason = request.reason!!.trim()
        record.originalAppointment = record.appointment
        record.appointment = null

        medicalRecordRepository.flush()
        auditLogService.record(
            doctor, record.medicalCard, AuditLogAction.DELETE, AuditSubject.MEDICAL_RECORD, AuditLogOutcome.SUCCESS,
            "Marked medical record $recordId as entered in error"
        )
        record.medicalCard.patient?.id?.let { patientId ->
            eventPublisher.publishAfterCommit(
                MedicalRecordEvent.EnteredInError(medicalRecordId = recordId, patientId = patientId)
            )
        }
        logger.info("Doctor {} marked medical record {} as entered in error", doctor.id, recordId)
        return record.toState()
    }

    @Transactional(readOnly = true)
    @PreAuthorize("hasAnyRole('PATIENT', 'DOCTOR')")
    fun getVersions(recordId: MedicalRecordId): List<MedicalRecordVersionSummaryDto> {
        val (user, record) = openForReading(recordId)
        val replaced = versionRepository.findAllByMedicalRecordIdOrderByVersionNumberAsc(recordId)

        val versions = (1..record.versionNumber).map { number ->
            summary(record, number, correction = replaced.firstOrNull { it.versionNumber == number - 1 })
        }
        audit(user, record, "Listed versions of medical record $recordId")
        return versions.reversed()
    }

    @Transactional(readOnly = true)
    @PreAuthorize("hasAnyRole('PATIENT', 'DOCTOR')")
    fun getVersion(recordId: MedicalRecordId, versionNumber: Int): MedicalRecordVersionDetailsDto {
        val (user, record) = openForReading(recordId)
        if (versionNumber !in 1..record.versionNumber) throw MedicalRecordVersionNotFoundException()

        val correction = if (versionNumber > 1) {
            versionRepository.findByMedicalRecordIdAndVersionNumber(recordId, versionNumber - 1)
        } else null
        val summary = summary(record, versionNumber, correction)

        val details = if (summary.current) {
            MedicalRecordVersionDetailsDto(
                version = summary, title = record.title, type = record.type, diagnosis = record.diagnosis,
                description = record.description, recommendations = record.recommendations,
                bodyParts = record.bodyParts.toList(),
            )
        } else {
            val old = versionRepository.findByMedicalRecordIdAndVersionNumber(recordId, versionNumber)
                ?: throw MedicalRecordVersionNotFoundException()
            MedicalRecordVersionDetailsDto(
                version = summary, title = old.title, type = old.type, diagnosis = old.diagnosis,
                description = old.description, recommendations = old.recommendations,
                bodyParts = old.bodyParts.toList(),
            )
        }
        audit(user, record, "Viewed version $versionNumber of medical record $recordId")
        return details
    }

    private fun lockForChange(
        doctor: UserEntity,
        recordId: MedicalRecordId,
        expectedVersion: Int,
        action: AuditLogAction,
        what: String,
    ): MedicalRecordEntity {
        val record = medicalRecordRepository.findForUpdate(recordId) ?: throw MedicalRecordNotFoundException()
        if (!record.canBeChangedBy(doctor.id!!)) {
            auditLogService.record(
                doctor, record.medicalCard, action, AuditSubject.MEDICAL_RECORD, AuditLogOutcome.DENIED,
                "Attempted to $what medical record $recordId without access"
            )
            throw MedicalRecordNotFoundException()
        }
        if (record.status == MedicalRecordStatus.ENTERED_IN_ERROR) throw MedicalRecordEnteredInErrorException()
        if (record.versionNumber != expectedVersion) throw MedicalRecordVersionConflictException()
        return record
    }

    private fun openForReading(recordId: MedicalRecordId): Pair<UserEntity, MedicalRecordEntity> {
        val user = currentUserProvider.getCurrentUserEntity()
        val record = medicalRecordRepository.findById(recordId).orElseThrow { MedicalRecordNotFoundException() }
        attachmentService.checkCanView(user, record)
        return user to record
    }

    private fun audit(user: UserEntity, record: MedicalRecordEntity, detail: String) = auditLogService.record(
        user, record.medicalCard, AuditLogAction.READ, AuditSubject.MEDICAL_RECORD, AuditLogOutcome.SUCCESS, detail
    )

    private fun summary(record: MedicalRecordEntity, number: Int, correction: MedicalRecordVersionEntity?): MedicalRecordVersionSummaryDto {
        val author = correction?.replacedBy ?: record.doctor
        return MedicalRecordVersionSummaryDto(
            number = number,
            current = number == record.versionNumber,
            createdAt = correction?.replacedAt ?: record.createdAt,
            doctorId = author.id!!,
            doctorName = author.displayName(),
            reason = correction?.reason,
        )
    }

    private fun MedicalRecordEntity.toState() = MedicalRecordStateDto(
        id = id!!, version = versionNumber, status = status, correctedAt = correctedAt
    )
}
