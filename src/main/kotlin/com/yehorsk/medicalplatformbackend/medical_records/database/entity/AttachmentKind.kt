package com.yehorsk.medicalplatformbackend.medical_records.database.entity

enum class AttachmentKind(val contentTypes: Set<String>) {
    IMAGE(setOf("image/jpeg", "image/png", "image/webp")),
    PDF(setOf("application/pdf")),
    DICOM(setOf("application/dicom")),
    TEXT(setOf("text/plain"));

    companion object {
        fun of(contentType: String): AttachmentKind? = entries.firstOrNull { contentType in it.contentTypes }
    }
}
