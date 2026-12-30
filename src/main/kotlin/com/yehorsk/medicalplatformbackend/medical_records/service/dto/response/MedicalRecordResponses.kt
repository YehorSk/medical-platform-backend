package com.yehorsk.medicalplatformbackend.medical_records.service.dto.response

import com.yehorsk.medicalplatformbackend.medical_records.database.entity.MedicalRecordStatus
import com.yehorsk.medicalplatformbackend.common.domain.type.MedicalRecordAttachmentId
import com.yehorsk.medicalplatformbackend.common.domain.type.MedicalRecordId
import com.yehorsk.medicalplatformbackend.common.domain.type.AppointmentId
import com.yehorsk.medicalplatformbackend.common.domain.type.UserId
import com.yehorsk.medicalplatformbackend.common.i18n.LocalizedText
import com.yehorsk.medicalplatformbackend.medical_card.database.entity.Gender
import com.yehorsk.medicalplatformbackend.medical_records.database.entity.AttachmentKind
import com.yehorsk.medicalplatformbackend.medical_records.database.entity.AttachmentStatus
import com.yehorsk.medicalplatformbackend.medical_records.database.entity.BodyPartSelection
import com.yehorsk.medicalplatformbackend.medical_records.database.entity.MedicalRecordType
import io.swagger.v3.oas.annotations.media.Schema
import java.io.InputStream
import java.time.Instant

data class MedicalRecordCreatedResponseDto(
    val id: MedicalRecordId,
    @field:Schema(implementation = String::class)
    val message: LocalizedText,
    val attachments: List<AttachmentResponseDto> = emptyList()
)

data class AttachmentResponseDto(
    val id: MedicalRecordAttachmentId,
    val originalFilename: String,
    val contentType: String,
    val sizeBytes: Long,
    val status: AttachmentStatus,
    val virusName: String?,
    val createdAt: Instant,
    val scannedAt: Instant?
)

class AttachmentDownload(
    val filename: String,
    val contentType: String,
    val sizeBytes: Long,
    val content: InputStream
)

data class MedicalRecordSummaryDto(
    val id: MedicalRecordId,
    val title: String,
    val type: MedicalRecordType,
    val doctorId: UserId,
    val doctorName: String,
    val appointmentId: AppointmentId?,
    val createdAt: Instant,
    val attachmentCount: Int,
    val status: MedicalRecordStatus,
    val correctedAt: Instant?,
)

/** What a correction or an error mark changed besides the content the client has just sent. */
data class MedicalRecordStateDto(
    val id: MedicalRecordId,
    val version: Int,
    val status: MedicalRecordStatus,
    val correctedAt: Instant?,
)

/** [doctorId], [createdAt] and [reason] belong to the correction that created this version; version 1 has no reason. */
data class MedicalRecordVersionSummaryDto(
    val number: Int,
    val current: Boolean,
    val createdAt: Instant,
    val doctorId: UserId,
    val doctorName: String,
    val reason: String?,
)

data class MedicalRecordVersionDetailsDto(
    val version: MedicalRecordVersionSummaryDto,
    val title: String,
    val type: MedicalRecordType,
    val diagnosis: String,
    val description: String,
    val recommendations: String,
    val bodyParts: List<BodyPartSelection>,
)


data class PatientAttachmentDto(
    val id: MedicalRecordAttachmentId,
    val originalFilename: String,
    val contentType: String,
    val kind: AttachmentKind?,
    val sizeBytes: Long,
    val status: AttachmentStatus,
    val createdAt: Instant,
    val recordId: MedicalRecordId,
    val recordTitle: String,
    val recordType: MedicalRecordType,
    val recordCreatedAt: Instant,
    val doctorId: UserId,
    val doctorName: String,
)

data class MedicalRecordDetailsResponseDto(
    val id: MedicalRecordId,
    val title: String,
    val type: MedicalRecordType,
    val diagnosis: String,
    val description: String,
    val recommendations: String,
    val bodyParts: List<BodyPartSelection>,
    val doctorId: UserId,
    val doctorName: String,
    val patientId: UserId?,
    val patientGender: Gender?,
    val appointmentId: AppointmentId?,
    val createdAt: Instant,
    val updatedAt: Instant?,
    val version: Int,
    val status: MedicalRecordStatus,
    val correctedAt: Instant?,
    val correctionReason: String?,
    val enteredInErrorAt: Instant?,
    val errorReason: String?,
    val attachments: List<AttachmentResponseDto>,
)
