package com.yehorsk.medicalplatformbackend.patient_doctor_access.service

import com.yehorsk.medicalplatformbackend.common.domain.type.PatientHasDoctorId
import com.yehorsk.medicalplatformbackend.common.domain.type.UserId
import com.yehorsk.medicalplatformbackend.common.exceptions.types.AccessDeniedException
import com.yehorsk.medicalplatformbackend.common.security.CurrentUserProvider
import com.yehorsk.medicalplatformbackend.patient_doctor_access.database.entity.AccessStatus
import com.yehorsk.medicalplatformbackend.patient_doctor_access.database.entity.PatientHasDoctorEntity
import com.yehorsk.medicalplatformbackend.patient_doctor_access.database.repository.PatientHasDoctorRepository
import com.yehorsk.medicalplatformbackend.patient_doctor_access.exceptions.types.AccessAlreadyApprovedException
import com.yehorsk.medicalplatformbackend.patient_doctor_access.exceptions.types.AccessRequestAlreadyExistsException
import com.yehorsk.medicalplatformbackend.patient_doctor_access.exceptions.types.DoctorNotFoundException
import com.yehorsk.medicalplatformbackend.patient_doctor_access.exceptions.types.PatientNotFoundException
import com.yehorsk.medicalplatformbackend.patient_doctor_access.exceptions.types.RelationDoesNotExistException
import com.yehorsk.medicalplatformbackend.patient_doctor_access.service.dto.response.PatientHasDoctorResponse
import com.yehorsk.medicalplatformbackend.patient_doctor_access.service.mappers.toPatientHasDoctorResponse
import com.yehorsk.medicalplatformbackend.auth.database.entity.UserRole
import com.yehorsk.medicalplatformbackend.auth.database.repository.UserRepository
import com.yehorsk.medicalplatformbackend.chat.database.entity.ConversationEntity
import com.yehorsk.medicalplatformbackend.chat.database.repository.ConversationRepository
import com.yehorsk.medicalplatformbackend.chat.websocket.ConversationAccessRevokedEvent
import org.springframework.context.ApplicationEventPublisher
import com.yehorsk.medicalplatformbackend.doctor.mappers.toPatientHasDoctorResponseDto
import com.yehorsk.medicalplatformbackend.doctor.service.dto.response.PatientHasDoctorResponseDto
import com.yehorsk.medicalplatformbackend.medical_card.database.repository.MedicalCardRepository
import com.yehorsk.medicalplatformbackend.patient_doctor_access.exceptions.types.AccessAlreadyRejectedException
import com.yehorsk.medicalplatformbackend.auth.service.dto.response.PagedResponseDto
import com.yehorsk.medicalplatformbackend.medical_card.database.entity.BloodType
import com.yehorsk.medicalplatformbackend.medical_card.database.entity.Gender
import com.yehorsk.medicalplatformbackend.patient_doctor_access.database.repository.specification.PatientHasDoctorSpecification
import com.yehorsk.medicalplatformbackend.patient_doctor_access.exceptions.types.InvalidPatientFilterException
import com.yehorsk.medicalplatformbackend.patient_doctor_access.service.dto.request.GetMyPatientsWithFilterDto
import com.yehorsk.medicalplatformbackend.patient_doctor_access.service.dto.response.MyPatientSummaryDto
import com.yehorsk.medicalplatformbackend.patient_doctor_access.service.mappers.toMyPatientSummaryDto
import jakarta.transaction.Transactional
import org.slf4j.LoggerFactory
import org.springframework.data.domain.PageRequest
import org.springframework.data.domain.Sort
import org.springframework.data.jpa.domain.Specification
import org.springframework.security.access.prepost.PreAuthorize
import org.springframework.stereotype.Service

