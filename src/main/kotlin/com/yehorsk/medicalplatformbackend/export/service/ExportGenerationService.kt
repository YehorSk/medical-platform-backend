package com.yehorsk.medicalplatformbackend.export.service

import com.yehorsk.medicalplatformbackend.medical_records.database.entity.MedicalRecordStatus
import com.yehorsk.medicalplatformbackend.common.domain.events.export.ExportEvent
import com.yehorsk.medicalplatformbackend.common.domain.type.ExportJobId
import com.yehorsk.medicalplatformbackend.common.infra.EventPublisher
import com.yehorsk.medicalplatformbackend.common.pdf.PdfRenderService
import com.yehorsk.medicalplatformbackend.common.service.FileStorageService
import com.yehorsk.medicalplatformbackend.export.database.entity.ExportJobEntity
import com.yehorsk.medicalplatformbackend.export.database.entity.ExportStatus
import com.yehorsk.medicalplatformbackend.export.database.repository.ExportJobRepository
import com.yehorsk.medicalplatformbackend.export.service.pdf.RecordPdfDocument
import com.yehorsk.medicalplatformbackend.export.service.pdf.ExportPdfModelFactory
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Value
import org.springframework.stereotype.Service
import org.springframework.transaction.support.TransactionTemplate
import java.time.Duration
import java.time.Instant

@Service
class ExportGenerationService(
    private val exportJobRepository: ExportJobRepository,
    private val modelFactory: ExportPdfModelFactory,
    private val pdfRenderService: PdfRenderService,
    private val fileStorageService: FileStorageService,
    private val eventPublisher: EventPublisher,
    private val transactionTemplate: TransactionTemplate,
    @Value("\${medical-platform.exports.ttl:P7D}") private val ttl: Duration,
) {

    private val logger = LoggerFactory.getLogger(javaClass)

    fun generate(exportId: ExportJobId) {
        val prepared = transactionTemplate.execute { prepare(exportId) } ?: return

        var lastError: Exception? = null
        for (attempt in 1..MAX_ATTEMPTS) {
            try {
                val pdf = pdfRenderService.render(
                    prepared.document.template,
                    prepared.document.variables(prepared.generatedAt)
                )
                fileStorageService.uploadExport(exportId, pdf)
                transactionTemplate.executeWithoutResult { markReady(exportId, pdf.size.toLong()) }
                return
            } catch (e: Exception) {
                lastError = e
                logger.warn("Export {} attempt {}/{} failed: {}", exportId, attempt, MAX_ATTEMPTS, e.javaClass.simpleName)
                if (attempt < MAX_ATTEMPTS) Thread.sleep(BACKOFF_MS * (1L shl (attempt - 1)))
            }
        }

        logger.error("Export {} failed after {} attempts ({})", exportId, MAX_ATTEMPTS, lastError?.javaClass?.simpleName)
        val failed = transactionTemplate.execute { markFailed(exportId) } ?: false
        if (failed) runCatching { fileStorageService.deleteExport(exportId) }
    }

    private fun prepare(exportId: ExportJobId): PreparedExport? {
        val job = exportJobRepository.findById(exportId).orElse(null) ?: run {
            logger.warn("Export {} not found, skipping", exportId)
            return null
        }
        if (job.status != ExportStatus.PENDING) {
            logger.debug("Export {} already {}, skipping", exportId, job.status)
            return null
        }
        job.attempts += 1

        // Access may have been revoked since the request
        if (!ExportAccess.stillAllowed(job)) {
            logger.info("Export {} no longer allowed for user {}, marking FAILED", exportId, job.requestedBy.id)
            failJob(job)
            return null
        }

        if (job.medicalRecord.status == MedicalRecordStatus.ENTERED_IN_ERROR) {
            logger.info("Medical record of export {} was entered in error, marking FAILED", exportId)
            failJob(job)
            return null
        }

        val document = modelFactory.recordDocument(job.medicalRecord)
        return PreparedExport(document, modelFactory.formatGeneratedAt(Instant.now()))
    }

    private fun markReady(exportId: ExportJobId, sizeBytes: Long) {
        val job = exportJobRepository.findById(exportId).orElse(null)
        if (job == null || job.status != ExportStatus.PENDING) {
            if (job?.status != ExportStatus.READY) fileStorageService.deleteExport(exportId)
            return
        }
        // Marked as entered in error while the PDF was rendered
        if (job.medicalRecord.status == MedicalRecordStatus.ENTERED_IN_ERROR) {
            fileStorageService.deleteExport(exportId)
            failJob(job)
            return
        }
        val now = Instant.now()
        job.status = ExportStatus.READY
        job.sizeBytes = sizeBytes
        job.completedAt = now
        job.expiresAt = now.plus(ttl)

        replaceOlderCopies(job)
        eventPublisher.publishAfterCommit(ExportEvent.Ready(exportId = exportId, requesterId = job.requestedBy.id!!))
        logger.info("Export {} is READY ({} bytes)", exportId, sizeBytes)
    }

    private fun replaceOlderCopies(job: ExportJobEntity) {
        val older = exportJobRepository
            .findRecordExports(job.requestedBy.id!!, job.medicalRecord.id!!, ExportStatus.READY)
            .filter { it.id != job.id }

        older.forEach { old ->
            try {
                fileStorageService.deleteExport(old.id!!)
                old.status = ExportStatus.REPLACED
                logger.info("Export {} replaced by {}", old.id, job.id)
            } catch (e: Exception) {
                // Stays READY; the expiry cleanup removes the file later
                logger.warn("Could not delete replaced export {}: {}", old.id, e.javaClass.simpleName)
            }
        }
    }

    private fun markFailed(exportId: ExportJobId): Boolean {
        val job = exportJobRepository.findById(exportId).orElse(null) ?: return true
        if (job.status != ExportStatus.PENDING) return false
        failJob(job)
        return true
    }

    private fun failJob(job: ExportJobEntity) {
        job.status = ExportStatus.FAILED
        job.completedAt = Instant.now()
        eventPublisher.publishAfterCommit(ExportEvent.Failed(exportId = job.id!!, requesterId = job.requestedBy.id!!))
    }

    private class PreparedExport(val document: RecordPdfDocument, val generatedAt: String)

    companion object {
        private const val MAX_ATTEMPTS = 3
        private const val BACKOFF_MS = 2_000L
    }
}
