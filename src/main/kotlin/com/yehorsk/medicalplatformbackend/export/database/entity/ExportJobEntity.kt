package com.yehorsk.medicalplatformbackend.export.database.entity

import com.yehorsk.medicalplatformbackend.auth.database.entity.UserEntity
import com.yehorsk.medicalplatformbackend.common.domain.type.ExportJobId
import com.yehorsk.medicalplatformbackend.medical_card.database.entity.MedicalCardEntity
import com.yehorsk.medicalplatformbackend.medical_records.database.entity.MedicalRecordEntity
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.FetchType
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Index
import jakarta.persistence.JoinColumn
import jakarta.persistence.ManyToOne
import jakarta.persistence.Table
import org.hibernate.annotations.CreationTimestamp
import java.time.Instant

@Entity
@Table(
    name = "export_jobs",
    indexes = [
        Index(name = "idx_export_jobs_requester_status", columnList = "requested_by_id, status"),
        Index(name = "idx_export_jobs_status_created", columnList = "status, created_at"),
    ]
)
class ExportJobEntity(
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    var id: ExportJobId? = null,

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "requested_by_id", nullable = false, updatable = false)
    var requestedBy: UserEntity,

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "medical_card_id", nullable = false, updatable = false)
    var medicalCard: MedicalCardEntity,

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "medical_record_id", nullable = false, updatable = false)
    var medicalRecord: MedicalRecordEntity,

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    var status: ExportStatus = ExportStatus.PENDING,

    @Column(nullable = false)
    var attempts: Int = 0,

    @Column(name = "size_bytes")
    var sizeBytes: Long? = null,

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    var createdAt: Instant = Instant.now(),

    @Column(name = "completed_at")
    var completedAt: Instant? = null,

    @Column(name = "expires_at")
    var expiresAt: Instant? = null,
) {
    fun isDownloadable(now: Instant): Boolean =
        status == ExportStatus.READY && expiresAt?.isAfter(now) == true
}

/**
 * Rows are never deleted; leaving READY always removes the PDF from S3 first.
 *  - PENDING: waiting for the worker
 *  - READY: PDF stored, downloadable until expiresAt
 *  - FAILED: could not be generated (no file)
 *  - EXPIRED: the 7 days ran out, file removed
 *  - REPLACED: a newer export of the same record is READY, file removed
 *  - DELETED: deleted by the user, file removed
 */
enum class ExportStatus {
    PENDING,
    READY,
    FAILED,
    EXPIRED,
    REPLACED,
    DELETED;

    companion object {
        /** Shown to the user; DELETED and REPLACED are hidden from the list and answer 404 */
        val VISIBLE: Set<ExportStatus> = setOf(PENDING, READY, FAILED, EXPIRED)
    }
}
