package com.yehorsk.medicalplatformbackend.medical_records.database.repository

import com.yehorsk.medicalplatformbackend.common.domain.type.AppointmentId
import com.yehorsk.medicalplatformbackend.common.domain.type.MedicalCardId
import com.yehorsk.medicalplatformbackend.common.domain.type.MedicalRecordId
import com.yehorsk.medicalplatformbackend.common.domain.type.UserId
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

    fun existsByMedicalCardIdAndDoctorId(medicalCardId: MedicalCardId, doctorId: UserId): Boolean

    // Doctor is loaded with the page because every list item shows the author's name
    @EntityGraph(attributePaths = ["doctor"])
    override fun findAll(spec: Specification<MedicalRecordEntity>, pageable: Pageable): Page<MedicalRecordEntity>
}
