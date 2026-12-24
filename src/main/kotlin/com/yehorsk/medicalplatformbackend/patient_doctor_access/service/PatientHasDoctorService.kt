package com.yehorsk.medicalplatformbackend.patient_doctor_access.service

import com.yehorsk.medicalplatformbackend.audit_logs.database.model.AuditSubject
import com.yehorsk.medicalplatformbackend.audit_logs.database.model.AuditLogAction
import com.yehorsk.medicalplatformbackend.audit_logs.database.model.AuditLogOutcome
import com.yehorsk.medicalplatformbackend.audit_logs.service.AuditLogService
import com.yehorsk.medicalplatformbackend.common.domain.type.PatientHasDoctorId
import com.yehorsk.medicalplatformbackend.common.domain.type.UserId
import com.yehorsk.medicalplatformbackend.common.security.CurrentUserProvider
import com.yehorsk.medicalplatformbackend.patient_doctor_access.database.entity.AccessStatus
import com.yehorsk.medicalplatformbackend.patient_doctor_access.database.entity.PatientHasDoctorEntity
import com.yehorsk.medicalplatformbackend.patient_doctor_access.database.repository.PatientHasDoctorRepository
import com.yehorsk.medicalplatformbackend.patient_doctor_access.exceptions.types.AccessAlreadyApprovedException
import com.yehorsk.medicalplatformbackend.patient_doctor_access.exceptions.types.DoctorNotFoundException
import com.yehorsk.medicalplatformbackend.patient_doctor_access.exceptions.types.PatientNotFoundException
import com.yehorsk.medicalplatformbackend.patient_doctor_access.exceptions.types.RelationDoesNotExistException
import com.yehorsk.medicalplatformbackend.auth.database.entity.UserRole
import com.yehorsk.medicalplatformbackend.auth.database.repository.UserRepository
import com.yehorsk.medicalplatformbackend.chat.database.entity.ConversationEntity
import com.yehorsk.medicalplatformbackend.chat.database.repository.ConversationRepository
import com.yehorsk.medicalplatformbackend.chat.websocket.ConversationAccessRevokedEvent
import org.springframework.context.ApplicationEventPublisher
import com.yehorsk.medicalplatformbackend.doctor.mappers.toPatientHasDoctorResponseDto
import com.yehorsk.medicalplatformbackend.doctor.service.dto.response.PatientHasDoctorResponseDto
import com.yehorsk.medicalplatformbackend.medical_card.database.repository.MedicalCardRepository
import com.yehorsk.medicalplatformbackend.patient_doctor_access.exceptions.types.AccessNotApprovedException
import com.yehorsk.medicalplatformbackend.auth.service.dto.response.PagedResponseDto
import com.yehorsk.medicalplatformbackend.medical_card.database.entity.BloodType
import com.yehorsk.medicalplatformbackend.medical_card.database.entity.Gender
import com.yehorsk.medicalplatformbackend.patient_doctor_access.database.repository.specification.PatientHasDoctorSpecification
import com.yehorsk.medicalplatformbackend.patient_doctor_access.exceptions.types.InvalidPatientFilterException
import com.yehorsk.medicalplatformbackend.patient_doctor_access.service.dto.request.GetMyPatientsWithFilterDto
import com.yehorsk.medicalplatformbackend.patient_doctor_access.service.dto.response.MyPatientSummaryDto
import com.yehorsk.medicalplatformbackend.patient_doctor_access.service.mappers.toMyPatientSummaryDto
import jakarta.transaction.Transactional
import org.springframework.data.domain.PageRequest
import org.springframework.data.domain.Sort
import org.springframework.security.access.prepost.PreAuthorize
import org.springframework.stereotype.Service

