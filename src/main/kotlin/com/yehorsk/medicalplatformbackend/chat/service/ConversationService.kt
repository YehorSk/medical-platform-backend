package com.yehorsk.medicalplatformbackend.chat.service
import com.yehorsk.medicalplatformbackend.audit_logs.database.model.AuditSubject
import com.yehorsk.medicalplatformbackend.audit_logs.database.model.AuditLogAction
import com.yehorsk.medicalplatformbackend.audit_logs.database.model.AuditLogOutcome
import com.yehorsk.medicalplatformbackend.audit_logs.service.AuditLogService
import com.yehorsk.medicalplatformbackend.chat.database.entity.ConversationEntity
import com.yehorsk.medicalplatformbackend.chat.database.repository.ConversationRepository
import com.yehorsk.medicalplatformbackend.chat.database.repository.MessageRepository
import com.yehorsk.medicalplatformbackend.chat.service.dto.response.ConversationResponseDto
import com.yehorsk.medicalplatformbackend.chat.service.dto.response.MessageResponseDto
import com.yehorsk.medicalplatformbackend.chat.service.exceptions.types.ConversationNotFoundException
import com.yehorsk.medicalplatformbackend.chat.service.exceptions.types.MessageNotFoundException
import com.yehorsk.medicalplatformbackend.chat.service.mappers.toConversationResponseDto
import com.yehorsk.medicalplatformbackend.chat.service.mappers.toMessageResponseDto
import com.yehorsk.medicalplatformbackend.chat.service.mappers.toParticipantDto
import com.yehorsk.medicalplatformbackend.common.domain.type.ConversationId
import com.yehorsk.medicalplatformbackend.common.domain.type.MessageId
import com.yehorsk.medicalplatformbackend.common.domain.type.UserId
import com.yehorsk.medicalplatformbackend.common.security.CurrentUserProvider
import com.yehorsk.medicalplatformbackend.patient_doctor_access.database.repository.PatientHasDoctorRepository
import org.springframework.data.domain.PageRequest
import org.springframework.stereotype.Service

@Service
class ConversationService(
    private val conversationRepository: ConversationRepository,
    private val messageRepository: MessageRepository,
    private val patientHasDoctorRepository: PatientHasDoctorRepository,
    private val currentUserProvider: CurrentUserProvider,
    private val auditLogService: AuditLogService
) {

    companion object {
        private const val MAX_PAGE_SIZE = 100
    }

    fun getConversationMessages(
        conversationId: ConversationId,
        pageSize: Int,
        before: MessageId? = null
    ): List<MessageResponseDto>{
        val userId = currentUserProvider.getCurrentUserId()
        val conversation = conversationRepository.findConversationEntityByParticipantId(
            conversationId = conversationId,
            userId = userId
        ) ?: denyAccess(conversationId, userId)
        if (!canRead(conversation, userId)) denyAccess(conversationId, userId)

        val pageable = PageRequest.of(0, pageSize.coerceIn(1, MAX_PAGE_SIZE))
        val page = if (before == null) {
            messageRepository.findByConversationIdOrderByCreatedAtDescIdDesc(conversationId, pageable)
        } else {
            val message = messageRepository.findByIdAndConversationId(before, conversationId)
                ?: throw MessageNotFoundException()
            messageRepository.findOlderMessages(conversationId, message.createdAt, before, pageable)
        }
        val messages = page.content
            .asReversed()
            .map {
                it.toMessageResponseDto()
            }

        auditLogService.recordForPatient(
            userId, conversation.patient.id!!, AuditLogAction.READ, AuditSubject.CONVERSATION, AuditLogOutcome.SUCCESS,
            if (before == null) "Opened messages of conversation $conversationId"
            else "Opened older messages of conversation $conversationId"
        )
        return messages
    }

    fun getConversationById(
        conversationId: ConversationId
    ): ConversationResponseDto {
        val userId = currentUserProvider.getCurrentUserId()
        val conversation = conversationRepository.findConversationEntityByParticipantId(
            conversationId = conversationId,
            userId = userId
        ) ?: denyAccess(conversationId, userId)

        val active = isActive(conversation)
        if (!active && conversation.doctor.id == userId) denyAccess(conversationId, userId)

        return conversation.toConversationResponseDto(active = active)
    }

    fun findConversationByUser(): List<ConversationResponseDto> {
        val userId = currentUserProvider.getCurrentUserId()
        val conversations = conversationRepository.findAllByParticipantId(userId)
        val conversationIds = conversations.mapNotNull { it.id }
        val latestMessages = messageRepository
            .findLatestMessagesByConversationIds(conversationIds.toSet())
            .associateBy { it.conversationId }

        val approvedPatientIds by lazy { patientHasDoctorRepository.findApprovedPatientIds(userId).toSet() }
        val approvedDoctorIds by lazy { patientHasDoctorRepository.findApprovedDoctorIds(userId).toSet() }

        return conversations.map {
            val isDoctorSide = it.doctor.id == userId
            val active = if (isDoctorSide) it.patient.id in approvedPatientIds
            else it.doctor.id in approvedDoctorIds

            ConversationResponseDto(
                id = it.id!!,
                patient = it.patient.toParticipantDto(),
                doctor = it.doctor.toParticipantDto(),
                doctorId = it.doctor.doctor?.id,
                lastMessageAt = it.lastMessageAt,
                lastMessage = if (isDoctorSide && !active) null
                else latestMessages[it.id]?.toMessageResponseDto(),
                active = active
            )
        }
    }

    private fun denyAccess(conversationId: ConversationId, userId: UserId): Nothing {
        conversationRepository.findPatientIdById(conversationId)?.let { patientId ->
            auditLogService.recordForPatient(
                userId, patientId, AuditLogAction.READ, AuditSubject.CONVERSATION, AuditLogOutcome.DENIED,
                "Attempted to open conversation $conversationId without access"
            )
        }
        throw ConversationNotFoundException()
    }

    private fun isActive(conversation: ConversationEntity): Boolean =
        patientHasDoctorRepository.getRelation(
            patientId = conversation.patient.id!!,
            doctorId = conversation.doctor.id!!
        )?.isApproved() == true

    private fun canRead(conversation: ConversationEntity, userId: UserId): Boolean =
        conversation.patient.id == userId || isActive(conversation)
}
