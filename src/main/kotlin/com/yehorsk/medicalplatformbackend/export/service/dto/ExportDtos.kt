package com.yehorsk.medicalplatformbackend.export.service.dto

import com.yehorsk.medicalplatformbackend.common.domain.type.ExportJobId
import com.yehorsk.medicalplatformbackend.common.domain.type.MedicalRecordId
import com.yehorsk.medicalplatformbackend.export.database.entity.ExportJobEntity
import com.yehorsk.medicalplatformbackend.export.database.entity.ExportStatus
import jakarta.validation.constraints.NotNull
import java.time.Instant

data class CreateExportRequestDto(
    @field:NotNull(message = "{validation.required}")
    val recordId: MedicalRecordId?,
)

data class ExportJobResponseDto(
    val id: ExportJobId,
    val status: ExportStatus,
    val medicalRecordId: MedicalRecordId,
    val createdAt: Instant,
    val completedAt: Instant?,
    val expiresAt: Instant?,
    val sizeBytes: Long?,
)

fun ExportJobEntity.toResponseDto() = ExportJobResponseDto(
    id = id!!,
    status = status,
    medicalRecordId = medicalRecord.id!!,
    createdAt = createdAt,
    completedAt = completedAt,
    expiresAt = expiresAt,
    sizeBytes = sizeBytes,
)
