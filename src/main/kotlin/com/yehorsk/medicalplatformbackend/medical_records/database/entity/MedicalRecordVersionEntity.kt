package com.yehorsk.medicalplatformbackend.medical_records.database.entity

import com.yehorsk.medicalplatformbackend.auth.database.entity.UserEntity
import com.yehorsk.medicalplatformbackend.common.domain.type.MedicalRecordVersionId
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.FetchType
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.JoinColumn
import jakarta.persistence.ManyToOne
import jakarta.persistence.Table
import jakarta.persistence.UniqueConstraint
import org.hibernate.annotations.Immutable
import org.hibernate.annotations.JdbcTypeCode
import org.hibernate.type.SqlTypes
import java.time.Instant

/**
 * The content of a medical record before a correction replaced it. Rows are only added, never changed or deleted.
 * [replacedBy], [replacedAt] and [reason] describe the correction that ended this version.
 */
@Entity
@Immutable
@Table(
    name = "medical_record_versions",
    uniqueConstraints = [
        UniqueConstraint(name = "uk_medical_record_versions_number", columnNames = ["medical_record_id", "version_number"])
    ]
)
class MedicalRecordVersionEntity(
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    var id: MedicalRecordVersionId? = null,

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "medical_record_id", nullable = false)
    var medicalRecord: MedicalRecordEntity,

    @Column(name = "version_number", nullable = false)
    var versionNumber: Int,

    @Column(name = "title", nullable = false)
    var title: String,

    @Enumerated(EnumType.STRING)
    @Column(name = "type", nullable = false, length = 30)
    var type: MedicalRecordType,

    @Column(name = "diagnosis", nullable = false, columnDefinition = "TEXT")
    var diagnosis: String,

    @Column(name = "description", nullable = false, columnDefinition = "TEXT")
    var description: String,

    @Column(name = "recommendations", nullable = false, columnDefinition = "TEXT")
    var recommendations: String,

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "body_parts", columnDefinition = "jsonb", nullable = false)
    var bodyParts: Set<BodyPartSelection>,

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "replaced_by", nullable = false)
    var replacedBy: UserEntity,

    @Column(name = "replaced_at", nullable = false)
    var replacedAt: Instant,

    @Column(name = "reason", nullable = false, length = 500)
    var reason: String,
)
