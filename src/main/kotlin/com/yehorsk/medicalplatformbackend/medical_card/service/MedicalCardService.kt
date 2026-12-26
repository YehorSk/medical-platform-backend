package com.yehorsk.medicalplatformbackend.medical_card.service

import com.yehorsk.medicalplatformbackend.common.i18n.localized
import com.yehorsk.medicalplatformbackend.audit_logs.database.model.AuditSubject
import com.yehorsk.medicalplatformbackend.medical_card.database.entity.MedicalCardEntity
import com.yehorsk.medicalplatformbackend.audit_logs.database.model.AuditLogAction
import com.yehorsk.medicalplatformbackend.audit_logs.database.model.AuditLogOutcome
import com.yehorsk.medicalplatformbackend.audit_logs.service.AuditLogService
import com.yehorsk.medicalplatformbackend.auth.database.entity.UserRole
import com.yehorsk.medicalplatformbackend.common.domain.events.audit.AuditLogEvent
import com.yehorsk.medicalplatformbackend.common.domain.type.UserId
import com.yehorsk.medicalplatformbackend.common.infra.EventPublisher
import com.yehorsk.medicalplatformbackend.common.security.CurrentUserProvider
import com.yehorsk.medicalplatformbackend.medical_card.database.repository.MedicalCardRepository
import com.yehorsk.medicalplatformbackend.medical_card.exceptions.types.InvalidMedicalCardDataException
import com.yehorsk.medicalplatformbackend.medical_card.service.dto.request.UpdateMedicalCardRequestDto
import com.yehorsk.medicalplatformbackend.medical_card.service.dto.response.MedicalCardResponseDto
import com.yehorsk.medicalplatformbackend.medical_card.service.mappers.toMedicalCardResponseDto
import com.yehorsk.medicalplatformbackend.patient_doctor_access.database.entity.AccessStatus
import com.yehorsk.medicalplatformbackend.patient_doctor_access.exceptions.types.PatientNotFoundException
import jakarta.transaction.Transactional
import org.springframework.security.access.prepost.PreAuthorize
import org.springframework.stereotype.Service
import java.time.LocalDate

@Service
class MedicalCardService(
    private val medicalCardRepository: MedicalCardRepository,
    private val currentUserProvider: CurrentUserProvider,
    private val auditLogService: AuditLogService,
    private val eventPublisher: EventPublisher
) {

    @Transactional
    @PreAuthorize("isAuthenticated()")
    fun getMedicalCardByPatientId(patientId: UserId): MedicalCardResponseDto {
        val user = currentUserProvider.getCurrentUserEntity()
        val userId = user.id ?: throw PatientNotFoundException()
        val medicalCard = medicalCardRepository.findMedicalCardEntityByPatientId(patientId)
            ?: throw PatientNotFoundException()

        if (user.role != UserRole.DOCTOR) {
            auditLogService.record(
                user, medicalCard, AuditLogAction.READ, AuditSubject.MEDICAL_CARD, AuditLogOutcome.DENIED,
                "User with role ${user.role} attempted to access patient medical card"
            )
            throw PatientNotFoundException()
        }

        val access = medicalCard.doctors.firstOrNull { it.doctor.id == userId }
        if (access?.status != AccessStatus.APPROVED) {
            val reason = access?.let { "access status is ${it.status}" } ?: "no access request"
            auditLogService.record(
                user, medicalCard, AuditLogAction.READ, AuditSubject.MEDICAL_CARD, AuditLogOutcome.DENIED,
                "Doctor attempted to access patient medical card without approved access ($reason)"
            )
            throw PatientNotFoundException()
        }

        auditLogService.record(
            user, medicalCard, AuditLogAction.READ, AuditSubject.MEDICAL_CARD, AuditLogOutcome.SUCCESS,
            "Doctor accessed patient medical card"
        )

        eventPublisher.publishAfterCommit(
            AuditLogEvent.MedicalCardAccessed(
                patientId = patientId,
                doctorId = userId
            )
        )

        return medicalCard.toMedicalCardResponseDto()
    }

    @Transactional
    @PreAuthorize("hasRole('ROLE_PATIENT')")
    fun getMyMedicalCard(): MedicalCardResponseDto {
        val user = currentUserProvider.getCurrentUserEntity()
        val userId = user.id ?: throw PatientNotFoundException()

        val medicalCard = medicalCardRepository.findMedicalCardEntityByPatientId(userId)
            ?: throw PatientNotFoundException()

        auditLogService.record(
            user, medicalCard, AuditLogAction.READ, AuditSubject.MEDICAL_CARD, AuditLogOutcome.SUCCESS, "Viewed own medical card"
        )
        return medicalCard.toMedicalCardResponseDto()
    }

    @Transactional
    @PreAuthorize("hasRole('ROLE_PATIENT')")
    fun updateMyMedicalCard(request: UpdateMedicalCardRequestDto): MedicalCardResponseDto {
        val user = currentUserProvider.getCurrentUserEntity()
        val userId = user.id ?: throw PatientNotFoundException()

        val medicalCard = medicalCardRepository.findMedicalCardEntityByPatientId(userId)
            ?: throw PatientNotFoundException()

        val before = medicalCard.editableFields()

        request.dateOfBirth?.let {
            medicalCard.dateOfBirth = try {
                LocalDate.parse(it)
            } catch (_: Exception) {
                throw InvalidMedicalCardDataException(localized("error.medical-card.invalid-date-of-birth"))
            }
        }

        request.bloodType?.let { medicalCard.bloodType = it }
        request.gender?.let { medicalCard.gender = it }
        request.insuranceCompany?.let { medicalCard.insuranceCompany = it }

        if (request.insuranceNumber != null) medicalCard.insuranceNumber = request.insuranceNumber

        val saved = medicalCardRepository.saveAndFlush(medicalCard)

        // Names of the changed fields only, never their values
        val changed = saved.editableFields().filter { (name, value) -> before[name] != value }.keys
        if (changed.isNotEmpty()) {
            auditLogService.record(
                user, saved, AuditLogAction.UPDATE, AuditSubject.MEDICAL_CARD, AuditLogOutcome.SUCCESS,
                "Updated own medical card: ${changed.joinToString()}"
            )
        }
        return saved.toMedicalCardResponseDto()
    }

    private fun MedicalCardEntity.editableFields(): Map<String, Any?> = mapOf(
        "dateOfBirth" to dateOfBirth,
        "bloodType" to bloodType,
        "gender" to gender,
        "insuranceCompany" to insuranceCompany,
        "insuranceNumber" to insuranceNumber
    )
}