@Service
class PatientHasDoctorService(
    private val repository: PatientHasDoctorRepository,
    private val medicalCardRepository: MedicalCardRepository,
    private val userRepository: UserRepository,
    private val currentUserProvider: CurrentUserProvider,
    private val conversationRepository: ConversationRepository,
    private val applicationEventPublisher: ApplicationEventPublisher
) {

    private val logger = LoggerFactory.getLogger(PatientHasDoctorService::class.java)

    @Transactional
    @PreAuthorize("hasRole('ROLE_PATIENT')")
    fun patientRequestDoctor(doctorId: UserId) : PatientHasDoctorResponseDto {
        val patientId = currentUserProvider.getCurrentUserId()
        logger.debug("*** patientRequestDoctor => patientId: {}, doctorId: {}", patientId, doctorId)
        return createAccessRequest(patientId, doctorId, UserRole.PATIENT)
    }

    @Transactional
    @PreAuthorize("hasRole('ROLE_DOCTOR')")
    fun doctorRequestPatient(patientId: UserId) : PatientHasDoctorResponseDto {
        val doctorId = currentUserProvider.getCurrentUserId()
        logger.debug("*** doctorRequestPatient => patientId: {}, doctorId: {}", patientId, doctorId)
        return createAccessRequest(patientId, doctorId, UserRole.DOCTOR)
    }

    @Transactional
    @PreAuthorize("hasRole('ROLE_PATIENT')")
    fun patientGiveAccessToDoctor(doctorId: UserId) : PatientHasDoctorResponseDto {
        val patientId = currentUserProvider.getCurrentUserId()
        logger.debug("*** patientGiveAccessToDoctor => patientId: {}, doctorId: {}", patientId, doctorId)
        return createAccessRequest(patientId, doctorId, UserRole.PATIENT, AccessStatus.APPROVED)
    }

    private fun createAccessRequest(
        patientId: UserId,
        doctorId: UserId,
        userRole: UserRole,
        status: AccessStatus = AccessStatus.PENDING
    ): PatientHasDoctorResponseDto {
        val medicalCard = medicalCardRepository.findMedicalCardEntityByPatientId(patientId)
            ?: throw PatientNotFoundException()
        val patient = userRepository.findUserEntityById(patientId)
            ?: throw PatientNotFoundException()
        val doctor = userRepository.findUserEntityById(doctorId)
            ?: throw DoctorNotFoundException()

        val existing = repository.getRelation(patientId, doctorId)

        val saved = if(existing != null) {
            when (existing.status) {
                AccessStatus.PENDING -> {
                    throw AccessRequestAlreadyExistsException()
                }
                AccessStatus.APPROVED -> {
                    throw AccessAlreadyApprovedException()
                }
                AccessStatus.REJECTED,
                AccessStatus.REVOKED -> {
                    existing.status = status
                    existing.initiatedBy = userRole
                    repository.save(existing)
                }
            }
        }else{
            conversationRepository.saveAndFlush(
                ConversationEntity(
                    doctor = doctor,
                    patient = patient
                )
            )
            repository.save(
                PatientHasDoctorEntity(
                    medicalCard = medicalCard,
                    doctor = doctor,
                    initiatedBy = userRole,
                    status = status
                )
            )
        }

        return saved.toPatientHasDoctorResponseDto()
    }

    @Transactional
    @PreAuthorize("hasRole('ROLE_PATIENT')")
    fun approveAccess(relationId: PatientHasDoctorId) : PatientHasDoctorResponseDto{
        val userId = currentUserProvider.getCurrentUserId()
        val relation = repository.findRelationByIdAndPatientId(patientHasDoctorId = relationId, patientId = userId)
            ?: throw RelationDoesNotExistException()

        if(relation.status == AccessStatus.APPROVED) {
            throw AccessAlreadyApprovedException()
        }

        relation.approve()
        return relation.toPatientHasDoctorResponseDto()
    }

    @Transactional
    @PreAuthorize("hasRole('ROLE_PATIENT')")
    fun rejectAccess(relationId: PatientHasDoctorId) : PatientHasDoctorResponseDto{
        val userId = currentUserProvider.getCurrentUserId()
        val relation = repository.findRelationByIdAndPatientId(patientHasDoctorId = relationId, patientId = userId)
            ?: throw RelationDoesNotExistException()

        if(relation.status == AccessStatus.REJECTED) {
            throw AccessAlreadyRejectedException()
        }

        relation.reject()
        return relation.toPatientHasDoctorResponseDto()
    }

    @Transactional
    @PreAuthorize("hasRole('ROLE_PATIENT')")
    fun revokeAccess(relationId: PatientHasDoctorId) : PatientHasDoctorResponseDto{
        val userId = currentUserProvider.getCurrentUserId()
        val relation = repository.findRelationByIdAndPatientId(patientHasDoctorId = relationId, patientId = userId)
            ?: throw RelationDoesNotExistException()
        val user = currentUserProvider.getCurrentUserEntity()
        when (user.role) {
            UserRole.DOCTOR -> {
                if (relation.doctor.id != user.id) {
                    throw AccessDeniedException()
                }
                relation.revoke()
            }
            UserRole.PATIENT -> {
                if (relation.medicalCard.patient!!.id != user.id) {
                    throw AccessDeniedException()
                }
                relation.revoke()
            }
            else -> throw AccessDeniedException()
        }

        val doctorId = relation.doctor.id!!
        val patientId = relation.medicalCard.patient!!.id!!
        conversationRepository.findByDoctorIdAndPatientId(doctorId, patientId)?.let { conversation ->
            applicationEventPublisher.publishEvent(
                ConversationAccessRevokedEvent(
                    conversationId = conversation.id!!,
                    participantIds = listOf(doctorId, patientId)
                )
            )
        }

        return relation.toPatientHasDoctorResponseDto()
    }

    @Transactional
    @PreAuthorize("hasRole('ROLE_DOCTOR')")
    fun getPendingRequestsForDoctor(): List<PatientHasDoctorResponse>{
        val doctorId = currentUserProvider.getCurrentUserId()
        return findRelations(
            PatientHasDoctorSpecification.hasDoctor(doctorId)
                .and(PatientHasDoctorSpecification.hasStatus(AccessStatus.PENDING))
        )
    }

    @Transactional
    @PreAuthorize("hasRole('ROLE_DOCTOR') or hasRole('ROLE_PATIENT')")
    fun getAllRequests(): List<PatientHasDoctorResponse>{
        val user = currentUserProvider.getCurrentUserEntity()
        val spec = when (user.role) {
            UserRole.DOCTOR -> PatientHasDoctorSpecification.hasDoctor(user.id!!)
            UserRole.PATIENT -> PatientHasDoctorSpecification.hasPatient(user.id!!)
            else -> throw AccessDeniedException()
        }
        return findRelations(spec)
    }

    @Transactional
    @PreAuthorize("hasRole('ROLE_PATIENT')")
    fun getMyDoctors(): List<PatientHasDoctorResponse>{
        val patientId = currentUserProvider.getCurrentUserId()
        return findRelations(
            PatientHasDoctorSpecification.hasPatient(patientId)
                .and(PatientHasDoctorSpecification.hasStatus(AccessStatus.APPROVED))
        )
    }

    @Transactional
    @PreAuthorize("hasRole('ROLE_PATIENT')")
    fun getPendingDoctors(): List<PatientHasDoctorResponse>{
        val patientId = currentUserProvider.getCurrentUserId()
        return findRelations(
            PatientHasDoctorSpecification.hasPatient(patientId)
                .and(PatientHasDoctorSpecification.hasStatus(AccessStatus.PENDING))
        )
    }

    // Newest relations first, so the order is stable between calls
    private fun findRelations(spec: Specification<PatientHasDoctorEntity>): List<PatientHasDoctorResponse> =
        repository.findAll(spec, Sort.by(Sort.Direction.DESC, "createdAt"))
            .map { it.toPatientHasDoctorResponse() }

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