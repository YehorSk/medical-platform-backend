package com.yehorsk.medicalplatformbackend.export.service.pdf

import com.yehorsk.medicalplatformbackend.common.pdf.PdfRenderService
import com.yehorsk.medicalplatformbackend.medical_records.database.entity.BodyPart
import com.yehorsk.medicalplatformbackend.medical_records.database.entity.BodyPartSelection
import com.yehorsk.medicalplatformbackend.medical_records.database.entity.BodyRegion
import org.apache.pdfbox.Loader
import org.apache.pdfbox.rendering.PDFRenderer
import org.apache.pdfbox.text.PDFTextStripper
import org.thymeleaf.spring6.SpringTemplateEngine
import org.thymeleaf.templatemode.TemplateMode
import org.thymeleaf.templateresolver.ClassLoaderTemplateResolver
import java.io.File
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Renders the real templates with the real fonts and body schema.
 * Writes the PDFs and page images to build/pdf-samples for a visual check.
 */
class PdfRenderingTest {

    // Same engine type as the app (Spring EL), with the templates loaded from the classpath
    private val templateEngine = SpringTemplateEngine().apply {
        setTemplateResolver(ClassLoaderTemplateResolver().apply {
            prefix = "templates/"
            suffix = ".html"
            templateMode = TemplateMode.HTML
            characterEncoding = "UTF-8"
        })
    }
    private val renderer = PdfRenderService(templateEngine)
    private val bodySchema = BodySchemaRenderer()

    private val patient = PdfPatientView(
        fullName = "Peter Horváth", initials = "PH", dateOfBirth = "4 Mar 1994",
    )

    private fun record(
        title: String,
        parts: Set<BodyPartSelection>,
        diagnosis: String = "Syndróm bolestivého kolena, ľavé koleno (čž)",
    ) = PdfRecordView(
        title = title, typeLabel = "Visit", typeKey = "visit",
        dateCaption = "Visit date", date = "12 Dec 2026", time = "10:30", updatedAt = null,
        doctorName = "MUDr. Jana Nováková", doctorSpecialization = "Orthopedics",
        diagnosis = diagnosis,
        description = "Pain on the front of the left knee for three weeks, worse when climbing stairs.",
        recommendations = "Reduce running for four weeks.\nPhysiotherapy twice a week.\nFollow-up in six weeks.",
        bodyPartLabels = parts.map(PdfLabels::bodyPart),
        frontSchemaSvg = bodySchema.render(parts, BodyRegion.FRONT),
        backSchemaSvg = bodySchema.render(parts, BodyRegion.BACK),
        attachments = listOf(PdfAttachmentView("Image", "12 Dec 2026, 10:42")),
    )

    private val kneeParts = setOf(
        BodyPartSelection(BodyPart.LEFT_KNEE, BodyRegion.FRONT),
        BodyPartSelection(BodyPart.LEFT_HAMSTRING, BodyRegion.BACK),
    )

    private fun recordDocument() =
        RecordPdfDocument(
            recordId = "3f2b8c1e-7d4a-4e1b-9c55-1a2b3c4d5e6f",
            patient = patient,
            record = record("Knee pain after running", kneeParts),
        )

    private fun render(document: RecordPdfDocument, sample: String): String {
        val bytes = renderer.render(document.template, document.variables("19 Dec 2026, 14:05"))
        assertEquals("%PDF", bytes.copyOfRange(0, 4).decodeToString())

        val dir = File("build/pdf-samples").apply { mkdirs() }
        File(dir, "$sample.pdf").writeBytes(bytes)
        return Loader.loadPDF(bytes).use { pdf ->
            val pages = PDFRenderer(pdf)
            for (page in 0 until pdf.numberOfPages) {
                ImageIO.write(pages.renderImageWithDPI(page, 110f), "png", File(dir, "$sample-p${page + 1}.png"))
            }
            PDFTextStripper().getText(pdf)
        }
    }

    @Test
    fun `record renders with Slovak characters as a patient copy`() {
        val text = render(recordDocument(), "record-patient-copy")

        assertContains(text, "Knee pain after running")
        assertContains(text, "Syndróm bolestivého kolena, ľavé koleno (čž)")
        assertContains(text, "Peter Horváth")
        assertContains(text, "Left knee (front)")
        // Badges are uppercased by CSS, so compare case-insensitively
        assertContains(text, "Patient copy", ignoreCase = true)
        assertFalse(text.contains("Doctor copy", ignoreCase = true))
        assertFalse(text.contains("for professional use"))
    }

    @Test
    fun `body schema only highlights the side that has selections`() {
        val frontOnly = setOf(BodyPartSelection(BodyPart.CHEST, BodyRegion.FRONT))

        assertTrue(bodySchema.render(frontOnly, BodyRegion.FRONT)!!.contains("#4FC3F7"))
        assertNull(bodySchema.render(frontOnly, BodyRegion.BACK))
        // CHEST has no shape on the back view: nothing to draw, still listed as text by the template
        assertNull(bodySchema.render(setOf(BodyPartSelection(BodyPart.CHEST, BodyRegion.BACK)), BodyRegion.BACK))
    }
}
