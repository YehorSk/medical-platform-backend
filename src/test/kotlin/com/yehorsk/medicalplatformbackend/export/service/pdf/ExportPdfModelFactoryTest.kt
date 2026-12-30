package com.yehorsk.medicalplatformbackend.export.service.pdf

import com.yehorsk.medicalplatformbackend.auth.database.entity.UserRole
import com.yehorsk.medicalplatformbackend.export.service.ExportFixtures
import com.yehorsk.medicalplatformbackend.medical_card.database.entity.Gender
import com.yehorsk.medicalplatformbackend.medical_records.database.entity.BodyPart
import com.yehorsk.medicalplatformbackend.medical_records.database.entity.BodyPartSelection
import com.yehorsk.medicalplatformbackend.medical_records.database.entity.BodyRegion
import com.yehorsk.medicalplatformbackend.medical_records.database.repository.MedicalRecordAttachmentRepository
import org.mockito.Mockito.mock
import kotlin.test.Test
import kotlin.test.assertEquals

class ExportPdfModelFactoryTest {

    private val bodySchema = BodySchemaRenderer()
    private val factory = ExportPdfModelFactory(
        attachmentRepository = mock(MedicalRecordAttachmentRepository::class.java),
        bodySchemaRenderer = bodySchema,
        timeZone = "Europe/Bratislava",
    )

    @Test
    fun `body schema follows the gender in the patient's medical card`() {
        val parts = setOf(
            BodyPartSelection(BodyPart.CHEST, BodyRegion.FRONT),
            BodyPartSelection(BodyPart.LOIN, BodyRegion.BACK),
        )
        for (gender in Gender.entries) {
            val card = ExportFixtures.card(ExportFixtures.user(UserRole.PATIENT, "patient")).apply { this.gender = gender }
            val record = ExportFixtures.record(card, ExportFixtures.user(UserRole.DOCTOR, "doctor"))
            record.bodyParts.addAll(parts)

            val view = factory.recordDocument(record).record

            assertEquals(bodySchema.render(parts, BodyRegion.FRONT, gender), view.frontSchemaSvg)
            assertEquals(bodySchema.render(parts, BodyRegion.BACK, gender), view.backSchemaSvg)
        }
    }
}
