package com.yehorsk.medicalplatformbackend.medical_records.service

import com.yehorsk.medicalplatformbackend.audit_logs.database.model.AuditLogAction
import com.yehorsk.medicalplatformbackend.audit_logs.database.model.AuditLogOutcome
import com.yehorsk.medicalplatformbackend.audit_logs.database.model.AuditSubject
import com.yehorsk.medicalplatformbackend.audit_logs.loggedInAs
import com.yehorsk.medicalplatformbackend.audit_logs.service.AuditLogService
import com.yehorsk.medicalplatformbackend.auth.database.entity.UserEntity
import com.yehorsk.medicalplatformbackend.auth.database.entity.UserRole
import com.yehorsk.medicalplatformbackend.common.domain.events.attachment.AttachmentEvent
import com.yehorsk.medicalplatformbackend.common.infra.EventPublisher
import com.yehorsk.medicalplatformbackend.common.service.FileStorageService
import com.yehorsk.medicalplatformbackend.export.service.ExportFixtures
import com.yehorsk.medicalplatformbackend.medical_records.database.entity.AttachmentStatus
import com.yehorsk.medicalplatformbackend.medical_records.database.entity.MedicalRecordAttachmentEntity
import com.yehorsk.medicalplatformbackend.medical_records.database.repository.MedicalRecordAttachmentRepository
import com.yehorsk.medicalplatformbackend.medical_records.database.repository.MedicalRecordRepository
import com.yehorsk.medicalplatformbackend.medical_records.exceptions.types.AttachmentNotAvailableException
import com.yehorsk.medicalplatformbackend.medical_records.exceptions.types.AttachmentNotFoundException
import com.yehorsk.medicalplatformbackend.medical_records.exceptions.types.MedicalRecordNotFoundException
import com.yehorsk.medicalplatformbackend.medical_records.exceptions.types.UnsupportedAttachmentTypeException
import com.yehorsk.medicalplatformbackend.patient_doctor_access.database.entity.AccessStatus
import org.mockito.ArgumentMatchers.any
import org.mockito.Mockito.mock
import org.mockito.Mockito.times
import org.mockito.Mockito.verify
import org.mockito.Mockito.verifyNoInteractions
import org.mockito.Mockito.verifyNoMoreInteractions
import org.mockito.Mockito.`when`
import org.springframework.mock.web.MockMultipartFile
import java.util.Optional
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class AttachmentAccessTest {

    private val patient = ExportFixtures.user(UserRole.PATIENT, "patient")
    private val author = ExportFixtures.user(UserRole.DOCTOR, "author")
    private val colleague = ExportFixtures.user(UserRole.DOCTOR, "colleague")
    private val card = ExportFixtures.card(patient).also {
        ExportFixtures.grant(it, author, AccessStatus.APPROVED)
        ExportFixtures.grant(it, colleague, AccessStatus.APPROVED)
    }
    private val record = ExportFixtures.record(card, author)
    private val recordId = record.id!!
    private val attachment = MedicalRecordAttachmentEntity(
        id = UUID.randomUUID(), medicalRecord = record, uploadedBy = author,
        originalFilename = "secret diagnosis.pdf", contentType = "application/pdf", sizeBytes = 3, sha256 = "x",
        status = AttachmentStatus.AVAILABLE,
    )
    private val id = attachment.id!!
    private val saved = mutableListOf<MedicalRecordAttachmentEntity>()

    private val audit = mock(AuditLogService::class.java)
    private val events = mock(EventPublisher::class.java)
    private val storage = mock(FileStorageService::class.java).also {
        `when`(it.download(id)).thenAnswer { "pdf".byteInputStream() }
    }
    private val attachments = mock(MedicalRecordAttachmentRepository::class.java).also { repo ->
        `when`(repo.findByIdAndMedicalRecordId(id, recordId)).thenReturn(attachment)
        `when`(repo.findAllByMedicalRecordIdOrderByCreatedAtAsc(recordId)).thenReturn(listOf(attachment))
        `when`(repo.save(any(MedicalRecordAttachmentEntity::class.java))).thenAnswer { call ->
            call.getArgument<MedicalRecordAttachmentEntity>(0).also { it.id = UUID.randomUUID(); saved += it }
        }
    }

    private fun service(user: UserEntity) = MedicalRecordAttachmentService(
        mock(MedicalRecordRepository::class.java).also { `when`(it.findById(recordId)).thenReturn(Optional.of(record)) },
        attachments, audit, storage, loggedInAs(user), events, AttachmentProperties(),
        mock(MedicalRecordListAccess::class.java)
    )

    /** Everyone without approved access: other roles, a doctor the patient never chose and one per refused status. */
    private fun outsiders() = listOf(
        ExportFixtures.user(UserRole.PATIENT, "other-patient"),
        ExportFixtures.user(UserRole.ADMIN, "admin"),
        ExportFixtures.user(UserRole.DOCTOR, "stranger"),
    ) + (AccessStatus.entries - AccessStatus.APPROVED).map { status ->
        ExportFixtures.user(UserRole.DOCTOR, status.name).also { ExportFixtures.grant(card, it, status) }
    }

    private fun verifyAudit(user: UserEntity, action: AuditLogAction, outcome: AuditLogOutcome, detail: String) =
        verify(audit).record(user, card, action, AuditSubject.ATTACHMENT, outcome, detail)

    private fun pdf(name: String = "scan.pdf", content: String = "%PDF-1.4\n") =
        MockMultipartFile("files", name, "application/pdf", content.toByteArray())

    @Test
    fun `patient and approved doctors can download a file, which is audited without its name`() {
        listOf(patient, author, colleague).forEach { user ->
            val download = service(user).downloadAttachment(recordId, id)

            assertContentEquals("pdf".toByteArray(), download.content.readBytes())
            verifyAudit(
                user, AuditLogAction.READ, AuditLogOutcome.SUCCESS, "Downloaded attachment $id of medical record $recordId"
            )
        }
        verifyNoMoreInteractions(audit)
    }

    @Test
    fun `nobody else can list or download files, and the storage is never asked`() {
        outsiders().forEach { user ->
            assertFailsWith<MedicalRecordNotFoundException>(user.firstName) { service(user).getAttachments(recordId) }
            assertFailsWith<MedicalRecordNotFoundException>(user.firstName) { service(user).downloadAttachment(recordId, id) }

            verify(audit, times(2)).record(
                user, card, AuditLogAction.READ, AuditSubject.MEDICAL_RECORD, AuditLogOutcome.DENIED,
                "Attempted to access medical record $recordId without access"
            )
        }
        verifyNoMoreInteractions(audit)
        verifyNoInteractions(storage, attachments)
    }

    @Test
    fun `a file of another record is not found, also for the patient`() {
        val foreignId = UUID.randomUUID()
        assertFailsWith<AttachmentNotFoundException> { service(patient).downloadAttachment(recordId, foreignId) }

        verifyAudit(
            patient, AuditLogAction.READ, AuditLogOutcome.FAILED,
            "Attempted to download missing attachment $foreignId of medical record $recordId"
        )
        verifyNoInteractions(storage)
    }

    @Test
    fun `only files that passed the virus scan can be downloaded`() {
        (AttachmentStatus.entries - AttachmentStatus.AVAILABLE).forEach { status ->
            attachment.status = status
            assertFailsWith<AttachmentNotAvailableException>(status.name) { service(author).downloadAttachment(recordId, id) }
            verifyAudit(
                author, AuditLogAction.READ, AuditLogOutcome.FAILED,
                "Attempted to download attachment $id of medical record $recordId with status $status"
            )
        }
        verifyNoInteractions(storage)
    }

    @Test
    fun `only the author sees the name of a found virus`() {
        attachment.virusName = "Eicar"
        assertEquals("Eicar", service(author).getAttachments(recordId).single().virusName)
        listOf(patient, colleague).forEach {
            assertNull(service(it).getAttachments(recordId).single().virusName)
        }
    }

    @Test
    fun `only the author with approved access can add files`() {
        val refused = outsiders() + patient + colleague
        refused.forEach { user ->
            assertFailsWith<MedicalRecordNotFoundException>(user.firstName) { service(user).addAttachments(recordId, listOf(pdf())) }
            verifyAudit(
                user, AuditLogAction.UPDATE, AuditLogOutcome.DENIED,
                "Attempted to add attachments to medical record $recordId without access"
            )
        }

        card.doctors.single { it.doctor === author }.status = AccessStatus.REVOKED
        assertFailsWith<MedicalRecordNotFoundException> { service(author).addAttachments(recordId, listOf(pdf())) }

        verifyNoInteractions(storage, attachments, events)
    }

    @Test
    fun `an added file waits for the scan, and only IDs are audited and published`() {
        val added = service(author).addAttachments(recordId, listOf(pdf("../../etc/secret\n\"name\".pdf"))).single()

        assertEquals(AttachmentStatus.PENDING_SCAN, added.status)
        assertEquals("secret__name_.pdf", saved.single().originalFilename)
        verify(events).publishAfterCommit(AttachmentEvent.Uploaded(attachmentId = added.id))
        verifyAudit(
            author, AuditLogAction.UPDATE, AuditLogOutcome.SUCCESS,
            "Added 1 attachment(s) to medical record $recordId: ${added.id}"
        )
        verifyNoMoreInteractions(audit, events)
    }

    @Test
    fun `a program or web page renamed to an allowed type is refused`() {
        listOf(
            pdf("report.pdf", "MZ\u0090\u0000\u0003\u0000\u0000\u0000"),
            pdf("report.pdf", "<!DOCTYPE html><html><script>alert(1)</script></html>"),
            pdf("notes.txt", "<html><body onload=alert(1)></body></html>"),
        ).forEach { file ->
            assertFailsWith<UnsupportedAttachmentTypeException> { service(author).addAttachments(recordId, listOf(file)) }
        }
        verifyNoInteractions(storage, events)
        assertEquals(emptyList(), saved)
    }
}
