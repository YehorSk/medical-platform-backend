package com.yehorsk.medicalplatformbackend.medical_records.service

import com.yehorsk.medicalplatformbackend.appointments.database.model.AppointmentEntity
import com.yehorsk.medicalplatformbackend.audit_logs.database.model.AuditLogAction
import com.yehorsk.medicalplatformbackend.audit_logs.database.model.AuditLogOutcome
import com.yehorsk.medicalplatformbackend.audit_logs.database.model.AuditSubject
import com.yehorsk.medicalplatformbackend.audit_logs.loggedInAs
import com.yehorsk.medicalplatformbackend.audit_logs.service.AuditLogService
import com.yehorsk.medicalplatformbackend.auth.database.entity.UserEntity
import com.yehorsk.medicalplatformbackend.auth.database.entity.UserRole
import com.yehorsk.medicalplatformbackend.common.domain.events.medical_record.MedicalRecordEvent
import com.yehorsk.medicalplatformbackend.common.infra.EventPublisher
import com.yehorsk.medicalplatformbackend.common.service.FileStorageService
import com.yehorsk.medicalplatformbackend.export.service.ExportFixtures
import com.yehorsk.medicalplatformbackend.medical_records.database.entity.BodyPart
import com.yehorsk.medicalplatformbackend.medical_records.database.entity.BodyPartSelection
import com.yehorsk.medicalplatformbackend.medical_records.database.entity.BodyRegion
import com.yehorsk.medicalplatformbackend.medical_records.database.entity.MedicalRecordStatus
import com.yehorsk.medicalplatformbackend.medical_records.database.entity.MedicalRecordType
import com.yehorsk.medicalplatformbackend.medical_records.database.entity.MedicalRecordVersionEntity
import com.yehorsk.medicalplatformbackend.medical_records.database.repository.MedicalRecordAttachmentRepository
import com.yehorsk.medicalplatformbackend.medical_records.database.repository.MedicalRecordRepository
import com.yehorsk.medicalplatformbackend.medical_records.database.repository.MedicalRecordVersionRepository
import com.yehorsk.medicalplatformbackend.medical_records.exceptions.types.MedicalRecordEnteredInErrorException
import com.yehorsk.medicalplatformbackend.medical_records.exceptions.types.MedicalRecordNotChangedException
import com.yehorsk.medicalplatformbackend.medical_records.exceptions.types.MedicalRecordNotFoundException
import com.yehorsk.medicalplatformbackend.medical_records.exceptions.types.MedicalRecordVersionConflictException
import com.yehorsk.medicalplatformbackend.medical_records.exceptions.types.MedicalRecordVersionNotFoundException
import com.yehorsk.medicalplatformbackend.medical_records.service.dto.request.BodyPartSelectionDto
import com.yehorsk.medicalplatformbackend.medical_records.service.dto.request.CorrectMedicalRecordRequestDto
import com.yehorsk.medicalplatformbackend.medical_records.service.dto.request.MarkEnteredInErrorRequestDto
import com.yehorsk.medicalplatformbackend.patient_doctor_access.database.entity.AccessStatus
import jakarta.validation.Validation
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.Mockito.verifyNoInteractions
import org.mockito.Mockito.verifyNoMoreInteractions
import org.mockito.Mockito.`when`
import java.time.Instant
import java.util.Optional
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class MedicalRecordCorrectionServiceTest {

    private val patient = ExportFixtures.user(UserRole.PATIENT, "patient")
    private val author = ExportFixtures.user(UserRole.DOCTOR, "author")
    private val colleague = ExportFixtures.user(UserRole.DOCTOR, "colleague")
    private val card = ExportFixtures.card(patient).also {
        ExportFixtures.grant(it, author, AccessStatus.APPROVED)
        ExportFixtures.grant(it, colleague, AccessStatus.APPROVED)
    }
    private val appointment = AppointmentEntity(
        id = UUID.randomUUID(), doctor = author, patient = patient, dateTime = Instant.now()
    )
    private val record = ExportFixtures.record(card, author).also {
        it.diagnosis = "secret old"
        it.bodyParts = mutableSetOf(BodyPartSelection(BodyPart.LEFT_KNEE, BodyRegion.FRONT))
        it.appointment = appointment
    }
    private val recordId = record.id!!

    private val saved = mutableListOf<MedicalRecordVersionEntity>()
    private val audit = mock(AuditLogService::class.java)
    private val events = mock(EventPublisher::class.java)
    private val records = mock(MedicalRecordRepository::class.java).also {
        `when`(it.findById(recordId)).thenReturn(Optional.of(record))
        `when`(it.findForUpdate(recordId)).thenReturn(record)
    }
    private val versions = mock(MedicalRecordVersionRepository::class.java).also { repo ->
        `when`(repo.save(any(MedicalRecordVersionEntity::class.java))).thenAnswer { call ->
            call.getArgument<MedicalRecordVersionEntity>(0).also(saved::add)
        }
        `when`(repo.findAllByMedicalRecordIdOrderByVersionNumberAsc(recordId)).thenAnswer { saved }
        (1..3).forEach { n ->
            `when`(repo.findByMedicalRecordIdAndVersionNumber(recordId, n))
                .thenAnswer { saved.firstOrNull { it.versionNumber == n } }
        }
    }

    private fun attachments(user: UserEntity) = MedicalRecordAttachmentService(
        records, mock(MedicalRecordAttachmentRepository::class.java), audit, mock(FileStorageService::class.java),
        loggedInAs(user), events, AttachmentProperties(), mock(MedicalRecordListAccess::class.java)
    )

    private fun serviceAs(user: UserEntity) =
        MedicalRecordCorrectionService(records, versions, attachments(user), loggedInAs(user), audit, events)

    private fun correction(diagnosis: String = "secret new", expectedVersion: Int = 1) = CorrectMedicalRecordRequestDto(
        title = "Visit", diagnosis = diagnosis, description = "", recommendations = "", type = MedicalRecordType.VISIT,
        bodyParts = setOf(BodyPartSelectionDto(BodyPart.LEFT_KNEE, BodyRegion.FRONT)),
        reason = " secret reason ", expectedVersion = expectedVersion
    )

    private val errorMark = MarkEnteredInErrorRequestDto("secret reason", 1)

    @Test
    fun `a correction keeps the old version and tells the patient`() {
        val state = serviceAs(author).correct(recordId, correction())

        assertEquals(2, state.version)
        assertNotNull(state.correctedAt)
        assertEquals("secret new", record.diagnosis)
        val old = saved.single()
        assertEquals("secret old", old.diagnosis)
        assertEquals(1, old.versionNumber)
        assertEquals("secret reason", old.reason)
        assertEquals(author, old.replacedBy)

        // Names of the changed fields only: no content and no reason
        verify(audit).record(
            author, card, AuditLogAction.UPDATE, AuditSubject.MEDICAL_RECORD, AuditLogOutcome.SUCCESS,
            "Corrected medical record $recordId to version 2: diagnosis"
        )
        verifyNoMoreInteractions(audit)
        assertEquals(listOf(recordId to patient.id), publishedCorrections())
    }

    private fun publishedCorrections() = org.mockito.Mockito.mockingDetails(events).invocations
        .map { it.arguments[0] }.filterIsInstance<MedicalRecordEvent.Corrected>()
        .map { it.medicalRecordId to it.patientId }

    @Test
    fun `another doctor, and an author without access, cannot change the record`() {
        fun assertDenied(user: UserEntity) {
            assertFailsWith<MedicalRecordNotFoundException> { serviceAs(user).correct(recordId, correction()) }
            assertFailsWith<MedicalRecordNotFoundException> { serviceAs(user).markEnteredInError(recordId, errorMark) }
            verify(audit).record(
                user, card, AuditLogAction.UPDATE, AuditSubject.MEDICAL_RECORD, AuditLogOutcome.DENIED,
                "Attempted to correct medical record $recordId without access"
            )
            verify(audit).record(
                user, card, AuditLogAction.DELETE, AuditSubject.MEDICAL_RECORD, AuditLogOutcome.DENIED,
                "Attempted to mark as entered in error medical record $recordId without access"
            )
        }
        assertDenied(colleague)
        card.doctors.first { it.doctor.id == author.id }.status = AccessStatus.REVOKED
        assertDenied(author)

        assertEquals("secret old", record.diagnosis)
        assertEquals(MedicalRecordStatus.ACTIVE, record.status)
        verifyNoInteractions(events)
    }

    @Test
    fun `outdated version and unchanged content are refused`() {
        assertFailsWith<MedicalRecordVersionConflictException> {
            serviceAs(author).correct(recordId, correction(expectedVersion = 2))
        }
        assertFailsWith<MedicalRecordNotChangedException> {
            serviceAs(author).correct(recordId, correction(diagnosis = "secret old"))
        }
        assertEquals(1, record.versionNumber)
        verify(versions, never()).save(any(MedicalRecordVersionEntity::class.java))
        verifyNoInteractions(events)
    }

    @Test
    fun `an error mark frees the appointment and closes the record`() {
        serviceAs(author).markEnteredInError(recordId, errorMark)

        assertEquals(MedicalRecordStatus.ENTERED_IN_ERROR, record.status)
        assertEquals("secret reason", record.errorReason)
        assertNull(record.appointment)
        assertEquals(appointment, record.originalAppointment)
        verify(audit).record(
            author, card, AuditLogAction.DELETE, AuditSubject.MEDICAL_RECORD, AuditLogOutcome.SUCCESS,
            "Marked medical record $recordId as entered in error"
        )

        assertFailsWith<MedicalRecordEnteredInErrorException> { serviceAs(author).correct(recordId, correction()) }
        assertFailsWith<MedicalRecordEnteredInErrorException> { serviceAs(author).markEnteredInError(recordId, errorMark) }
        assertFailsWith<MedicalRecordEnteredInErrorException> { attachments(author).addAttachments(recordId, emptyList()) }
    }

    @Test
    fun `patient and approved doctors can read every version`() {
        serviceAs(author).correct(recordId, correction())

        listOf(patient, colleague).forEach { reader ->
            val list = serviceAs(reader).getVersions(recordId)
            assertEquals(listOf(2 to true, 1 to false), list.map { it.number to it.current })
            assertEquals(listOf("secret reason", null), list.map { it.reason })

            assertEquals("secret old", serviceAs(reader).getVersion(recordId, 1).diagnosis)
            assertEquals("secret new", serviceAs(reader).getVersion(recordId, 2).diagnosis)
            verify(audit).record(
                reader, card, AuditLogAction.READ, AuditSubject.MEDICAL_RECORD, AuditLogOutcome.SUCCESS,
                "Viewed version 1 of medical record $recordId"
            )
        }
        listOf(0, 3).forEach {
            assertFailsWith<MedicalRecordVersionNotFoundException> { serviceAs(patient).getVersion(recordId, it) }
        }
    }

    @Test
    fun `history is hidden from users without access`() {
        val stranger = ExportFixtures.user(UserRole.PATIENT, "stranger")
        assertFailsWith<MedicalRecordNotFoundException> { serviceAs(stranger).getVersions(recordId) }
        assertFailsWith<MedicalRecordNotFoundException> { serviceAs(stranger).getVersion(recordId, 1) }
        verify(audit, org.mockito.Mockito.times(2)).record(
            stranger, card, AuditLogAction.READ, AuditSubject.MEDICAL_RECORD, AuditLogOutcome.DENIED,
            "Attempted to access medical record $recordId without access"
        )
        verify(versions, never()).findByMedicalRecordIdAndVersionNumber(any() ?: recordId, anyInt())
    }

    @Test
    fun `missing fields and too long texts are invalid`() {
        Validation.buildDefaultValidatorFactory().use { factory ->
            fun invalid(dto: Any) = factory.validator.validate(dto).map { it.propertyPath.toString() }.toSet()

            assertEquals(emptySet(), invalid(correction()))
            assertEquals(
                setOf("title", "diagnosis", "description", "recommendations", "type", "bodyParts", "reason", "expectedVersion"),
                invalid(CorrectMedicalRecordRequestDto(null, null, null, null, null, null, null, null))
            )
            assertEquals(
                setOf("title", "diagnosis", "reason"),
                invalid(correction("x".repeat(5_001)).copy(title = "x".repeat(256), reason = "x".repeat(501)))
            )
            assertEquals(setOf("reason", "expectedVersion"), invalid(MarkEnteredInErrorRequestDto(" ", null)))
        }
    }
}
