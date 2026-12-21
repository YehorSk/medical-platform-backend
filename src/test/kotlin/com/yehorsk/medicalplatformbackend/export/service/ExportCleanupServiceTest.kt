package com.yehorsk.medicalplatformbackend.export.service

import com.yehorsk.medicalplatformbackend.auth.database.entity.UserRole
import com.yehorsk.medicalplatformbackend.common.infra.EventPublisher
import com.yehorsk.medicalplatformbackend.common.service.FileStorageService
import com.yehorsk.medicalplatformbackend.export.database.entity.ExportJobEntity
import com.yehorsk.medicalplatformbackend.export.database.entity.ExportStatus
import com.yehorsk.medicalplatformbackend.export.database.repository.ExportJobRepository
import com.yehorsk.medicalplatformbackend.export.service.ExportFixtures.card
import com.yehorsk.medicalplatformbackend.export.service.ExportFixtures.exportJob
import com.yehorsk.medicalplatformbackend.export.service.ExportFixtures.record
import com.yehorsk.medicalplatformbackend.export.service.ExportFixtures.user
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.eq
import org.mockito.Mockito.doThrow
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals

class ExportCleanupServiceTest {

    private val patient = user(UserRole.PATIENT, "patient")
    private val record = record(card(patient), user(UserRole.DOCTOR, "doctor"))

    private val jobs = mock(ExportJobRepository::class.java)
    private val storage = mock(FileStorageService::class.java)

    private val service = ExportCleanupService(
        exportJobRepository = jobs,
        fileStorageService = storage,
        eventPublisher = mock(EventPublisher::class.java),
        transactionTemplate = ExportFixtures.transactionTemplate(),
    )

    // Kotlin rejects the null that Mockito matchers return for non-null parameters, so pass a placeholder;
    // the registered matchers still decide what matches
    private fun expired(vararg list: ExportJobEntity) =
        `when`(jobs.findAllByStatusAndExpiresAtBefore(
            eq(ExportStatus.READY) ?: ExportStatus.READY,
            any(Instant::class.java) ?: Instant.EPOCH
        ))
            .thenReturn(list.toList())

    @Test
    fun `expired export loses its file and is kept as EXPIRED`() {
        val job = exportJob(patient, record, ExportStatus.READY)
        expired(job)

        service.expireOldExports()

        assertEquals(ExportStatus.EXPIRED, job.status)
        verify(storage).deleteExport(job.id!!)
        verify(jobs, never()).delete(any(ExportJobEntity::class.java))
    }

    @Test
    fun `if the file cannot be removed the export stays READY for the next sweep`() {
        val job = exportJob(patient, record, ExportStatus.READY)
        expired(job)
        doThrow(RuntimeException("s3 down")).`when`(storage).deleteExport(job.id!!)

        service.expireOldExports()

        assertEquals(ExportStatus.READY, job.status)
    }
}