@Service
class PatientHasDoctorService(
    private val repository: PatientHasDoctorRepository,
    private val medicalCardRepository: MedicalCardRepository,
    private val userRepository: UserRepository,
    private val currentUserProvider: CurrentUserProvider,
    private val conversationRepository: ConversationRepository,
    private val applicationEventPublisher: ApplicationEventPublisher,
    private val auditLogService: AuditLogService
) {

    /** Only the patient decides who sees their data: access is given directly, there are no requests to approve. */
    @Transactional
    @PreAuthorize("hasRole('ROLE_PATIENT')")
    fun patientGiveAccessToDoctor(doctorId: UserId): PatientHasDoctorResponseDto {
        val patient = currentUserProvider.getCurrentUserEntity()
        val patientId = patient.id!!
        val medicalCard = medicalCardRepository.findMedicalCardEntityByPatientId(patientId)
            ?: throw PatientNotFoundException()
        // Unknown, unapproved and non-doctor accounts all look the same to the caller
        val doctor = userRepository.findUserEntityById(doctorId)
            ?.takeIf { it.role == UserRole.DOCTOR && it.doctor?.approved == true }
            ?: throw DoctorNotFoundException()

        val existing = repository.getRelation(patientId, doctorId)
        if (existing?.isApproved() == true) throw AccessAlreadyApprovedException()

        val relation = if (existing != null) {
            existing.approve()
            existing.initiatedBy = UserRole.PATIENT
            existing
        } else {
            conversationRepository.saveAndFlush(
                ConversationEntity(
                    doctor = doctor,
                    patient = patient
                )
            )
            PatientHasDoctorEntity(
                medicalCard = medicalCard,
                doctor = doctor,
                initiatedBy = UserRole.PATIENT,
                status = AccessStatus.APPROVED
            )
        }

        // Flush now: a failed write must fail before the SUCCESS audit row (written in its own transaction)
        val saved = repository.saveAndFlush(relation)
        auditLogService.record(
            patient, medicalCard, AuditLogAction.UPDATE, AuditSubject.DOCTOR_ACCESS, AuditLogOutcome.SUCCESS,
            "Gave access to doctor $doctorId"
        )
        return saved.toPatientHasDoctorResponseDto()
    }

    @Transactional
    @PreAuthorize("hasRole('ROLE_PATIENT')")
    fun revokeAccess(relationId: PatientHasDoctorId): PatientHasDoctorResponseDto {
        val patient = currentUserProvider.getCurrentUserEntity()
        val patientId = patient.id!!
        val relation = repository.findById(relationId).orElseThrow { RelationDoesNotExistException() }

        // Someone else's relation looks like a missing one
        if (relation.medicalCard.patient?.id != patientId) {
            auditLogService.record(
                patient, relation.medicalCard, AuditLogAction.UPDATE, AuditSubject.DOCTOR_ACCESS, AuditLogOutcome.DENIED,
                "Attempted to revoke access $relationId of another patient"
            )
            throw RelationDoesNotExistException()
        }
        if (!relation.canRevoke()) throw AccessNotApprovedException()

        relation.revoke()
        val saved = repository.saveAndFlush(relation)
        val doctorId = saved.doctor.id!!
        auditLogService.record(
            patient, saved.medicalCard, AuditLogAction.UPDATE, AuditSubject.DOCTOR_ACCESS, AuditLogOutcome.SUCCESS,
            "Revoked access of doctor $doctorId"
        )

        conversationRepository.findByDoctorIdAndPatientId(doctorId, patientId)?.let { conversation ->
            applicationEventPublisher.publishEvent(
                ConversationAccessRevokedEvent(
                    conversationId = conversation.id!!,
                    participantIds = listOf(doctorId, patientId)
                )
            )
        }

        return saved.toPatientHasDoctorResponseDto()
    }

    @Transactional
    @PreAuthorize("hasRole('ROLE_DOCTOR')")
    fun searchMyPatients(
        request: GetMyPatientsWithFilterDto,
        page: Int,
        size: Int
    ): PagedResponseDto<MyPatientSummaryDto> {
        validateFilter(request)
        val doctorId = currentUserProvider.getCurrentUserId()

        val spec = PatientHasDoctorSpecification.buildDynamicSpecification(request, doctorId)
        val pageRequest = PageRequest.of(
            page.coerceAtLeast(0),
            size.coerceIn(1, MAX_PAGE_SIZE),
            Sort.by(request.sortDirection, "medicalCard.patient.lastName", "medicalCard.patient.firstName")
        )
        val result = repository.findAll(spec, pageRequest)

        return PagedResponseDto(
            content = result.content.map { it.toMyPatientSummaryDto() },
            page = result.number,
            size = result.size,
            hasNext = result.hasNext(),
            totalElements = result.totalElements,
            totalPages = result.totalPages
        )
    }

    private fun validateFilter(request: GetMyPatientsWithFilterDto) {
        if (request.search != null && request.search.length > MAX_SEARCH_LENGTH) {
            throw InvalidPatientFilterException("Search text must be at most $MAX_SEARCH_LENGTH characters")
        }
        if (request.genders != null && request.genders.size > Gender.entries.size) {
            throw InvalidPatientFilterException("Too many genders")
        }
        if (request.bloodTypes != null && request.bloodTypes.size > BloodType.entries.size) {
            throw InvalidPatientFilterException("Too many blood types")
        }
        if (request.bornFrom != null && request.bornTo != null && request.bornFrom.isAfter(request.bornTo)) {
            throw InvalidPatientFilterException("'bornFrom' must not be after 'bornTo'")
        }
    }

    private companion object {
        const val MAX_PAGE_SIZE = 50
        const val MAX_SEARCH_LENGTH = 100
    }

}