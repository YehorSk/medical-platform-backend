package com.yehorsk.medicalplatformbackend.audit_logs.service.dto.response

import com.yehorsk.medicalplatformbackend.audit_logs.database.model.AuditSubject
import com.fasterxml.jackson.annotation.JsonProperty
import com.yehorsk.medicalplatformbackend.audit_logs.database.model.AuditLogAction
import com.yehorsk.medicalplatformbackend.audit_logs.database.model.AuditLogOutcome
import com.yehorsk.medicalplatformbackend.auth.database.entity.UserRole
import com.yehorsk.medicalplatformbackend.common.domain.type.AuditLogId
import com.yehorsk.medicalplatformbackend.common.domain.type.DoctorId
import com.yehorsk.medicalplatformbackend.common.domain.type.UserId
import java.time.Instant

data class PatientAuditLogResponseDto(
    val id: AuditLogId,
    val action: AuditLogAction,
    /** What the entry is about; null for entries older than this field. The client builds the text from it */
    val subject: AuditSubject?,
    val outcome: AuditLogOutcome,
    val createdAt: Instant,
    val actor: AuditLogActorDto,
    /** The doctor whose access was given or revoked; null for other entries */
    val target: AuditLogTargetDto?
)

data class AuditLogTargetDto(
    val userId: UserId,
    val doctorId: DoctorId?,
    val name: String
)

data class AuditLogActorDto(
    val id: UserId,
    val doctorId: DoctorId?,
    val name: String,
    val role: UserRole,
    @get:JsonProperty("isMe")
    val isMe: Boolean
)
