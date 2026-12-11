package com.yehorsk.medicalplatformbackend.medical_records.service.dto.request

import com.yehorsk.medicalplatformbackend.common.domain.type.UserId
import com.yehorsk.medicalplatformbackend.medical_records.database.entity.AttachmentKind
import com.yehorsk.medicalplatformbackend.medical_records.database.entity.AttachmentStatus
import com.yehorsk.medicalplatformbackend.medical_records.database.entity.MedicalRecordType
import org.springframework.data.domain.Sort
import java.time.Instant

data class GetAttachmentsWithFilterDto(
    val patientId: UserId? = null,
    val recordTypes: List<MedicalRecordType>? = null,
    val kinds: List<AttachmentKind>? = null,
    val statuses: List<AttachmentStatus>? = null,
    val from: Instant? = null,
    val to: Instant? = null,
    val search: String? = null,
    val sortDirection: Sort.Direction = Sort.Direction.DESC,
)
