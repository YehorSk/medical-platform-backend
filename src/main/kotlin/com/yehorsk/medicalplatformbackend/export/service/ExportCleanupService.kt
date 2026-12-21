package com.yehorsk.medicalplatformbackend.export.service

import com.yehorsk.medicalplatformbackend.common.domain.events.export.ExportEvent
import com.yehorsk.medicalplatformbackend.common.infra.EventPublisher
import com.yehorsk.medicalplatformbackend.common.service.FileStorageService
import com.yehorsk.medicalplatformbackend.export.database.entity.ExportStatus
import com.yehorsk.medicalplatformbackend.export.database.repository.ExportJobRepository
import org.slf4j.LoggerFactory
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Service
import org.springframework.transaction.support.TransactionTemplate
import java.time.Duration
import java.time.Instant

@Service
class ExportCleanupService(
    private val exportJobRepository: ExportJobRepository,
    private val fileStorageService: FileStorageService,
    private val eventPublisher: EventPublisher,
    private val transactionTemplate: TransactionTemplate,
) {

    private val logger = LoggerFactory.getLogger(javaClass)

    @Scheduled(fixedDelay = SWEEP_INTERVAL_MS, initialDelay = SWEEP_INTERVAL_MS)
    fun sweep() {
        runStep("stale pending") { handleStalePending() }
        runStep("expired") { expireOldExports() }
    }

    fun handleStalePending() = transactionTemplate.executeWithoutResult {
        val stale = exportJobRepository.findAllByStatusAndCreatedAtBefore(ExportStatus.PENDING, Instant.now().minus(STALE_AFTER))
        stale.forEach { job ->
            if (job.attempts >= MAX_RUNS) {
                job.status = ExportStatus.FAILED
                job.completedAt = Instant.now()
                eventPublisher.publishAfterCommit(ExportEvent.Failed(exportId = job.id!!, requesterId = job.requestedBy.id!!))
                logger.warn("Export {} stuck after {} runs, marked FAILED", job.id, job.attempts)
            } else {
                eventPublisher.publishAfterCommit(ExportEvent.Requested(exportId = job.id!!))
                logger.info("Re-queuing export {} stuck in PENDING", job.id)
            }
        }
    }

    /** READY exports past expiresAt: the PDF is removed from S3 and the row kept as EXPIRED. */
    fun expireOldExports() = transactionTemplate.executeWithoutResult {
        exportJobRepository.findAllByStatusAndExpiresAtBefore(ExportStatus.READY, Instant.now()).forEach { job ->
            try {
                fileStorageService.deleteExport(job.id!!)
                job.status = ExportStatus.EXPIRED
                logger.info("Export {} expired, file removed", job.id)
            } catch (e: Exception) {
                // Stays READY (and not downloadable, it is past expiresAt); the next sweep tries again
                logger.warn("Could not remove expired export {}: {}", job.id, e.javaClass.simpleName)
            }
        }
    }

    private fun runStep(name: String, step: () -> Unit) {
        try {
            step()
        } catch (e: Exception) {
            logger.error("Export cleanup step '{}' failed", name, e)
        }
    }

    companion object {
        private const val SWEEP_INTERVAL_MS = 5 * 60 * 1000L
        private const val MAX_RUNS = 3
        private val STALE_AFTER: Duration = Duration.ofMinutes(10)
    }
}
