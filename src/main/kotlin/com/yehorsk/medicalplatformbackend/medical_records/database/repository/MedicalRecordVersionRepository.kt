package com.yehorsk.medicalplatformbackend.medical_records.database.repository

import com.yehorsk.medicalplatformbackend.common.domain.type.MedicalRecordId
import com.yehorsk.medicalplatformbackend.common.domain.type.MedicalRecordVersionId
import com.yehorsk.medicalplatformbackend.medical_records.database.entity.MedicalRecordVersionEntity
import org.springframework.data.jpa.repository.EntityGraph
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.stereotype.Repository

@Repository
interface MedicalRecordVersionRepository : JpaRepository<MedicalRecordVersionEntity, MedicalRecordVersionId> {

    // The history shows who made each correction
    @EntityGraph(attributePaths = ["replacedBy"])
    fun findAllByMedicalRecordIdOrderByVersionNumberAsc(medicalRecordId: MedicalRecordId): List<MedicalRecordVersionEntity>

    fun findByMedicalRecordIdAndVersionNumber(
        medicalRecordId: MedicalRecordId,
        versionNumber: Int
    ): MedicalRecordVersionEntity?
}
