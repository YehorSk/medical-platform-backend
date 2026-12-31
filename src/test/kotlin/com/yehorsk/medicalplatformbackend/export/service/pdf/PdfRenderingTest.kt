package com.yehorsk.medicalplatformbackend.export.service.pdf

import com.yehorsk.medicalplatformbackend.common.pdf.PdfRenderService
import com.yehorsk.medicalplatformbackend.medical_card.database.entity.Gender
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
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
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
        gender: Gender = Gender.MALE,
    ) = PdfRecordView(
        title = title, typeLabel = "Visit", typeKey = "visit",
        dateCaption = "Visit date", date = "12 Dec 2026", time = "10:30", correctedAt = null,
        doctorName = "MUDr. Jana Nováková", doctorSpecialization = "Orthopedics",
        diagnosis = diagnosis,
        description = "Pain on the front of the left knee for three weeks, worse when climbing stairs.",
        recommendations = "Reduce running for four weeks.\nPhysiotherapy twice a week.\nFollow-up in six weeks.",
        bodyPartLabels = parts.map(PdfLabels::bodyPart),
        frontSchemaSvg = bodySchema.render(parts, BodyRegion.FRONT, gender),
        backSchemaSvg = bodySchema.render(parts, BodyRegion.BACK, gender),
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

        assertTrue(bodySchema.render(frontOnly, BodyRegion.FRONT, Gender.MALE)!!.contains("#4FC3F7"))
        assertNull(bodySchema.render(frontOnly, BodyRegion.BACK, Gender.MALE))
        // CHEST has no shape on the back view: nothing to draw, still listed as text by the template
        assertNull(bodySchema.render(setOf(BodyPartSelection(BodyPart.CHEST, BodyRegion.BACK)), BodyRegion.BACK, Gender.MALE))
    }

    @Test
    fun `female patient gets the female body, unknown gender the default one`() {
        for (side in BodyRegion.entries) {
            val female = bodySchema.render(kneeParts, side, Gender.FEMALE)
            val male = bodySchema.render(kneeParts, side, Gender.MALE)
            assertNotNull(female)
            assertNotEquals(male, female)
            assertEquals(male, bodySchema.render(kneeParts, side, Gender.UNKNOWN))
        }
    }

    @Test
    fun `female body can highlight the same parts as the male one, each with its own outline`() {
        for (side in BodyRegion.entries) for (part in BodyPart.entries) {
            val selection = setOf(BodyPartSelection(part, side))
            val male = bodySchema.render(selection, side, Gender.MALE)
            val female = bodySchema.render(selection, side, Gender.FEMALE)

            assertEquals(male == null, female == null, "$part $side")
            if (male != null) assertNotEquals(highlight(male), highlight(female!!), "$part $side")
        }
    }

    @Test
    fun `left parts are on the right of the front view and on the left of the back view`() {
        for (gender in listOf(Gender.MALE, Gender.FEMALE)) for (side in BodyRegion.entries) {
            val pairs = BodyPart.entries
                .filter { it.name.startsWith("LEFT_") }
                .mapNotNull { left ->
                    val leftSvg = bodySchema.render(setOf(BodyPartSelection(left, side)), side, gender)
                        ?: return@mapNotNull null
                    val right = BodyPart.valueOf(left.name.replace("LEFT_", "RIGHT_"))
                    val rightSvg = bodySchema.render(setOf(BodyPartSelection(right, side)), side, gender)
                    Triple(left, startX(leftSvg), startX(rightSvg!!))
                }

            assertEquals(if (side == BodyRegion.FRONT) 11 else 12, pairs.size, "$gender $side")
            pairs.forEach { (part, leftX, rightX) ->
                assertEquals(side == BodyRegion.FRONT, leftX > rightX, "$part $gender $side")
            }
        }
    }

    @Test
    fun `record of a female patient renders`() {
        val document = recordDocument().copy(record = record("Knee pain", kneeParts, gender = Gender.FEMALE))
        assertContains(render(document, "record-female"), "Left knee (front)")

        // Every region at once, to check by eye that the highlights line up with the drawing
        val all = BodyRegion.entries.flatMap { side -> BodyPart.entries.map { BodyPartSelection(it, side) } }.toSet()
        render(recordDocument().copy(record = record("All parts", all, gender = Gender.FEMALE)), "record-female-all-parts")
    }

    private fun startX(svg: String) = Regex("^M\\s*([0-9.]+)").find(highlight(svg))!!.groupValues[1].toDouble()

    private fun highlight(svg: String) = Regex("<path d=\"([^\"]+)\" fill=\"#4FC3F7\"").find(svg)!!.groupValues[1]
}
