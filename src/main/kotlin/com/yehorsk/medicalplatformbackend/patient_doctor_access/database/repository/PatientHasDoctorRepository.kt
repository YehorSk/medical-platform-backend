package com.yehorsk.medicalplatformbackend.patient_doctor_access.database.repository

import com.yehorsk.medicalplatformbackend.common.domain.type.MedicalCardId
import com.yehorsk.medicalplatformbackend.common.domain.type.PatientHasDoctorId
import com.yehorsk.medicalplatformbackend.common.domain.type.UserId
import com.yehorsk.medicalplatformbackend.patient_doctor_access.database.entity.PatientHasDoctorEntity
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.data.domain.Sort
import org.springframework.data.jpa.domain.Specification
import org.springframework.data.jpa.repository.EntityGraph
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.JpaSpecificationExecutor
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param

// List queries go through Specifications (see PatientHasDoctorSpecification); only single-relation lookups live here
interface PatientHasDoctorRepository:
    JpaRepository<PatientHasDoctorEntity, PatientHasDoctorId>,
    JpaSpecificationExecutor<PatientHasDoctorEntity> {

    // Card and patient are loaded with the page because every list item shows the patient's name
    @EntityGraph(attributePaths = ["medicalCard", "medicalCard.patient"])
    override fun findAll(spec: Specification<PatientHasDoctorEntity>, pageable: Pageable): Page<PatientHasDoctorEntity>

    // Request lists show the card, its patient and the doctor for every item
    @EntityGraph(attributePaths = ["medicalCard", "medicalCard.patient", "doctor"])
    override fun findAll(spec: Specification<PatientHasDoctorEntity>, sort: Sort): List<PatientHasDoctorEntity>

    @Query(
        """
    SELECT COUNT(phd) > 0
    FROM PatientHasDoctorEntity phd
    WHERE phd.medicalCard.patient.id = :patientId
      AND phd.doctor.id = :doctorId
      AND phd.status IN ('PENDING', 'APPROVED')
    """
    )
    fun existsActiveRelation(
        @Param("patientId") patientId: UserId,
        @Param("doctorId") doctorId: UserId
    ): Boolean

    @Query(
        """
    SELECT phd
    FROM PatientHasDoctorEntity phd
    WHERE phd.medicalCard.patient.id = :patientId
      AND phd.doctor.id = :doctorId
      AND phd.status IN ('PENDING', 'APPROVED')
    """
    )
    fun getActiveRelation(
        @Param("patientId") patientId: UserId,
        @Param("doctorId") doctorId: UserId
    ): PatientHasDoctorEntity?

    @Query(
        """
    SELECT phd
    FROM PatientHasDoctorEntity phd
    WHERE phd.medicalCard.patient.id = :patientId
      AND phd.doctor.id = :doctorId
    """
    )
    fun getRelation(
        @Param("patientId") patientId: UserId,
        @Param("doctorId") doctorId: UserId
    ): PatientHasDoctorEntity?

    @Query(
        """
    SELECT phd
    FROM PatientHasDoctorEntity phd
    WHERE phd.medicalCard.patient.id = :patientId
      AND phd.id = :patientHasDoctorId
    """
    )
    fun findRelationByIdAndPatientId(
        @Param("patientId") patientId: UserId,
        @Param("patientHasDoctorId") patientHasDoctorId: PatientHasDoctorId
    ): PatientHasDoctorEntity?

    fun existsByMedicalCardIdAndDoctorId(
        medicalCardId: MedicalCardId,
        doctorId: UserId
    ): Boolean

    // Patients this doctor currently has APPROVED access to; one query for a whole conversation list
    @Query(
        """
    SELECT phd.medicalCard.patient.id
    FROM PatientHasDoctorEntity phd
    WHERE phd.doctor.id = :doctorId
      AND phd.status = 'APPROVED'
    """
    )
    fun findApprovedPatientIds(@Param("doctorId") doctorId: UserId): List<UserId>

    // Doctors with APPROVED access to this patient's card
    @Query(
        """
    SELECT phd.doctor.id
    FROM PatientHasDoctorEntity phd
    WHERE phd.medicalCard.patient.id = :patientId
      AND phd.status = 'APPROVED'
    """
    )
    fun findApprovedDoctorIds(@Param("patientId") patientId: UserId): List<UserId>
}
