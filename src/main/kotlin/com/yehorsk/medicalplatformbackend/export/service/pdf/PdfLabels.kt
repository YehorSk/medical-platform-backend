package com.yehorsk.medicalplatformbackend.export.service.pdf

import com.yehorsk.medicalplatformbackend.medical_records.database.entity.AttachmentKind
import com.yehorsk.medicalplatformbackend.medical_records.database.entity.BodyPartSelection
import com.yehorsk.medicalplatformbackend.medical_records.database.entity.BodyRegion
import com.yehorsk.medicalplatformbackend.medical_records.database.entity.MedicalRecordType

internal object PdfLabels {

    fun recordType(type: MedicalRecordType): String = humanize(type.name)

    fun bodyPart(selection: BodyPartSelection): String {
        val side = if (selection.bodyRegion == BodyRegion.FRONT) "front" else "back"
        return "${humanize(selection.bodyPart.name)} ($side)"
    }

    fun attachmentKind(kind: AttachmentKind?): String = when (kind) {
        AttachmentKind.IMAGE -> "Image"
        AttachmentKind.PDF -> "PDF document"
        AttachmentKind.DICOM -> "DICOM scan"
        AttachmentKind.TEXT -> "Text fi le"
        null -> "File"
    }

    private fun humanize(enumName: String): String =
        enumName.lowercase().replace('_', ' ').replaceFirstChar { it.uppercase() }
}
