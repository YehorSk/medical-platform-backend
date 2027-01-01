package com.yehorsk.medicalplatformbackend.audit_logs

import com.yehorsk.medicalplatformbackend.audit_logs.database.model.AuditSubject
import com.yehorsk.medicalplatformbackend.audit_logs.database.model.AuditLogAction
import com.yehorsk.medicalplatformbackend.audit_logs.database.model.AuditLogOutcome
import com.yehorsk.medicalplatformbackend.audit_logs.service.AuditClient
import com.yehorsk.medicalplatformbackend.audit_logs.service.AuditLogService
import com.yehorsk.medicalplatformbackend.auth.database.entity.UserEntity
import com.yehorsk.medicalplatformbackend.auth.database.entity.UserRole
import com.yehorsk.medicalplatformbackend.auth.database.repository.UserRepository
import com.yehorsk.medicalplatformbackend.chat.database.entity.ConversationEntity
import com.yehorsk.medicalplatformbackend.chat.database.entity.MessageEntity
import com.yehorsk.medicalplatformbackend.chat.database.repository.ConversationRepository
import com.yehorsk.medicalplatformbackend.chat.database.repository.MessageRepository
import com.yehorsk.medicalplatformbackend.chat.service.ConversationService
import com.yehorsk.medicalplatformbackend.chat.service.MessageService
import com.yehorsk.medicalplatformbackend.chat.service.dto.request.SendMessageRequestDto
import com.yehorsk.medicalplatformbackend.chat.service.exceptions.types.ConversationNotActiveException
import com.yehorsk.medicalplatformbackend.chat.service.exceptions.types.ConversationNotFoundException
import com.yehorsk.medicalplatformbackend.chat.service.exceptions.types.MessageNotFoundException
import com.yehorsk.medicalplatformbackend.common.infra.EventPublisher
import com.yehorsk.medicalplatformbackend.medical_card.database.entity.MedicalCardEntity
import com.yehorsk.medicalplatformbackend.patient_doctor_access.database.entity.AccessStatus
import com.yehorsk.medicalplatformbackend.patient_doctor_access.database.entity.PatientHasDoctorEntity
import com.yehorsk.medicalplatformbackend.patient_doctor_access.database.repository.PatientHasDoctorRepository
import org.mockito.ArgumentMatchers.any
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.Mockito.verifyNoInteractions
import org.mockito.Mockito.verifyNoMoreInteractions
import org.mockito.Mockito.`when`
import org.springframework.data.domain.PageRequest
import org.springframework.data.domain.SliceImpl
import java.time.Instant
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class ChatAuditTest {

    private val patient = auditUser(UserRole.PATIENT)
    private val doctor = auditUser(UserRole.DOCTOR)
    private val stranger = auditUser(UserRole.DOCTOR)
    private val conversation = ConversationEntity(id = UUID.randomUUID(), doctor = doctor, patient = patient)
    private val id = conversation.id!!
    private val messageId = UUID.randomUUID()
    private val client = AuditClient("10.0.0.1", "desktop")

    private val audit = mock(AuditLogService::class.java)
    private val messages = mock(MessageRepository::class.java)
    private val relations = mock(PatientHasDoctorRepository::class.java)
    private val conversations = mock(ConversationRepository::class.java).also { repo ->
        listOf(patient, doctor).forEach {
            `when`(repo.findConversationEntityByParticipantId(id, it.id!!)).thenReturn(conversation)
        }
        `when`(repo.findPatientIdById(id)).thenReturn(patient.id)
    }

    private fun access(status: AccessStatus) {
        `when`(relations.getRelation(patient.id!!, doctor.id!!)).thenReturn(
            PatientHasDoctorEntity(
                id = UUID.randomUUID(), medicalCard = MedicalCardEntity(patient = patient), doctor = doctor,
                status = status, initiatedBy = UserRole.PATIENT
            )
        )
    }

    private fun reading(user: UserEntity) = ConversationService(conversations, messages, relations, loggedInAs(user), audit)

    private fun send(user: UserEntity, conversationId: UUID = id) = MessageService(
        conversations, messages,
        mock(UserRepository::class.java).also { `when`(it.findUserEntityById(user.id!!)).thenReturn(user) },
        relations, mock(EventPublisher::class.java), audit
    ).sendMessage(user.id!!, SendMessageRequestDto(conversationId, "secret symptoms"), client)

    @Test
    fun `opening messages is audited once`() {
        access(AccessStatus.APPROVED)
        `when`(messages.findByConversationIdOrderByCreatedAtDescIdDesc(id, PageRequest.of(0, 20))).thenReturn(SliceImpl(emptyList()))

        reading(doctor).getConversationMessages(id, 20)

        audit.verifyEntry(doctor, patient, AuditLogAction.READ, AuditSubject.CONVERSATION, AuditLogOutcome.SUCCESS, "Opened messages of conversation $id")
        verifyNoMoreInteractions(audit)
    }

    @Test
    fun `every page of older messages is audited`() {
        access(AccessStatus.APPROVED)
        val shown = MessageEntity(id = messageId, conversationId = id, sender = patient, content = "new", createdAt = Instant.parse("2026-12-31T10:00:00Z"))
        val older = listOf("second", "first").map { MessageEntity(id = UUID.randomUUID(), conversationId = id, sender = patient, content = it) }
        `when`(messages.findByIdAndConversationId(messageId, id)).thenReturn(shown)
        `when`(messages.findOlderMessages(id, shown.createdAt, messageId, PageRequest.of(0, 20))).thenReturn(SliceImpl(older))

        val page = reading(doctor).getConversationMessages(id, 20, before = messageId)

        assertEquals(listOf("first", "second"), page.map { it.content })
        audit.verifyEntry(doctor, patient, AuditLogAction.READ, AuditSubject.CONVERSATION, AuditLogOutcome.SUCCESS, "Opened older messages of conversation $id")
        verifyNoMoreInteractions(audit)
    }

    @Test
    fun `a message from another conversation cannot be used to load older ones`() {
        access(AccessStatus.APPROVED)
        assertFailsWith<MessageNotFoundException> { reading(doctor).getConversationMessages(id, 20, before = messageId) }
        verify(messages).findByIdAndConversationId(messageId, id)
        verifyNoMoreInteractions(messages)
        verifyNoInteractions(audit)
    }

    @Test
    fun `strangers and doctors without access are refused and audited`() {
        access(AccessStatus.REVOKED)
        listOf(stranger, doctor).forEach { user ->
            assertFailsWith<ConversationNotFoundException> { reading(user).getConversationMessages(id, 20, before = messageId) }
            audit.verifyEntry(user, patient, AuditLogAction.READ, AuditSubject.CONVERSATION, AuditLogOutcome.DENIED, "Attempted to open conversation $id without access")
        }
        verifyNoMoreInteractions(audit)
        verifyNoInteractions(messages)
    }

    @Test
    fun `opening conversation details is audited only when refused`() {
        access(AccessStatus.APPROVED)
        reading(doctor).getConversationById(id)
        verifyNoInteractions(audit)

        assertFailsWith<ConversationNotFoundException> { reading(stranger).getConversationById(id) }
        audit.verifyEntry(stranger, patient, AuditLogAction.READ, AuditSubject.CONVERSATION, AuditLogOutcome.DENIED, "Attempted to open conversation $id without access")
    }

    @Test
    fun `sent message is audited by id with the sender's device`() {
        access(AccessStatus.APPROVED)
        `when`(messages.saveAndFlush(any(MessageEntity::class.java))).thenAnswer { call ->
            call.getArgument<MessageEntity>(0).also { it.id = messageId }
        }

        send(patient)

        verify(audit).recordForPatient(
            patient.id!!, patient.id!!, AuditLogAction.CREATE, AuditSubject.CONVERSATION, AuditLogOutcome.SUCCESS,
            "Sent message $messageId in conversation $id", client
        )
        verifyNoMoreInteractions(audit)
    }

    @Test
    fun `refused messages are audited and not saved`() {
        access(AccessStatus.REVOKED)
        assertFailsWith<ConversationNotActiveException> { send(doctor) }
        assertFailsWith<ConversationNotFoundException> { send(stranger) }

        listOf(doctor, stranger).forEach {
            verify(audit).recordForPatient(
                it.id!!, patient.id!!, AuditLogAction.CREATE, AuditSubject.CONVERSATION, AuditLogOutcome.DENIED,
                "Attempted to send a message in conversation $id without access", client
            )
        }
        verify(messages, never()).saveAndFlush(any(MessageEntity::class.java))
    }

    @Test
    fun `unknown conversation leaves no entry`() {
        assertFailsWith<ConversationNotFoundException> { send(patient, UUID.randomUUID()) }
        assertFailsWith<ConversationNotFoundException> { reading(patient).getConversationById(UUID.randomUUID()) }
        verifyNoInteractions(audit)
    }
}
