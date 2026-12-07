package com.yehorsk.medicalplatformbackend.medical_records.database.repository

import com.yehorsk.medicalplatformbackend.common.domain.type.MedicalRecordAttachmentId
import com.yehorsk.medicalplatformbackend.common.domain.type.MedicalRecordId
import com.yehorsk.medicalplatformbackend.medical_records.database.entity.AttachmentStatus
import com.yehorsk.medicalplatformbackend.medical_records.database.entity.MedicalRecordAttachmentEntity
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Query
import org.springframework.stereotype.Repository
import java.time.Instant

@Repository
interface MedicalRecordAttachmentRepository : JpaRepository<MedicalRecordAttachmentEntity, MedicalRecordAttachmentId> {

    fun findAllByMedicalRecordIdOrderByCreatedAtAsc(medicalRecordId: MedicalRecordId): List<MedicalRecordAttachmentEntity>

    fun findByIdAndMedicalRecordId(
        id: MedicalRecordAttachmentId,
        medicalRecordId: MedicalRecordId
    ): MedicalRecordAttachmentEntity?

    // One query for a whole page of records: [recordId, count] rows, records without files are absent
    @Query(
        "select a.medicalRecord.id, count(a) from MedicalRecordAttachmentEntity a " +
                "where a.medicalRecord.id in :recordIds group by a.medicalRecord.id"
    )
    fun countByMedicalRecordIds(recordIds: Collection<MedicalRecordId>): List<Array<Any>>

    fun findAllByStatusAndCreatedAtBefore(status: AttachmentStatus, before: Instant): List<MedicalRecordAttachmentEntity>
}
