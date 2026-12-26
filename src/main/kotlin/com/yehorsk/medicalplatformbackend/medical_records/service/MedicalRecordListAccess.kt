package com.yehorsk.medicalplatformbackend.medical_records.service

import com.yehorsk.medicalplatformbackend.common.i18n.localized
import com.yehorsk.medicalplatformbackend.audit_logs.database.model.AuditSubject
import com.yehorsk.medicalplatformbackend.audit_logs.database.model.AuditLogAction
import com.yehorsk.medicalplatformbackend.audit_logs.database.model.AuditLogOutcome
import com.yehorsk.medicalplatformbackend.audit_logs.service.AuditLogService
import com.yehorsk.medicalplatformbackend.auth.database.entity.UserEntity
import com.yehorsk.medicalplatformbackend.auth.database.entity.UserRole
import com.yehorsk.medicalplatformbackend.medical_records.exceptions.types.InvalidMedicalRecordFilterException
import com.yehorsk.medicalplatformbackend.common.domain.type.UserId
import com.yehorsk.medicalplatformbackend.common.security.CurrentUserProvider
import com.yehorsk.medicalplatformbackend.medical_card.database.entity.MedicalCardEntity
import com.yehorsk.medicalplatformbackend.medical_card.database.repository.MedicalCardRepository
import com.yehorsk.medicalplatformbackend.patient_doctor_access.exceptions.types.PatientNotFoundException
import org.springframework.data.domain.PageRequest
import org.springframework.data.domain.Sort
import org.springframework.stereotype.Component

internal fun UserEntity.displayName(): String =
    listOfNotNull(title, firstName, lastName).filter { it.isNotBlank() }.joinToString(" ")

class RecordListAccess(
    val user: UserEntity,
    val medicalCard: MedicalCardEntity,
) {
    fun listedDetail(what: String): String =
        if (user.role == UserRole.PATIENT) "Listed own $what" else "Listed patient $what"
}

@Component
class MedicalRecordListAccess(
    private val currentUserProvider: CurrentUserProvider,
    private val medicalCardRepository: MedicalCardRepository,
    private val auditLogService: AuditLogService,
) {

    fun forCurrentUser(patientId: UserId?, subject: AuditSubject, what: String): RecordListAccess {
        val user = currentUserProvider.getCurrentUserEntity()
        return when (user.role) {
            UserRole.PATIENT -> forPatient(user, patientId, subject, what)
            UserRole.DOCTOR -> forDoctor(
                user,
                patientId ?: throw InvalidMedicalRecordFilterException(localized("error.medical-record.patient-required")),
                subject,
                what
            )
            UserRole.ADMIN -> throw PatientNotFoundException()
        }
    }

    private fun forPatient(patient: UserEntity, patientId: UserId?, subject: AuditSubject, what: String): RecordListAccess {
        val ownId = patient.id!!
        if (patientId != null && patientId != ownId) {
            medicalCardRepository.findMedicalCardEntityByPatientId(patientId)?.let { otherCard ->
                auditLogService.record(
                    patient, otherCard, AuditLogAction.READ, subject, AuditLogOutcome.DENIED,
                    "Patient attempted to list another patient's $what"
                )
            }
            throw PatientNotFoundException()
        }
        val medicalCard = medicalCardRepository.findMedicalCardEntityByPatientId(ownId)
            ?: throw PatientNotFoundException()
        return RecordListAccess(patient, medicalCard)
    }

    private fun forDoctor(doctor: UserEntity, patientId: UserId, subject: AuditSubject, what: String): RecordListAccess {
        val medicalCard = medicalCardRepository.findMedicalCardEntityByPatientId(patientId)
            ?: throw PatientNotFoundException()

        if (!medicalCard.isApprovedFor(doctor.id!!)) {
            auditLogService.record(
                doctor, medicalCard, AuditLogAction.READ, subject, AuditLogOutcome.DENIED,
                "Attempted to list patient $what without approved access"
            )
            throw PatientNotFoundException()
        }
        return RecordListAccess(doctor, medicalCard)
    }

    companion object {
        const val MAX_PAGE_SIZE = 50
        const val MAX_SEARCH_LENGTH = 100

        fun filterNote(filtered: Boolean): String = if (filtered) " (filtered)" else ""

        fun pageRequest(page: Int, size: Int, direction: Sort.Direction): PageRequest = PageRequest.of(
            page.coerceAtLeast(0),
            size.coerceIn(1, MAX_PAGE_SIZE),
            Sort.by(direction, "createdAt", "id")
        )
    }
}
