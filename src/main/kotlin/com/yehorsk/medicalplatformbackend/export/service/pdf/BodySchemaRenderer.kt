package com.yehorsk.medicalplatformbackend.export.service.pdf

import com.yehorsk.medicalplatformbackend.medical_card.database.entity.Gender
import com.yehorsk.medicalplatformbackend.medical_records.database.entity.BodyPart
import com.yehorsk.medicalplatformbackend.medical_records.database.entity.BodyPartSelection
import com.yehorsk.medicalplatformbackend.medical_records.database.entity.BodyRegion
import org.springframework.core.io.ClassPathResource
import org.springframework.stereotype.Component

/**
 * Builds the 2D body schema (front/back anatomy SVG with the record's body parts highlighted),
 * drawn the same way as the mobile client: base drawing + selected hit regions in light blue.
 * Like in the client, FEMALE gets the female body; MALE and UNKNOWN get the default one.
 *
 * The female SVGs are converted from the client's FrontBodyFemale.kt / BackBodyFemale.kt. Each region outline in them
 * has the lowercase BodyPart name as its id and is also the highlight shape. If the client's drawing changes,
 * change the SVG here too.
 *
 * The output is inserted into the PDF template with th:utext, which is safe ONLY because it is assembled from
 * constant resources and BodyPart/BodyRegion enum keys. Never add user-entered text to it.
 */
@Component
class BodySchemaRenderer {

    private val defaultFront = BodyDrawing(loadBase("pdf/body/front.svg"), BodySchemaPaths.front)
    private val defaultBack = BodyDrawing(loadBase("pdf/body/back.svg"), BodySchemaPaths.back)
    private val femaleFront = loadNamedDrawing("pdf/body/front-female.svg")
    private val femaleBack = loadNamedDrawing("pdf/body/back-female.svg")

    /** SVG markup for one side, or null when nothing on that side is selected. */
    fun render(selections: Collection<BodyPartSelection>, region: BodyRegion, gender: Gender): String? {
        val drawing = drawingFor(region, gender)
        val paths = selections
            .filter { it.bodyRegion == region }
            .mapNotNull { drawing.outlines[it.bodyPart] }
            .distinct()
        if (paths.isEmpty()) return null

        val highlights = paths.joinToString("") {
            """<path d="$it" fill="$HIGHLIGHT" fill-opacity="0.45" stroke="$HIGHLIGHT_STROKE" stroke-width="2"/>"""
        }
        val base = drawing.svg
        val end = base.lastIndexOf("</svg>")
        return base.substring(0, end) + highlights + base.substring(end)
    }

    private fun drawingFor(region: BodyRegion, gender: Gender): BodyDrawing {
        val female = gender == Gender.FEMALE
        return when (region) {
            BodyRegion.FRONT -> if (female) femaleFront else defaultFront
            BodyRegion.BACK -> if (female) femaleBack else defaultBack
        }
    }

    private fun loadNamedDrawing(path: String): BodyDrawing {
        val svg = loadBase(path)
        val outlines = NAMED_PATH.findAll(svg).mapNotNull { match ->
            val (name, outline) = match.destructured
            // The drawing also names shapes that are not selectable, such as the eyes
            BodyPart.entries.find { it.name.equals(name, ignoreCase = true) }?.let { it to outline }
        }.toMap()
        // Front and back are placed in the same document, where ids have to be unique
        return BodyDrawing(NAMED_PATH.replace(svg, "<path d=\"$2\""), outlines)
    }

    private fun loadBase(path: String): String {
        val svg = ClassPathResource(path).inputStream.use { it.readBytes().decodeToString() }
        // Size comes from the template's CSS; the fixed pixel size on the root element would override it
        return svg.replaceFirst(Regex("""<svg\s+width="[^"]*"\s+height="[^"]*""""), "<svg")
    }

    private class BodyDrawing(val svg: String, val outlines: Map<BodyPart, String>)

    private companion object {
        val NAMED_PATH = Regex("""<path id="([a-z_]+)" d="([^"]+)"""")

        // Same colour as the client's body map selection (Color(0x664FC3F7))
        const val HIGHLIGHT = "#4FC3F7"
        const val HIGHLIGHT_STROKE = "#0288D1"
    }
}
