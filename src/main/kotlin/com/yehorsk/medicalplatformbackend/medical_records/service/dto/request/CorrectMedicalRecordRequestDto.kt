package com.yehorsk.medicalplatformbackend.medical_records.service.dto.request

import com.yehorsk.medicalplatformbackend.medical_records.database.entity.MedicalRecordType
import jakarta.validation.Valid
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.NotEmpty
import jakarta.validation.constraints.NotNull
import jakarta.validation.constraints.Size

object MedicalRecordLimits {
    const val TITLE = 255
    const val DIAGNOSIS = 5_000
    const val TEXT = 10_000
    const val REASON = 500
}

/** Replaces the whole content, so every field must be sent: a forgotten one must not silently erase text. */
data class CorrectMedicalRecordRequestDto(
    @field:NotBlank(message = "{validation.title.required}")
    @field:Size(max = MedicalRecordLimits.TITLE, message = "{validation.text.too-long}")
    val title: String?,

    @field:NotBlank(message = "{validation.diagnosis.required}")
    @field:Size(max = MedicalRecordLimits.DIAGNOSIS, message = "{validation.text.too-long}")
    val diagnosis: String?,

    @field:NotNull(message = "{validation.required}")
    @field:Size(max = MedicalRecordLimits.TEXT, message = "{validation.text.too-long}")
    val description: String?,

    @field:NotNull(message = "{validation.required}")
    @field:Size(max = MedicalRecordLimits.TEXT, message = "{validation.text.too-long}")
    val recommendations: String?,

    @field:NotNull(message = "{validation.required}")
    val type: MedicalRecordType?,

    @field:NotEmpty(message = "{validation.body-parts.required}")
    @field:Valid
    val bodyParts: Set<BodyPartSelectionDto>?,

    @field:NotBlank(message = "{validation.reason.required}")
    @field:Size(max = MedicalRecordLimits.REASON, message = "{validation.text.too-long}")
    val reason: String?,

    // The version the doctor was looking at; protects a newer correction from being overwritten
    @field:NotNull(message = "{validation.required}")
    val expectedVersion: Int?,
)

data class MarkEnteredInErrorRequestDto(
    @field:NotBlank(message = "{validation.reason.required}")
    @field:Size(max = MedicalRecordLimits.REASON, message = "{validation.text.too-long}")
    val reason: String?,

    @field:NotNull(message = "{validation.required}")
    val expectedVersion: Int?,
)
