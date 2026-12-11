package com.yehorsk.medicalplatformbackend.chat.service
import com.yehorsk.medicalplatformbackend.chat.database.entity.ConversationEntity
import com.yehorsk.medicalplatformbackend.chat.database.repository.ConversationRepository
import com.yehorsk.medicalplatformbackend.chat.database.repository.MessageRepository
import com.yehorsk.medicalplatformbackend.chat.service.dto.response.ConversationResponseDto
import com.yehorsk.medicalplatformbackend.chat.service.dto.response.MessageResponseDto
import com.yehorsk.medicalplatformbackend.chat.service.exceptions.types.ConversationNotFoundException
import com.yehorsk.medicalplatformbackend.chat.service.mappers.toConversationResponseDto
import com.yehorsk.medicalplatformbackend.chat.service.mappers.toMessageResponseDto
import com.yehorsk.medicalplatformbackend.chat.service.mappers.toParticipantDto
import com.yehorsk.medicalplatformbackend.common.domain.type.ConversationId
import com.yehorsk.medicalplatformbackend.common.domain.type.UserId
import com.yehorsk.medicalplatformbackend.common.security.CurrentUserProvider
import com.yehorsk.medicalplatformbackend.patient_doctor_access.database.repository.PatientHasDoctorRepository
import org.springframework.data.domain.PageRequest
import org.springframework.stereotype.Service

/**
 * A conversation is "active" while the doctor has APPROVED access to the patient. Without it the doctor
 * can't read the history (404, like a missing conversation) and only sees the conversation in their list,
 * without its last message. The patient always keeps their own history.
 */
@Service
class ConversationService(
    private val conversationRepository: ConversationRepository,
    private val messageRepository: MessageRepository,
    private val patientHasDoctorRepository: PatientHasDoctorRepository,
    private val currentUserProvider: CurrentUserProvider
) {

    companion object {
        private const val MAX_PAGE_SIZE = 100
    }

    fun getConversationMessages(
        conversationId: ConversationId,
        pageSize: Int
    ): List<MessageResponseDto>{
        val userId = currentUserProvider.getCurrentUserId()
        val conversation = conversationRepository.findConversationEntityByParticipantId(
            conversationId = conversationId,
            userId = userId
        ) ?: throw ConversationNotFoundException()
        if (!canRead(conversation, userId)) throw ConversationNotFoundException()

        return messageRepository
            .findByConversationIdOrderByCreatedAtDesc(
                conversationId,
                pageable = PageRequest.of(0, pageSize.coerceIn(1, MAX_PAGE_SIZE))
            )
            .content
            .asReversed()
            .map {
                it.toMessageResponseDto()
            }
    }

    fun getConversationById(
        conversationId: ConversationId
    ): ConversationResponseDto {
        val userId = currentUserProvider.getCurrentUserId()
        val conversation = conversationRepository.findConversationEntityByParticipantId(
            conversationId = conversationId,
            userId = userId
        ) ?: throw ConversationNotFoundException ()

        val active = isActive(conversation)
        // A doctor without APPROVED access opens nothing, the conversation itself included
        if (!active && conversation.doctor.id == userId) throw ConversationNotFoundException()

        return conversation.toConversationResponseDto(active = active)
    }

    fun findConversationByUser(): List<ConversationResponseDto> {
        val userId = currentUserProvider.getCurrentUserId()
        val conversations = conversationRepository.findAllByParticipantId(userId)
        val conversationIds = conversations.mapNotNull { it.id }
        val latestMessages = messageRepository
            .findLatestMessagesByConversationIds(conversationIds.toSet())
            .associateBy { it.conversationId }

        // One query each instead of one per conversation; a user may be on either side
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
                lastMessageAt = it.lastMessageAt,
                // The doctor loses the content with the access; the patient always sees it
                lastMessage = if (isDoctorSide && !active) null
                else latestMessages[it.id]?.toMessageResponseDto(),
                active = active
            )
        }
    }

    private fun isActive(conversation: ConversationEntity): Boolean =
        patientHasDoctorRepository.getRelation(
            patientId = conversation.patient.id!!,
            doctorId = conversation.doctor.id!!
        )?.isApproved() == true

    // The patient may always read their history; the doctor only with APPROVED access
    private fun canRead(conversation: ConversationEntity, userId: UserId): Boolean =
        conversation.patient.id == userId || isActive(conversation)
}
