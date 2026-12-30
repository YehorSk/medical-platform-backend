package com.yehorsk.medicalplatformbackend.export.service.pdf

import com.yehorsk.medicalplatformbackend.medical_card.database.entity.MedicalCardEntity
import com.yehorsk.medicalplatformbackend.medical_records.database.entity.AttachmentKind
import com.yehorsk.medicalplatformbackend.medical_records.database.entity.AttachmentStatus
import com.yehorsk.medicalplatformbackend.medical_records.database.entity.BodyRegion
import com.yehorsk.medicalplatformbackend.medical_records.database.entity.MedicalRecordAttachmentEntity
import com.yehorsk.medicalplatformbackend.medical_records.database.entity.MedicalRecordEntity
import com.yehorsk.medicalplatformbackend.medical_records.database.repository.MedicalRecordAttachmentRepository
import com.yehorsk.medicalplatformbackend.medical_records.service.displayName
import org.springframework.beans.factory.annotation.Value
import org.springframework.stereotype.Component
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Turns entities into PDF template models. Must be called inside a transaction (lazy associations).
 * Only reads data the caller has already been authorized for.
 */
@Component
class ExportPdfModelFactory(
    private val attachmentRepository: MedicalRecordAttachmentRepository,
    private val bodySchemaRenderer: BodySchemaRenderer,
    @param:Value("\${medical-platform.pdf.time-zone:Europe/Bratislava}")
    timeZone: String,
) {

    private val zone: ZoneId = ZoneId.of(timeZone)
    private val dateFormat = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH).withZone(zone)
    private val timeFormat = DateTimeFormatter.ofPattern("HH:mm", Locale.ENGLISH).withZone(zone)
    private val dateTimeFormat = DateTimeFormatter.ofPattern("d MMM yyyy, HH:mm", Locale.ENGLISH).withZone(zone)

    fun recordDocument(record: MedicalRecordEntity): RecordPdfDocument {
        val attachments = attachmentRepository.findAllByMedicalRecordIdOrderByCreatedAtAsc(record.id!!)
            .filter { it.status == AttachmentStatus.AVAILABLE }
        return RecordPdfDocument(
            recordId = record.id.toString(),
            patient = patientView(record.medicalCard),
            record = recordView(record, attachments),
        )
    }

    fun formatGeneratedAt(instant: Instant): String = dateTimeFormat.format(instant)

    private fun recordView(record: MedicalRecordEntity, attachments: List<MedicalRecordAttachmentEntity>): PdfRecordView {
        val visit = record.visitTime()
        val updatedAt = record.updatedAt
            ?.takeIf { it.isAfter(record.createdAt.plus(UPDATE_THRESHOLD)) }

        return PdfRecordView(
            title = record.title,
            typeLabel = PdfLabels.recordType(record.type),
            typeKey = record.type.name.lowercase(),
            dateCaption = if (record.appointment != null) "Visit date" else "Created",
            date = dateFormat.format(visit),
            time = timeFormat.format(visit),
            updatedAt = updatedAt?.let(dateTimeFormat::format),
            doctorName = record.doctor.displayName(),
            doctorSpecialization = record.doctor.doctor?.specialization?.name,
            diagnosis = record.diagnosis,
            description = record.description,
            recommendations = record.recommendations,
            bodyPartLabels = record.bodyParts
                .sortedWith(compareBy({ it.bodyRegion }, { it.bodyPart }))
                .map(PdfLabels::bodyPart),
            frontSchemaSvg = bodySchemaRenderer.render(record.bodyParts, BodyRegion.FRONT, record.medicalCard.gender),
            backSchemaSvg = bodySchemaRenderer.render(record.bodyParts, BodyRegion.BACK, record.medicalCard.gender),
            attachments = attachments.map {
                PdfAttachmentView(
                    kindLabel = PdfLabels.attachmentKind(AttachmentKind.of(it.contentType)),
                    uploadedAt = dateTimeFormat.format(it.createdAt),
                )
            },
        )
    }

    private fun patientView(card: MedicalCardEntity): PdfPatientView {
        val patient = card.patient
        val fullName = patient?.let { listOf(it.firstName, it.lastName).filter(String::isNotBlank).joinToString(" ") }
            .orEmpty()
        return PdfPatientView(
            fullName = fullName,
            initials = fullName.split(' ').filter(String::isNotBlank).take(2)
                .joinToString("") { it.first().uppercase() },
            dateOfBirth = card.dateOfBirth?.let { DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH).format(it) },
        )
    }

    // When the patient saw the doctor; records without an appointment fall back to when they were written
    private fun MedicalRecordEntity.visitTime(): Instant = appointment?.dateTime ?: createdAt

    private companion object {
        // updated_at is also set on insert; only a later change counts as an update
        val UPDATE_THRESHOLD: Duration = Duration.ofMinutes(1)
    }
}
