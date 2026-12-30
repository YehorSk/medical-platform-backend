package com.yehorsk.medicalplatformbackend.export.service

import com.yehorsk.medicalplatformbackend.medical_records.database.entity.MedicalRecordStatus
import com.yehorsk.medicalplatformbackend.medical_records.exceptions.types.MedicalRecordEnteredInErrorException
import com.yehorsk.medicalplatformbackend.common.i18n.localized
import com.yehorsk.medicalplatformbackend.audit_logs.database.model.AuditSubject
import com.yehorsk.medicalplatformbackend.audit_logs.database.model.AuditLogAction
import com.yehorsk.medicalplatformbackend.audit_logs.database.model.AuditLogOutcome
import com.yehorsk.medicalplatformbackend.audit_logs.service.AuditLogService
import com.yehorsk.medicalplatformbackend.auth.database.entity.UserEntity
import com.yehorsk.medicalplatformbackend.auth.service.dto.response.PagedResponseDto
import com.yehorsk.medicalplatformbackend.common.domain.events.export.ExportEvent
import com.yehorsk.medicalplatformbackend.common.domain.type.ExportJobId
import com.yehorsk.medicalplatformbackend.common.infra.EventPublisher
import com.yehorsk.medicalplatformbackend.common.security.CurrentUserProvider
import com.yehorsk.medicalplatformbackend.common.service.FileStorageService
import com.yehorsk.medicalplatformbackend.export.database.entity.ExportJobEntity
import com.yehorsk.medicalplatformbackend.export.database.entity.ExportStatus
import com.yehorsk.medicalplatformbackend.export.database.repository.ExportJobRepository
import com.yehorsk.medicalplatformbackend.export.exceptions.types.ExportNotFoundException
import com.yehorsk.medicalplatformbackend.export.exceptions.types.ExportNotReadyException
import com.yehorsk.medicalplatformbackend.export.exceptions.types.ExportTargetNotFoundException
import com.yehorsk.medicalplatformbackend.export.exceptions.types.InvalidExportRequestException
import com.yehorsk.medicalplatformbackend.export.exceptions.types.TooManyPendingExportsException
import com.yehorsk.medicalplatformbackend.export.service.dto.CreateExportRequestDto
import com.yehorsk.medicalplatformbackend.export.service.dto.ExportJobResponseDto
import com.yehorsk.medicalplatformbackend.export.service.dto.toResponseDto
import com.yehorsk.medicalplatformbackend.medical_records.database.repository.MedicalRecordRepository
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Value
import org.springframework.data.domain.PageRequest
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.io.InputStream
import java.time.Instant

data class ExportRequestResult(val export: ExportJobResponseDto, val created: Boolean)

class ExportDownload(val filename: String, val sizeBytes: Long?, val content: InputStream)

/**
 * The API side of PDF exports: create a job, list/get/delete own jobs, download a READY file.
 * Rendering happens in [ExportGenerationService] on the export.generate queue.
 */
