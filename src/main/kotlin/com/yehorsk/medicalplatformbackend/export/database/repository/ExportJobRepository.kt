package com.yehorsk.medicalplatformbackend.export.database.repository

import com.yehorsk.medicalplatformbackend.common.domain.type.ExportJobId
import com.yehorsk.medicalplatformbackend.common.domain.type.MedicalRecordId
import com.yehorsk.medicalplatformbackend.common.domain.type.UserId
import com.yehorsk.medicalplatformbackend.export.database.entity.ExportJobEntity
import com.yehorsk.medicalplatformbackend.export.database.entity.ExportStatus
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Query
import org.springframework.stereotype.Repository
import java.time.Instant

@Repository
interface ExportJobRepository : JpaRepository<ExportJobEntity, ExportJobId> {

    fun findAllByRequestedByIdAndStatusInOrderByCreatedAtDesc(
        requesterId: UserId,
        statuses: Collection<ExportStatus>,
        pageable: Pageable
    ): Page<ExportJobEntity>

    fun countByRequestedByIdAndStatus(requesterId: UserId, status: ExportStatus): Long

    /** The requester's jobs for one record, in the given status (pending de-duplication, replacing old copies) */
    @Query(
        "select j from ExportJobEntity j where j.requestedBy.id = :requesterId " +
                "and j.medicalRecord.id = :recordId and j.status = :status order by j.createdAt desc"
    )
    fun findRecordExports(requesterId: UserId, recordId: MedicalRecordId, status: ExportStatus): List<ExportJobEntity>

    fun findAllByStatusAndExpiresAtBefore(status: ExportStatus, before: Instant): List<ExportJobEntity>

    fun findAllByStatusAndCreatedAtBefore(status: ExportStatus, before: Instant): List<ExportJobEntity>
}
