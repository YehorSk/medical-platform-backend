package com.yehorsk.medicalplatformbackend.chat.service

import com.yehorsk.medicalplatformbackend.audit_logs.database.model.AuditSubject
import com.yehorsk.medicalplatformbackend.common.domain.type.ConversationId
import com.yehorsk.medicalplatformbackend.audit_logs.service.AuditClient
import com.yehorsk.medicalplatformbackend.audit_logs.database.model.AuditLogAction
import com.yehorsk.medicalplatformbackend.audit_logs.database.model.AuditLogOutcome
import com.yehorsk.medicalplatformbackend.audit_logs.service.AuditLogService
import com.yehorsk.medicalplatformbackend.auth.database.repository.UserRepository
import com.yehorsk.medicalplatformbackend.chat.database.entity.MessageEntity
import com.yehorsk.medicalplatformbackend.chat.database.repository.ConversationRepository
import com.yehorsk.medicalplatformbackend.chat.database.repository.MessageRepository
import com.yehorsk.medicalplatformbackend.chat.service.dto.request.SendMessageRequestDto
import com.yehorsk.medicalplatformbackend.chat.service.dto.response.MessageResponseDto
import com.yehorsk.medicalplatformbackend.chat.service.exceptions.types.ConversationNotActiveException
import com.yehorsk.medicalplatformbackend.chat.service.exceptions.types.ConversationNotFoundException
import com.yehorsk.medicalplatformbackend.patient_doctor_access.database.repository.PatientHasDoctorRepository
import com.yehorsk.medicalplatformbackend.chat.service.mappers.toMessageResponseDto
import com.yehorsk.medicalplatformbackend.common.domain.events.conversation.ConversationEvent
import com.yehorsk.medicalplatformbackend.common.domain.type.UserId
import com.yehorsk.medicalplatformbackend.common.infra.EventPublisher
import com.yehorsk.medicalplatformbackend.common.security.CurrentUserProvider
import org.springframework.cache.annotation.CacheEvict
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

@Service
class MessageService(
    private val conversationRepository: ConversationRepository,
    private val messageRepository: MessageRepository,
    private val userRepository: UserRepository,
    private val patientHasDoctorRepository: PatientHasDoctorRepository,
    private val eventPublisher: EventPublisher,
    private val auditLogService: AuditLogService
) {

    @Transactional
    @CacheEvict(value = ["messages"], key = "#request.conversationId")
    fun sendMessage(senderId: UserId, request: SendMessageRequestDto, client: AuditClient? = null): SentMessage {
        val conversation = conversationRepository
            .findConversationEntityByParticipantId(request.conversationId, senderId)
            ?: run {
                conversationRepository.findPatientIdById(request.conversationId)
                    ?.let { auditDenied(senderId, it, request.conversationId, client) }
                throw ConversationNotFoundException()
            }

        val relation = patientHasDoctorRepository.getRelation(
            patientId = conversation.patient.id!!,
            doctorId = conversation.doctor.id!!
        )
        if (relation?.isApproved() != true) {
            auditDenied(senderId, conversation.patient.id!!, request.conversationId, client)
            throw ConversationNotActiveException()
        }

        val sender = userRepository.findUserEntityById(senderId)
            ?: throw ConversationNotFoundException()

        val message = messageRepository.saveAndFlush(
            MessageEntity(
                conversationId = request.conversationId,
                conversation = conversation,
                content = request.content,
                sender = sender
            )
        )

        conversation.lastMessageAt = message.createdAt

        val doctorId = conversation.doctor.id!!
        val patientId = conversation.patient.id!!

        auditLogService.recordForPatient(
            senderId, patientId, AuditLogAction.CREATE, AuditSubject.CONVERSATION, AuditLogOutcome.SUCCESS,
            "Sent message ${message.id} in conversation ${request.conversationId}", client
        )

        val recipientId = if (senderId == doctorId) patientId else doctorId

        eventPublisher.publishAfterCommit(
            ConversationEvent.NewMessage(
                senderId = senderId,
                recipient = recipientId,
                senderUsername = "${sender.firstName} ${sender.lastName}",
                conversationId = request.conversationId
            )
        )

        return SentMessage(message.toMessageResponseDto(), listOf(doctorId, patientId))
    }

    private fun auditDenied(senderId: UserId, patientId: UserId, conversationId: ConversationId, client: AuditClient?) =
        auditLogService.recordForPatient(
            senderId, patientId, AuditLogAction.CREATE, AuditSubject.CONVERSATION, AuditLogOutcome.DENIED,
            "Attempted to send a message in conversation $conversationId without access", client
        )
}

data class SentMessage(
    val message: MessageResponseDto,
    val participantIds: List<UserId>
)