@Service
class ExportService(
    private val exportJobRepository: ExportJobRepository,
    private val medicalRecordRepository: MedicalRecordRepository,
    private val currentUserProvider: CurrentUserProvider,
    private val auditLogService: AuditLogService,
    private val fileStorageService: FileStorageService,
    private val eventPublisher: EventPublisher,
    @Value("\${medical-platform.exports.max-pending-per-user:3}") private val maxPendingPerUser: Int,
) {

    private val logger = LoggerFactory.getLogger(javaClass)

    @Transactional
    fun requestExport(request: CreateExportRequestDto): ExportRequestResult {
        val user = currentUserProvider.getCurrentUserEntity()
        val recordId = request.recordId!!
        val record = medicalRecordRepository.findById(recordId).orElse(null) ?: throw ExportTargetNotFoundException()
        val card = record.medicalCard

        if (!ExportAccess.canExport(user, card)) {
            auditLogService.record(
                user, card, AuditLogAction.EXPORT_REQUESTED, AuditSubject.PDF_EXPORT, AuditLogOutcome.DENIED,
                "Attempted to export medical record $recordId without access"
            )
            throw ExportTargetNotFoundException()
        }

        if (record.status == MedicalRecordStatus.ENTERED_IN_ERROR) {
            auditLogService.record(
                user, card, AuditLogAction.EXPORT_REQUESTED, AuditSubject.PDF_EXPORT, AuditLogOutcome.FAILED,
                "Attempted to export medical record $recordId, which was entered in error"
            )
            throw MedicalRecordEnteredInErrorException()
        }

        exportJobRepository.findRecordExports(user.id!!, recordId, ExportStatus.PENDING).firstOrNull()
            ?.let { return ExportRequestResult(it.toResponseDto(), created = false) }

        if (exportJobRepository.countByRequestedByIdAndStatus(user.id!!, ExportStatus.PENDING) >= maxPendingPerUser) {
            throw TooManyPendingExportsException(maxPendingPerUser)
        }

        // Flush now: a failed insert must fail before the SUCCESS audit row (written in its own transaction)
        val job = exportJobRepository.saveAndFlush(
            ExportJobEntity(
                requestedBy = user,
                medicalCard = card,
                medicalRecord = record,
            )
        )
        auditLogService.record(
            user, card, AuditLogAction.EXPORT_REQUESTED, AuditSubject.PDF_EXPORT, AuditLogOutcome.SUCCESS,
            "Requested PDF export ${job.id} of medical record $recordId"
        )

        eventPublisher.publishAfterCommit(ExportEvent.Requested(exportId = job.id!!))
        logger.info("Export {} of medical record {} requested by user {}", job.id, recordId, user.id)
        return ExportRequestResult(job.toResponseDto(), created = true)
    }

    @Transactional(readOnly = true)
    fun getMyExports(page: Int, size: Int): PagedResponseDto<ExportJobResponseDto> {
        if (page < 0 || size !in 1..MAX_PAGE_SIZE) {
            throw InvalidExportRequestException(localized("error.export.invalid-page", MAX_PAGE_SIZE))
        }
        val userId = currentUserProvider.getCurrentUserEntity().id!!
        val result = exportJobRepository.findAllByRequestedByIdAndStatusInOrderByCreatedAtDesc(
            userId, ExportStatus.VISIBLE, PageRequest.of(page, size)
        )
        return PagedResponseDto(
            content = result.content.map { it.toResponseDto() },
            page = result.number,
            size = result.size,
            hasNext = result.hasNext(),
            totalElements = result.totalElements,
            totalPages = result.totalPages,
        )
    }

    @Transactional(readOnly = true)
    fun getMyExport(exportId: ExportJobId): ExportJobResponseDto =
        ownJob(currentUserProvider.getCurrentUserEntity(), exportId).toResponseDto()

    @Transactional(readOnly = true)
    fun download(exportId: ExportJobId): ExportDownload {
        val user = currentUserProvider.getCurrentUserEntity()
        val job = ownJob(user, exportId)

        if (!ExportAccess.stillAllowed(job)) {
            auditLogService.record(
                user, job.medicalCard, AuditLogAction.EXPORT_DOWNLOADED, AuditSubject.PDF_EXPORT, AuditLogOutcome.DENIED,
                "Attempted to download PDF export $exportId without access"
            )
            throw ExportNotFoundException()
        }
        if (!job.isDownloadable(Instant.now())) {
            auditLogService.record(
                user, job.medicalCard, AuditLogAction.EXPORT_DOWNLOADED, AuditSubject.PDF_EXPORT, AuditLogOutcome.FAILED,
                "Attempted to download PDF export $exportId with status ${job.status}"
            )
            throw ExportNotReadyException(job.status.name)
        }

        val content = fileStorageService.downloadExport(exportId)
        auditLogService.record(
            user, job.medicalCard, AuditLogAction.EXPORT_DOWNLOADED, AuditSubject.PDF_EXPORT, AuditLogOutcome.SUCCESS,
            "Downloaded PDF export $exportId"
        )
        return ExportDownload(
            filename = "medical-record-${job.medicalRecord.id}.pdf",
            sizeBytes = job.sizeBytes,
            content = content,
        )
    }

    @Transactional
    fun delete(exportId: ExportJobId) {
        val user = currentUserProvider.getCurrentUserEntity()
        val job = ownJob(user, exportId)
        if (job.status == ExportStatus.READY) fileStorageService.deleteExport(exportId)
        job.status = ExportStatus.DELETED
        auditLogService.record(
            user, job.medicalCard, AuditLogAction.DELETE, AuditSubject.PDF_EXPORT, AuditLogOutcome.SUCCESS,
            "Deleted PDF export $exportId"
        )
    }

    private fun ownJob(user: UserEntity, exportId: ExportJobId): ExportJobEntity {
        val job = exportJobRepository.findById(exportId).orElse(null)
            ?.takeIf { it.status in ExportStatus.VISIBLE }
            ?: throw ExportNotFoundException()
        if (job.requestedBy.id != user.id) {
            auditLogService.record(
                user, job.medicalCard, AuditLogAction.READ, AuditSubject.PDF_EXPORT, AuditLogOutcome.DENIED,
                "Attempted to access PDF export $exportId of another user"
            )
            throw ExportNotFoundException()
        }
        return job
    }

    companion object {
        private const val MAX_PAGE_SIZE = 50
    }
}
