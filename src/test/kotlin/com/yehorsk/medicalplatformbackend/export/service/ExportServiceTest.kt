package com.yehorsk.medicalplatformbackend.export.service

import com.yehorsk.medicalplatformbackend.audit_logs.database.model.AuditSubject
import com.yehorsk.medicalplatformbackend.audit_logs.database.model.AuditLogAction
import com.yehorsk.medicalplatformbackend.audit_logs.database.model.AuditLogOutcome
import com.yehorsk.medicalplatformbackend.audit_logs.service.AuditLogService
import com.yehorsk.medicalplatformbackend.auth.database.entity.UserEntity
import com.yehorsk.medicalplatformbackend.auth.database.entity.UserRole
import com.yehorsk.medicalplatformbackend.common.domain.events.export.ExportEvent
import com.yehorsk.medicalplatformbackend.common.infra.EventPublisher
import com.yehorsk.medicalplatformbackend.common.security.CurrentUserProvider
import com.yehorsk.medicalplatformbackend.common.service.FileStorageService
import com.yehorsk.medicalplatformbackend.export.database.entity.ExportJobEntity
import com.yehorsk.medicalplatformbackend.export.database.entity.ExportStatus
import com.yehorsk.medicalplatformbackend.export.database.repository.ExportJobRepository
import com.yehorsk.medicalplatformbackend.export.exceptions.types.ExportNotFoundException
import com.yehorsk.medicalplatformbackend.export.exceptions.types.ExportTargetNotFoundException
import com.yehorsk.medicalplatformbackend.export.exceptions.types.TooManyPendingExportsException
import com.yehorsk.medicalplatformbackend.export.service.ExportFixtures.card
import com.yehorsk.medicalplatformbackend.export.service.ExportFixtures.exportJob
import com.yehorsk.medicalplatformbackend.export.service.ExportFixtures.grant
import com.yehorsk.medicalplatformbackend.export.service.ExportFixtures.record
import com.yehorsk.medicalplatformbackend.export.service.ExportFixtures.user
import com.yehorsk.medicalplatformbackend.export.service.dto.CreateExportRequestDto
import com.yehorsk.medicalplatformbackend.medical_records.database.repository.MedicalRecordRepository
import com.yehorsk.medicalplatformbackend.patient_doctor_access.database.entity.AccessStatus
import com.yehorsk.medicalplatformbackend.medical_records.database.entity.MedicalRecordStatus
import com.yehorsk.medicalplatformbackend.medical_records.exceptions.types.MedicalRecordEnteredInErrorException
import org.mockito.ArgumentMatchers.any
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.springframework.data.domain.PageImpl
import org.springframework.data.domain.PageRequest
import java.util.Optional
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ExportServiceTest {

    private val patient = user(UserRole.PATIENT, "patient")
    private val otherPatient = user(UserRole.PATIENT, "other")
    private val doctor = user(UserRole.DOCTOR, "doctor")
    private val card = card(patient)
    private val record = record(card, doctor)

    private val jobs = mock(ExportJobRepository::class.java).also { repo ->
        `when`(repo.saveAndFlush(any(ExportJobEntity::class.java))).thenAnswer { inv ->
            (inv.arguments[0] as ExportJobEntity).also { it.id = it.id ?: UUID.randomUUID() }
        }
    }
    private val records = mock(MedicalRecordRepository::class.java).also {
        `when`(it.findById(record.id!!)).thenReturn(Optional.of(record))
    }
    private val currentUser = mock(CurrentUserProvider::class.java)
    private val audit = mock(AuditLogService::class.java)
    private val storage = mock(FileStorageService::class.java)
    private val events = mock(EventPublisher::class.java)

    private val service = ExportService(
        exportJobRepository = jobs,
        medicalRecordRepository = records,
        currentUserProvider = currentUser,
        auditLogService = audit,
        fileStorageService = storage,
        eventPublisher = events,
        maxPendingPerUser = 3,
    )

    private fun actingAs(user: UserEntity) = `when`(currentUser.getCurrentUserEntity()).thenReturn(user)

    private val recordRequest = CreateExportRequestDto(recordId = record.id)

    @Test
    fun `a record entered in error cannot be exported`() {
        actingAs(patient)
        record.status = MedicalRecordStatus.ENTERED_IN_ERROR

        assertFailsWith<MedicalRecordEnteredInErrorException> { service.requestExport(recordRequest) }

        verify(jobs, never()).saveAndFlush(any(ExportJobEntity::class.java))
        verify(audit).record(
            patient, card, AuditLogAction.EXPORT_REQUESTED, AuditSubject.PDF_EXPORT, AuditLogOutcome.FAILED,
            "Attempted to export medical record ${record.id}, which was entered in error"
        )
    }

    @Test
    fun `patient can export their own record and the job is queued`() {
        actingAs(patient)

        val result = service.requestExport(recordRequest)

        assertTrue(result.created)
        assertEquals(ExportStatus.PENDING, result.export.status)
        assertEquals(record.id, result.export.medicalRecordId)
        verify(events).publishAfterCommit(ExportEvent.Requested(exportId = result.export.id))
        verify(audit).record(
            patient, card, AuditLogAction.EXPORT_REQUESTED, AuditSubject.PDF_EXPORT, AuditLogOutcome.SUCCESS,
            "Requested PDF export ${result.export.id} of medical record ${record.id}"
        )
    }

    @Test
    fun `another patient gets 404 and the attempt is audited as denied`() {
        actingAs(otherPatient)

        assertFailsWith<ExportTargetNotFoundException> { service.requestExport(recordRequest) }

        verify(audit).record(
            otherPatient, card, AuditLogAction.EXPORT_REQUESTED, AuditSubject.PDF_EXPORT, AuditLogOutcome.DENIED,
            "Attempted to export medical record ${record.id} without access"
        )
        verify(jobs, never()).saveAndFlush(any(ExportJobEntity::class.java))
    }

    @Test
    fun `doctor is denied even with approved access`() {
        grant(card, doctor, AccessStatus.APPROVED)
        actingAs(doctor)

        assertFailsWith<ExportTargetNotFoundException> { service.requestExport(recordRequest) }
        verify(audit).record(
            doctor, card, AuditLogAction.EXPORT_REQUESTED, AuditSubject.PDF_EXPORT, AuditLogOutcome.DENIED,
            "Attempted to export medical record ${record.id} without access"
        )
        verify(jobs, never()).saveAndFlush(any(ExportJobEntity::class.java))
    }

    @Test
    fun `a second request while one is pending returns the pending job`() {
        actingAs(patient)
        val pending = exportJob(patient, record, ExportStatus.PENDING)
        `when`(jobs.findRecordExports(patient.id!!, record.id!!, ExportStatus.PENDING)).thenReturn(listOf(pending))

        val result = service.requestExport(recordRequest)

        assertFalse(result.created)
        assertEquals(pending.id, result.export.id)
        verify(jobs, never()).saveAndFlush(any(ExportJobEntity::class.java))
    }

    @Test
    fun `too many pending exports gives 429`() {
        actingAs(patient)
        `when`(jobs.countByRequestedByIdAndStatus(patient.id!!, ExportStatus.PENDING)).thenReturn(3)

        assertFailsWith<TooManyPendingExportsException> { service.requestExport(recordRequest) }
    }

    @Test
    fun `someone else's export is not found`() {
        val job = exportJob(patient, record, ExportStatus.READY)
        `when`(jobs.findById(job.id!!)).thenReturn(Optional.of(job))
        actingAs(otherPatient)

        assertFailsWith<ExportNotFoundException> { service.download(job.id!!) }
        verify(storage, never()).downloadExport(job.id!!)
    }

    @Test
    fun `owner downloads a ready export and it is audited`() {
        val job = exportJob(patient, record, ExportStatus.READY)
        `when`(jobs.findById(job.id!!)).thenReturn(Optional.of(job))
        `when`(storage.downloadExport(job.id!!)).thenReturn("%PDF".byteInputStream())
        actingAs(patient)

        val download = service.download(job.id!!)

        assertEquals("medical-record-${record.id}.pdf", download.filename)
        verify(audit).record(
            patient, card, AuditLogAction.EXPORT_DOWNLOADED, AuditSubject.PDF_EXPORT, AuditLogOutcome.SUCCESS,
            "Downloaded PDF export ${job.id}"
        )
    }

    @Test
    fun `delete removes the file and keeps the row as DELETED`() {
        val job = exportJob(patient, record, ExportStatus.READY)
        `when`(jobs.findById(job.id!!)).thenReturn(Optional.of(job))
        actingAs(patient)

        service.delete(job.id!!)

        assertEquals(ExportStatus.DELETED, job.status)
        verify(storage).deleteExport(job.id!!)
        verify(jobs, never()).delete(any(ExportJobEntity::class.java))
        verify(audit).record(
            patient, card, AuditLogAction.DELETE, AuditSubject.PDF_EXPORT, AuditLogOutcome.SUCCESS,
            "Deleted PDF export ${job.id}"
        )
    }

    @Test
    fun `deleted and replaced exports answer 404`() {
        actingAs(patient)
        listOf(ExportStatus.DELETED, ExportStatus.REPLACED).forEach { status ->
            val job = exportJob(patient, record, status)
            `when`(jobs.findById(job.id!!)).thenReturn(Optional.of(job))

            assertFailsWith<ExportNotFoundException> { service.getMyExport(job.id!!) }
            assertFailsWith<ExportNotFoundException> { service.delete(job.id!!) }
        }
    }

    @Test
    fun `list only asks for visible statuses`() {
        val job = exportJob(patient, record, ExportStatus.EXPIRED)
        `when`(
            jobs.findAllByRequestedByIdAndStatusInOrderByCreatedAtDesc(patient.id!!, ExportStatus.VISIBLE, PageRequest.of(0, 20))
        ).thenReturn(PageImpl(listOf(job)))
        actingAs(patient)

        val page = service.getMyExports(0, 20)

        assertEquals(listOf(job.id), page.content.map { it.id })
        assertFalse(ExportStatus.DELETED in ExportStatus.VISIBLE || ExportStatus.REPLACED in ExportStatus.VISIBLE)
    }
}
