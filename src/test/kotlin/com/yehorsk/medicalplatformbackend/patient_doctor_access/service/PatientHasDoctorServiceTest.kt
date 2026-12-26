package com.yehorsk.medicalplatformbackend.patient_doctor_access.service

import com.yehorsk.medicalplatformbackend.audit_logs.database.model.AuditSubject
import com.yehorsk.medicalplatformbackend.audit_logs.database.model.AuditLogAction
import com.yehorsk.medicalplatformbackend.audit_logs.database.model.AuditLogOutcome
import com.yehorsk.medicalplatformbackend.audit_logs.service.AuditLogService
import com.yehorsk.medicalplatformbackend.auth.database.entity.UserEntity
import com.yehorsk.medicalplatformbackend.auth.database.entity.UserRole
import com.yehorsk.medicalplatformbackend.auth.database.repository.UserRepository
import com.yehorsk.medicalplatformbackend.chat.database.entity.ConversationEntity
import com.yehorsk.medicalplatformbackend.chat.database.repository.ConversationRepository
import com.yehorsk.medicalplatformbackend.chat.websocket.ConversationAccessRevokedEvent
import com.yehorsk.medicalplatformbackend.common.security.CurrentUserProvider
import com.yehorsk.medicalplatformbackend.doctor.database.entity.DoctorEntity
import com.yehorsk.medicalplatformbackend.medical_card.database.entity.MedicalCardEntity
import com.yehorsk.medicalplatformbackend.medical_card.database.repository.MedicalCardRepository
import com.yehorsk.medicalplatformbackend.patient_doctor_access.database.entity.AccessStatus
import com.yehorsk.medicalplatformbackend.patient_doctor_access.database.entity.PatientHasDoctorEntity
import com.yehorsk.medicalplatformbackend.patient_doctor_access.database.repository.PatientHasDoctorRepository
import com.yehorsk.medicalplatformbackend.patient_doctor_access.exceptions.types.AccessAlreadyApprovedException
import com.yehorsk.medicalplatformbackend.patient_doctor_access.exceptions.types.AccessNotApprovedException
import com.yehorsk.medicalplatformbackend.patient_doctor_access.exceptions.types.DoctorNotFoundException
import com.yehorsk.medicalplatformbackend.patient_doctor_access.exceptions.types.RelationDoesNotExistException
import org.mockito.ArgumentMatchers.any
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.Mockito.verifyNoInteractions
import org.mockito.Mockito.verifyNoMoreInteractions
import org.mockito.Mockito.`when`
import org.springframework.context.ApplicationEventPublisher
import java.util.Optional
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class PatientHasDoctorServiceTest {

    private val patient = user(UserRole.PATIENT)
    private val card = MedicalCardEntity(id = UUID.randomUUID(), patient = patient)
    private val doctor = user(UserRole.DOCTOR).also { it.doctor = DoctorEntity(licenseNumber = "L1", approved = true) }
    private val conversation = ConversationEntity(id = UUID.randomUUID(), doctor = doctor, patient = patient)

    private val relations = mock(PatientHasDoctorRepository::class.java)
    private val conversations = mock(ConversationRepository::class.java)
    private val users = mock(UserRepository::class.java)
    private val events = mock(ApplicationEventPublisher::class.java)
    private val audit = mock(AuditLogService::class.java)

    private val service = PatientHasDoctorService(
        repository = relations,
        medicalCardRepository = mock(MedicalCardRepository::class.java).also {
            `when`(it.findMedicalCardEntityByPatientId(patient.id!!)).thenReturn(card)
        },
        userRepository = users,
        currentUserProvider = mock(CurrentUserProvider::class.java).also {
            `when`(it.getCurrentUserEntity()).thenReturn(patient)
        },
        conversationRepository = conversations,
        applicationEventPublisher = events,
        auditLogService = audit
    )

    init {
        `when`(users.findUserEntityById(doctor.id!!)).thenReturn(doctor)
        `when`(relations.saveAndFlush(any(PatientHasDoctorEntity::class.java))).thenAnswer { call ->
            call.getArgument<PatientHasDoctorEntity>(0).also { if (it.id == null) it.id = UUID.randomUUID() }
        }
    }

    private fun user(role: UserRole) = UserEntity(
        id = UUID.randomUUID(), email = "$role@example.com", hashedPassword = "x",
        firstName = "Secretname", lastName = "Doe", role = role
    )

    private fun existing(status: AccessStatus, ownerCard: MedicalCardEntity = card) = PatientHasDoctorEntity(
        id = UUID.randomUUID(), medicalCard = ownerCard, doctor = doctor, status = status, initiatedBy = UserRole.DOCTOR
    ).also {
        `when`(relations.getRelation(patient.id!!, doctor.id!!)).thenReturn(it)
        `when`(relations.findById(it.id!!)).thenReturn(Optional.of(it))
    }

    // Exact detail texts, so names or other personal data can't slip into the audit log
    private fun verifyAudit(
        action: AuditLogAction, outcome: AuditLogOutcome, detail: String, onCard: MedicalCardEntity = card
    ) {
        verify(audit).record(patient, onCard, action, AuditSubject.DOCTOR_ACCESS, outcome, detail, doctor.id)
        verifyNoMoreInteractions(audit)
    }

    @Test
    fun `giving access for the first time creates the conversation and is audited`() {
        val result = service.patientGiveAccessToDoctor(doctor.id!!)

        assertEquals(AccessStatus.APPROVED, result.status)
        assertEquals(UserRole.PATIENT, result.initiatedBy)
        verify(conversations).saveAndFlush(any(ConversationEntity::class.java))
        verifyAudit(AuditLogAction.ACCESS_GRANTED, AuditLogOutcome.SUCCESS, "Gave access to doctor ${doctor.id}")
    }

    @Test
    fun `revoked, rejected and old pending relations are approved again without a second conversation`() {
        listOf(AccessStatus.REVOKED, AccessStatus.REJECTED, AccessStatus.PENDING).forEach { status ->
            val relation = existing(status)

            val result = service.patientGiveAccessToDoctor(doctor.id!!)

            assertEquals(relation.id, result.id)
            assertEquals(AccessStatus.APPROVED, relation.status, "from $status")
            assertEquals(UserRole.PATIENT, relation.initiatedBy)
        }
        verifyNoInteractions(conversations)
    }

    @Test
    fun `giving access twice is a conflict`() {
        existing(AccessStatus.APPROVED)

        assertFailsWith<AccessAlreadyApprovedException> { service.patientGiveAccessToDoctor(doctor.id!!) }
        verifyNoInteractions(audit)
    }

    @Test
    fun `unknown, unapproved and non-doctor accounts can't be given access`() {
        val unapproved = user(UserRole.DOCTOR).also { it.doctor = DoctorEntity(licenseNumber = "L2") }
        val otherPatient = user(UserRole.PATIENT)
        listOf(unapproved, otherPatient).forEach { `when`(users.findUserEntityById(it.id!!)).thenReturn(it) }

        listOf(UUID.randomUUID(), unapproved.id!!, otherPatient.id!!).forEach { id ->
            assertFailsWith<DoctorNotFoundException> { service.patientGiveAccessToDoctor(id) }
        }
        verify(relations, never()).saveAndFlush(any(PatientHasDoctorEntity::class.java))
        verifyNoInteractions(audit, conversations)
    }

    @Test
    fun `revoking own access is audited and tells both chat participants`() {
        val relation = existing(AccessStatus.APPROVED)
        `when`(conversations.findByDoctorIdAndPatientId(doctor.id!!, patient.id!!)).thenReturn(conversation)

        assertEquals(AccessStatus.REVOKED, service.revokeAccess(relation.id!!).status)

        verify(events).publishEvent(
            ConversationAccessRevokedEvent(conversation.id!!, listOf(doctor.id!!, patient.id!!)) as Any
        )
        verifyAudit(AuditLogAction.ACCESS_REVOKED, AuditLogOutcome.SUCCESS, "Revoked access of doctor ${doctor.id}")
    }

    @Test
    fun `revoking another patient's access looks like a missing relation and is audited as denied`() {
        val otherCard = MedicalCardEntity(id = UUID.randomUUID(), patient = user(UserRole.PATIENT))
        val relation = existing(AccessStatus.APPROVED, otherCard)

        assertFailsWith<RelationDoesNotExistException> { service.revokeAccess(relation.id!!) }

        assertEquals(AccessStatus.APPROVED, relation.status)
        verifyNoInteractions(events)
        verifyAudit(
            AuditLogAction.ACCESS_REVOKED, AuditLogOutcome.DENIED, "Attempted to revoke access ${relation.id} of another patient", otherCard
        )
    }

    @Test
    fun `only approved access can be revoked`() {
        listOf(AccessStatus.REVOKED, AccessStatus.PENDING, AccessStatus.REJECTED).forEach { status ->
            val relation = existing(status)
            assertFailsWith<AccessNotApprovedException> { service.revokeAccess(relation.id!!) }
            assertEquals(status, relation.status)
        }
        verifyNoInteractions(audit, events)
    }

    @Test
    fun `revoking an unknown relation fails`() {
        val id = UUID.randomUUID()
        `when`(relations.findById(id)).thenReturn(Optional.empty())

        assertFailsWith<RelationDoesNotExistException> { service.revokeAccess(id) }
        verifyNoInteractions(audit)
    }
}
