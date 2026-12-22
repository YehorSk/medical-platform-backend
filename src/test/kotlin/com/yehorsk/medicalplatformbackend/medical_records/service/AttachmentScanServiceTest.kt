package com.yehorsk.medicalplatformbackend.medical_records.service

import com.yehorsk.medicalplatformbackend.auth.database.entity.UserRole
import com.yehorsk.medicalplatformbackend.common.infra.EventPublisher
import com.yehorsk.medicalplatformbackend.common.infra.antivirus.ClamAvClient
import com.yehorsk.medicalplatformbackend.common.infra.antivirus.ClamAvException
import com.yehorsk.medicalplatformbackend.common.infra.antivirus.ClamAvUnavailableException
import com.yehorsk.medicalplatformbackend.common.infra.antivirus.ScanResult
import com.yehorsk.medicalplatformbackend.common.service.FileStorageService
import com.yehorsk.medicalplatformbackend.export.service.ExportFixtures
import com.yehorsk.medicalplatformbackend.medical_records.database.entity.AttachmentStatus
import com.yehorsk.medicalplatformbackend.medical_records.database.entity.MedicalRecordAttachmentEntity
import com.yehorsk.medicalplatformbackend.medical_records.database.repository.MedicalRecordAttachmentRepository
import org.mockito.Mockito.mock
import org.mockito.Mockito.mockingDetails
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import java.util.Optional
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class AttachmentScanServiceTest {

    private val doctor = ExportFixtures.user(UserRole.DOCTOR, "doctor")
    private val patient = ExportFixtures.user(UserRole.PATIENT, "patient")
    private val attachment = MedicalRecordAttachmentEntity(
        id = UUID.randomUUID(),
        medicalRecord = ExportFixtures.record(ExportFixtures.card(patient), doctor),
        uploadedBy = doctor,
        originalFilename = "scan.pdf", contentType = "application/pdf", sizeBytes = 4, sha256 = "x",
    )
    private val id = attachment.id!!

    private val attachments = mock(MedicalRecordAttachmentRepository::class.java)
    private val storage = mock(FileStorageService::class.java)
    private val events = mock(EventPublisher::class.java)

    /** Mockito's default answer decides every scan, which avoids null-returning matchers on Kotlin parameters. */
    private fun scanWith(outcome: () -> ScanResult) {
        val clamAv = mock(ClamAvClient::class.java) { outcome() }
        `when`(attachments.findById(id)).thenReturn(Optional.of(attachment))
        `when`(storage.openQuarantine(id)).thenAnswer { mock(it.method.returnType) }
        AttachmentScanService(attachments, storage, clamAv, events).scan(id)
    }

    private fun publishedEvents() = mockingDetails(events).invocations.size

    @Test
    fun `file stays pending while ClamAV is unavailable`() {
        scanWith { throw ClamAvUnavailableException("down") }

        assertEquals(AttachmentStatus.PENDING_SCAN, attachment.status)
        assertEquals(3, attachment.scanAttempts)
        assertNull(attachment.scannedAt)
        verify(attachments).save(attachment)
        verify(storage, never()).promote(id)
        assertEquals(0, publishedEvents())
    }

    @Test
    fun `file fails and the doctor is notified once the total attempts are used up`() {
        attachment.scanAttempts = AttachmentScanService.MAX_TOTAL_ATTEMPTS - 3

        scanWith { throw ClamAvUnavailableException("down") }

        assertEquals(AttachmentStatus.SCAN_FAILED, attachment.status)
        verify(storage, never()).promote(id)
        assertEquals(1, publishedEvents())
    }

    @Test
    fun `other scan errors still fail after one run`() {
        scanWith { throw ClamAvException("scan ERROR") }

        assertEquals(AttachmentStatus.SCAN_FAILED, attachment.status)
        assertEquals(1, publishedEvents())
    }

    @Test
    fun `file that waited for ClamAV becomes available after a clean scan`() {
        attachment.scanAttempts = 6

        scanWith { ScanResult.Clean }

        assertEquals(AttachmentStatus.AVAILABLE, attachment.status)
        verify(storage).promote(id)
    }
}
