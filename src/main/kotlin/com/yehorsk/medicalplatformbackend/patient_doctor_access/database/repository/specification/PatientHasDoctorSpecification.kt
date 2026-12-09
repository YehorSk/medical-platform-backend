package com.yehorsk.medicalplatformbackend.patient_doctor_access.database.repository.specification

import com.yehorsk.medicalplatformbackend.auth.database.entity.UserEntity
import com.yehorsk.medicalplatformbackend.common.domain.type.UserId
import com.yehorsk.medicalplatformbackend.medical_card.database.entity.BloodType
import com.yehorsk.medicalplatformbackend.medical_card.database.entity.Gender
import com.yehorsk.medicalplatformbackend.medical_card.database.entity.MedicalCardEntity
import com.yehorsk.medicalplatformbackend.patient_doctor_access.database.entity.AccessStatus
import com.yehorsk.medicalplatformbackend.patient_doctor_access.database.entity.PatientHasDoctorEntity
import com.yehorsk.medicalplatformbackend.patient_doctor_access.service.dto.request.GetMyPatientsWithFilterDto
import org.springframework.data.jpa.domain.Specification
import java.time.LocalDate

object PatientHasDoctorSpecification {

    private const val LIKE_ESCAPE = '\\'

    // Ownership restrictions: the ids always come from the current user, never from the client
    fun hasDoctor(doctorId: UserId): Specification<PatientHasDoctorEntity> =
        Specification { root, _, cb ->
            cb.equal(root.get<UserEntity>("doctor").get<UserId>("id"), doctorId)
        }

    fun hasPatient(patientId: UserId): Specification<PatientHasDoctorEntity> =
        Specification { root, _, cb ->
            cb.equal(
                root.get<MedicalCardEntity>("medicalCard").get<UserEntity>("patient").get<UserId>("id"),
                patientId
            )
        }

    fun hasStatus(status: AccessStatus): Specification<PatientHasDoctorEntity> =
        Specification { root, _, cb ->
            cb.equal(root.get<AccessStatus>("status"), status)
        }

    fun approvedForDoctor(doctorId: UserId): Specification<PatientHasDoctorEntity> =
        hasDoctor(doctorId).and(hasStatus(AccessStatus.APPROVED))

    fun patientNameContains(search: String?): Specification<PatientHasDoctorEntity>? {
        if (search.isNullOrBlank()) return null
        // % and _ are escaped so the client can't send its own LIKE pattern
        val pattern = "%" + search.trim().lowercase()
            .replace("\\", "\\\\")
            .replace("%", "\\%")
            .replace("_", "\\_") + "%"
        return Specification { root, _, cb ->
            val patient = root.get<MedicalCardEntity>("medicalCard").get<UserEntity>("patient")
            val firstName = cb.lower(patient.get("firstName"))
            val lastName = cb.lower(patient.get("lastName"))
            val fullName = cb.concat(cb.concat(firstName, " "), lastName)
            cb.or(
                cb.like(firstName, pattern, LIKE_ESCAPE),
                cb.like(lastName, pattern, LIKE_ESCAPE),
                cb.like(fullName, pattern, LIKE_ESCAPE)
            )
        }
    }

    fun hasGenders(genders: List<Gender>?): Specification<PatientHasDoctorEntity>? {
        if (genders.isNullOrEmpty()) return null
        return Specification { root, _, _ ->
            root.get<MedicalCardEntity>("medicalCard").get<Gender>("gender").`in`(genders)
        }
    }

    fun hasBloodTypes(bloodTypes: List<BloodType>?): Specification<PatientHasDoctorEntity>? {
        if (bloodTypes.isNullOrEmpty()) return null
        return Specification { root, _, _ ->
            root.get<MedicalCardEntity>("medicalCard").get<BloodType>("bloodType").`in`(bloodTypes)
        }
    }

    fun bornBetween(from: LocalDate?, to: LocalDate?): Specification<PatientHasDoctorEntity>? {
        if (from == null && to == null) return null
        return Specification { root, _, cb ->
            val dateOfBirth = root.get<MedicalCardEntity>("medicalCard").get<LocalDate>("dateOfBirth")
            when {
                from != null && to != null -> cb.between(dateOfBirth, from, to)
                from != null -> cb.greaterThanOrEqualTo(dateOfBirth, from)
                else -> cb.lessThanOrEqualTo(dateOfBirth, to)
            }
        }
    }

    /**
     * The doctor/APPROVED restriction comes from the service;
     * the request's filters are added on top and can only narrow the result.
     */
    fun buildDynamicSpecification(
        request: GetMyPatientsWithFilterDto,
        doctorId: UserId,
    ): Specification<PatientHasDoctorEntity> {
        val specifications = listOf(approvedForDoctor(doctorId)) + listOfNotNull(
            patientNameContains(request.search),
            hasGenders(request.genders),
            hasBloodTypes(request.bloodTypes),
            bornBetween(request.bornFrom, request.bornTo),
        )
        return Specification.allOf(specifications)
    }
}
