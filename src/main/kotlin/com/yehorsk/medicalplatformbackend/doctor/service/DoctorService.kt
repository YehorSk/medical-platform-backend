package com.yehorsk.medicalplatformbackend.doctor.service

import com.yehorsk.medicalplatformbackend.audit_logs.database.model.AuditLogAction
import com.yehorsk.medicalplatformbackend.audit_logs.service.AuthEventService
import com.yehorsk.medicalplatformbackend.auth.database.entity.SessionEndReason
import com.yehorsk.medicalplatformbackend.auth.service.SessionService
import com.yehorsk.medicalplatformbackend.auth.service.dto.response.PagedResponseDto
import com.yehorsk.medicalplatformbackend.chat.database.repository.ConversationRepository
import com.yehorsk.medicalplatformbackend.common.domain.type.DoctorId
import com.yehorsk.medicalplatformbackend.common.domain.type.SpecializationId
import com.yehorsk.medicalplatformbackend.common.security.CurrentUserProvider
import com.yehorsk.medicalplatformbackend.common.service.dto.ApiResponseWithData
import com.yehorsk.medicalplatformbackend.doctor.database.repository.DoctorRepository
import com.yehorsk.medicalplatformbackend.doctor.database.repository.SpecializationRepository
import com.yehorsk.medicalplatformbackend.doctor.database.repository.specification.DoctorSpecification
import com.yehorsk.medicalplatformbackend.doctor.exceptions.types.*
import com.yehorsk.medicalplatformbackend.doctor.mappers.toDoctorResponseDto
import com.yehorsk.medicalplatformbackend.doctor.mappers.toDoctorSummaryDto
import com.yehorsk.medicalplatformbackend.doctor.mappers.toPatientHasDoctorResponseDto
import com.yehorsk.medicalplatformbackend.doctor.service.dto.request.ChangeDoctorApprovalStatusDto
import com.yehorsk.medicalplatformbackend.doctor.service.dto.request.GetDoctorsWithFilterDto
import com.yehorsk.medicalplatformbackend.doctor.service.dto.response.DoctorDetailsResponseDto
import com.yehorsk.medicalplatformbackend.doctor.service.dto.response.DoctorSummaryDto
import com.yehorsk.medicalplatformbackend.patient_doctor_access.database.repository.PatientHasDoctorRepository
import jakarta.transaction.Transactional
import org.springframework.data.domain.PageRequest
import org.springframework.data.domain.Pageable
import org.springframework.data.domain.Sort
import org.springframework.security.access.prepost.PreAuthorize
import org.springframework.stereotype.Service

@Service
class DoctorService(
    private val doctorRepository: DoctorRepository,
    private val specializationRepository: SpecializationRepository,
    private val patientHasDoctorRepository: PatientHasDoctorRepository,
    private val currentUserProvider: CurrentUserProvider,
    private val conversationRepository: ConversationRepository,
    private val authEventService: AuthEventService,
    private val sessionService: SessionService
) {

    @Transactional
    @PreAuthorize("hasRole('ROLE_PATIENT')")
    fun getDoctor(doctorId: DoctorId): DoctorDetailsResponseDto {
        val doctor = doctorRepository.findDoctorEntityById(doctorId)
            ?: throw DoctorDoesNotExistException()
        val patientId = currentUserProvider.getCurrentUserId()
        val patientHasDoctor = doctor.user?.let {
            patientHasDoctorRepository.getActiveRelation(patientId, it.id!!)
        }
        // Same rule as DoctorSpecification.visibleTo
        if (!doctor.approved && patientHasDoctor?.isApproved() != true) throw DoctorDoesNotExistException()

        val conversationId = if (patientHasDoctor?.isActive() == true) {
            conversationRepository.findByDoctorIdAndPatientId(patientHasDoctor.doctor.id!!, patientId)?.id
        } else null

        return DoctorDetailsResponseDto(
            doctor = doctor.toDoctorResponseDto(),
            access = patientHasDoctor?.toPatientHasDoctorResponseDto(),
            conversationId = conversationId
        )
    }

    @Transactional
    @PreAuthorize("isAuthenticated()")
    fun getAllDoctors(request: GetDoctorsWithFilterDto, pageable: Pageable): PagedResponseDto<DoctorSummaryDto> {
        val specs = DoctorSpecification.buildDynamicSpecification(request, currentUserProvider.getCurrentUserEntity())
        val pageRequest = PageRequest.of(
            pageable.pageNumber,
            pageable.pageSize.coerceAtMost(MAX_PAGE_SIZE),
            Sort.by("user.lastName", "user.firstName", "id")
        )
        val result = doctorRepository.findAll(specs, pageRequest)

        return PagedResponseDto(
            content = result.content.map { it.toDoctorSummaryDto() },
            page = result.number,
            size = result.size,
            hasNext = result.hasNext(),
            totalElements = result.totalElements,
            totalPages = result.totalPages
        )
    }

    @Transactional
    @PreAuthorize("hasRole('ROLE_DOCTOR')")
    fun setSpecialization(specializationId: SpecializationId){
        val specialization = specializationRepository.findSpecializationEntitiesById(specializationId)
            ?: throw SpecializationDoesNotExist()

        val doctor = currentUserProvider.getCurrentUserEntity().doctor
            ?: throw DoctorDoesNotExistException()

        doctor.specialization = specialization
    }

    @Transactional
    @PreAuthorize("hasRole('ROLE_DOCTOR')")
    fun removeSpecialization(){
        val doctor = currentUserProvider.getCurrentUserEntity().doctor
            ?: throw DoctorDoesNotExistException()

//        doctor.setSpecialization(null)
    }

    @Transactional
    @PreAuthorize("hasRole('ROLE_ADMIN')")
    fun changeDoctorApprovalStatus(request: ChangeDoctorApprovalStatusDto){
        val doctor = doctorRepository.findDoctorEntityById(request.doctorId)
            ?: throw DoctorDoesNotExistException()

        val user = currentUserProvider.getCurrentUserEntity()

        doctor.changeApprovalStatus(user, request.status)
        if (!request.status) {
            doctor.user?.let { sessionService.endAll(it.id!!, SessionEndReason.APPROVAL_WITHDRAWN) }
        }
        authEventService.recordAfterCommit(
            user.id!!, AuditLogAction.UPDATE,
            if (request.status) "Approved doctor ${doctor.id}" else "Withdrew approval of doctor ${doctor.id}"
        )
    }

    private companion object {
        const val MAX_PAGE_SIZE = 50
    }
}
