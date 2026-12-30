package com.yehorsk.medicalplatformbackend.medical_records.service.dto.request

import com.yehorsk.medicalplatformbackend.common.domain.type.UserId
import com.yehorsk.medicalplatformbackend.medical_records.database.entity.MedicalRecordType
import org.springframework.data.domain.Sort
import java.time.Instant

// Sent in the request body, not the URL: search text may contain medical terms and URLs end up in logs.
// Filters only narrow the result; access restrictions are always added on the server.
data class GetMedicalRecordsWithFilterDto(
    // Whose records: required for a doctor; a patient leaves it out (or sends their own id)
    val patientId: UserId? = null,
    // Matches the record title or the author's name, case-insensitive
    val search: String? = null,
    val types: List<MedicalRecordType>? = null,
    // Author doctor's user id
    val doctorId: UserId? = null,
    // createdAt >= from
    val from: Instant? = null,
    // createdAt <= to
    val to: Instant? = null,
    // true: only records with files, false: only records without
    val hasAttachments: Boolean? = null,
    // Records marked as entered in error are hidden unless asked for
    val includeEnteredInError: Boolean = false,
    val sortDirection: Sort.Direction = Sort.Direction.DESC,
)
