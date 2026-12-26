package com.yehorsk.medicalplatformbackend.medical_records.service.dto.request

import com.yehorsk.medicalplatformbackend.common.domain.type.AppointmentId
import com.yehorsk.medicalplatformbackend.common.domain.type.UserId
import com.yehorsk.medicalplatformbackend.medical_records.database.entity.BodyPart
import com.yehorsk.medicalplatformbackend.medical_records.database.entity.BodyRegion
import com.yehorsk.medicalplatformbackend.medical_records.database.entity.MedicalRecordType
import jakarta.validation.Valid
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.NotEmpty
import jakarta.validation.constraints.NotNull

data class CreateMedicalRecordRequestDto(
    @field:NotNull(message = "{validation.required}")
    val appointmentId: AppointmentId,

    @field:NotNull(message = "{validation.required}")
    val patientId: UserId,

    @field:NotBlank(message = "{validation.title.required}")
    val title: String,

    @field:NotBlank(message = "{validation.diagnosis.required}")
    val diagnosis: String,

    val description: String = "",

    val recommendations: String = "",

    @field:NotNull(message = "{validation.required}")
    val type: MedicalRecordType,

    @field:NotEmpty(message = "{validation.body-parts.required}")
    @field:Valid
    val bodyParts: Set<BodyPartSelectionDto> = emptySet(),
)

data class BodyPartSelectionDto(
    @field:NotNull(message = "{validation.required}")
    val bodyPart: BodyPart,

    @field:NotNull(message = "{validation.required}")
    val bodyRegion: BodyRegion,
)