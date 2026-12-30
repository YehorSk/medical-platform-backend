package com.yehorsk.medicalplatformbackend.export.service

import com.yehorsk.medicalplatformbackend.auth.database.entity.UserRole
import com.yehorsk.medicalplatformbackend.common.domain.events.export.ExportEvent
import com.yehorsk.medicalplatformbackend.common.infra.EventPublisher
import com.yehorsk.medicalplatformbackend.common.pdf.PdfRenderService
import com.yehorsk.medicalplatformbackend.common.service.FileStorageService
import com.yehorsk.medicalplatformbackend.export.database.entity.ExportJobEntity
import com.yehorsk.medicalplatformbackend.export.database.entity.ExportStatus
import com.yehorsk.medicalplatformbackend.export.database.repository.ExportJobRepository
import com.yehorsk.medicalplatformbackend.export.service.ExportFixtures.card
import com.yehorsk.medicalplatformbackend.export.service.ExportFixtures.exportJob
import com.yehorsk.medicalplatformbackend.export.service.ExportFixtures.record
import com.yehorsk.medicalplatformbackend.export.service.ExportFixtures.grant
import com.yehorsk.medicalplatformbackend.export.service.ExportFixtures.user
import com.yehorsk.medicalplatformbackend.export.service.pdf.ExportPdfModelFactory
import com.yehorsk.medicalplatformbackend.export.service.pdf.PdfPatientView
import com.yehorsk.medicalplatformbackend.export.service.pdf.PdfRecordView
import com.yehorsk.medicalplatformbackend.export.service.pdf.RecordPdfDocument
import com.yehorsk.medicalplatformbackend.patient_doctor_access.database.entity.AccessStatus
import com.yehorsk.medicalplatformbackend.medical_records.database.entity.MedicalRecordStatus
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyMap
import org.mockito.ArgumentMatchers.anyString
import org.mockito.Mockito.RETURNS_DEFAULTS
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import java.time.Duration
import java.util.Optional
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

class ExportGenerationServiceTest {

    private val patient = user(UserRole.PATIENT, "patient")
    private val doctor = user(UserRole.DOCTOR, "doctor")
    private val card = card(patient)
    private val record = record(card, doctor)

    private val jobs = mock(ExportJobRepository::class.java)
    // formatGeneratedAt takes a non-null Instant, which Mockito matchers cannot stand in for from Kotlin
    private val factory = mock(ExportPdfModelFactory::class.java) { inv ->
        if (inv.method.name == "formatGeneratedAt") "19 Dec 2026, 14:05" else RETURNS_DEFAULTS.answer(inv)
    }
    private val renderer = mock(PdfRenderService::class.java).also {
        `when`(it.render(anyString(), anyMap())).thenReturn(PDF)
    }
    private val storage = mock(FileStorageService::class.java)
    private val events = mock(EventPublisher::class.java)

    private val service = ExportGenerationService(
        exportJobRepository = jobs,
        modelFactory = factory,
        pdfRenderService = renderer,
        fileStorageService = storage,
        eventPublisher = events,
        transactionTemplate = ExportFixtures.transactionTemplate(),
        ttl = Duration.ofDays(7),
    )

    private val document = RecordPdfDocument(
        recordId = record.id.toString(),
        patient = PdfPatientView("Peter Test", "PT", null),
        record = PdfRecordView(
            title = "Visit", typeLabel = "Visit", typeKey = "visit", dateCaption = "Visit date",
            date = "12 Dec 2026", time = "10:30", correctedAt = null, doctorName = "MUDr. Test",
            doctorSpecialization = null, diagnosis = "", description = "", recommendations = "",
            bodyPartLabels = emptyList(), frontSchemaSvg = null, backSchemaSvg = null, attachments = emptyList(),
        ),
    )

    @Test
    fun `a waiting export fails when its record was entered in error`() {
        val job = exportJob(patient, record, ExportStatus.PENDING)
        `when`(jobs.findById(job.id!!)).thenReturn(Optional.of(job))
        record.status = MedicalRecordStatus.ENTERED_IN_ERROR

        service.generate(job.id!!)

        assertEquals(ExportStatus.FAILED, job.status)
        verify(renderer, never()).render(anyString(), anyMap())
    }

    @Test
    fun `an export fails when its record is entered in error during rendering`() {
        val job = exportJob(patient, record, ExportStatus.PENDING)
        `when`(jobs.findById(job.id!!)).thenReturn(Optional.of(job))
        `when`(factory.recordDocument(record)).thenReturn(document)
        `when`(renderer.render(anyString(), anyMap())).thenAnswer {
            record.status = MedicalRecordStatus.ENTERED_IN_ERROR
            PDF
        }

        service.generate(job.id!!)

        assertEquals(ExportStatus.FAILED, job.status)
        verify(storage).deleteExport(job.id!!)
    }

    @Test
    fun `repeat request renders again and replaces the older ready copy`() {
        val older = exportJob(patient, record, ExportStatus.READY)
        val job = exportJob(patient, record, ExportStatus.PENDING)
        `when`(jobs.findById(job.id!!)).thenReturn(Optional.of(job))
        `when`(factory.recordDocument(record)).thenReturn(document)
        `when`(jobs.findRecordExports(patient.id!!, record.id!!, ExportStatus.READY)).thenReturn(listOf(older, job))

        service.generate(job.id!!)

        assertEquals(ExportStatus.READY, job.status)
        assertEquals(PDF.size.toLong(), job.sizeBytes)
        assertNotNull(job.expiresAt)
        verify(storage).uploadExport(job.id!!, PDF)
        verify(storage).deleteExport(older.id!!)
        assertEquals(ExportStatus.REPLACED, older.status)
        verify(jobs, never()).delete(any(ExportJobEntity::class.java))
        verify(events).publishAfterCommit(ExportEvent.Ready(exportId = job.id!!, requesterId = patient.id!!))
    }

    @Test
    fun `a duplicate message for a finished job does nothing`() {
        val job = exportJob(patient, record, ExportStatus.READY)
        `when`(jobs.findById(job.id!!)).thenReturn(Optional.of(job))

        service.generate(job.id!!)

        verify(renderer, never()).render(anyString(), anyMap())
        verify(storage, never()).deleteExport(job.id!!)
    }

    @Test
    fun `a job requested by a doctor is failed without rendering`() {
        grant(card, doctor, AccessStatus.APPROVED)
        val job = exportJob(doctor, record, ExportStatus.PENDING)
        `when`(jobs.findById(job.id!!)).thenReturn(Optional.of(job))

        service.generate(job.id!!)

        assertEquals(ExportStatus.FAILED, job.status)
        verify(renderer, never()).render(anyString(), anyMap())
        verify(events).publishAfterCommit(ExportEvent.Failed(exportId = job.id!!, requesterId = doctor.id!!))
    }

    @Test
    fun `missing job is skipped`() {
        val id = UUID.randomUUID()
        `when`(jobs.findById(id)).thenReturn(Optional.empty())

        service.generate(id)

        verify(renderer, never()).render(anyString(), anyMap())
    }

    companion object {
        private val PDF = "%PDF-1.7 test".toByteArray()
    }
}
