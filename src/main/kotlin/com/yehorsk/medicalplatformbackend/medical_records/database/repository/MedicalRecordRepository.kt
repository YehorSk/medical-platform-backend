package com.yehorsk.medicalplatformbackend.medical_records.database.repository

import jakarta.persistence.LockModeType
import org.springframework.data.jpa.repository.Lock
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import com.yehorsk.medicalplatformbackend.common.domain.type.AppointmentId
import com.yehorsk.medicalplatformbackend.common.domain.type.MedicalRecordId
import com.yehorsk.medicalplatformbackend.medical_records.database.entity.MedicalRecordEntity
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.domain.Specification
import org.springframework.data.jpa.repository.EntityGraph
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.JpaSpecificationExecutor
import org.springframework.stereotype.Repository

@Repository
interface MedicalRecordRepository :
    JpaRepository<MedicalRecordEntity, MedicalRecordId>,
    JpaSpecificationExecutor<MedicalRecordEntity> {

    fun existsByAppointmentId(appointmentId: AppointmentId): Boolean

    fun findByAppointmentId(appointmentId: AppointmentId): MedicalRecordEntity?

    // Locks the row, so two corrections of the same record run one after the other
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT r FROM MedicalRecordEntity r WHERE r.id = :id")
    fun findForUpdate(@Param("id") id: MedicalRecordId): MedicalRecordEntity?

    // Doctor is loaded with the page because every list item shows the author's name
    @EntityGraph(attributePaths = ["doctor"])
    override fun findAll(spec: Specification<MedicalRecordEntity>, pageable: Pageable): Page<MedicalRecordEntity>
}
