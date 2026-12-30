package com.yehorsk.medicalplatformbackend.export.service.pdf

data class PdfAttachmentView(
    val kindLabel: String,
    val uploadedAt: String,
)

data class PdfRecordView(
    val title: String,
    val typeLabel: String,
    val typeKey: String,
    val dateCaption: String,
    val date: String,
    val time: String,
    val correctedAt: String?,
    val doctorName: String,
    val doctorSpecialization: String?,
    val diagnosis: String,
    val description: String,
    val recommendations: String,
    val bodyPartLabels: List<String>,
    val frontSchemaSvg: String?,
    val backSchemaSvg: String?,
    val attachments: List<PdfAttachmentView>,
)

data class PdfPatientView(
    val fullName: String,
    val initials: String,
    val dateOfBirth: String?,
)

/** Everything the medical record PDF shows, except the generation time. Built fresh for every export. */
data class RecordPdfDocument(
    val recordId: String,
    val patient: PdfPatientView,
    val record: PdfRecordView,
) {
    val template = "pdf/medical-record"

    fun variables(generatedAt: String) = mapOf(
        "generatedAt" to generatedAt,
        "recordId" to recordId,
        "patient" to patient,
        "record" to record,
    )
}
