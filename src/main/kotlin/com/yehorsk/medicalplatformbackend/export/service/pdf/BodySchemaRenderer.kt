package com.yehorsk.medicalplatformbackend.export.service.pdf

import com.yehorsk.medicalplatformbackend.medical_records.database.entity.BodyPartSelection
import com.yehorsk.medicalplatformbackend.medical_records.database.entity.BodyRegion
import org.springframework.core.io.ClassPathResource
import org.springframework.stereotype.Component

/**
 * Builds the 2D body schema (front/back anatomy SVG with the record's body parts highlighted),
 * drawn the same way as the mobile client: base drawing + selected hit regions in light blue.
 *
 * The output is inserted into the PDF template with th:utext, which is safe ONLY because it is assembled from
 * constant resources and BodyPart/BodyRegion enum keys. Never add user-entered text to it.
 */
@Component
class BodySchemaRenderer {

    private val frontBase: String = loadBase("pdf/body/front.svg")
    private val backBase: String = loadBase("pdf/body/back.svg")

    /** SVG markup for one side, or null when nothing on that side is selected. */
    fun render(selections: Collection<BodyPartSelection>, region: BodyRegion): String? {
        val paths = selections
            .filter { it.bodyRegion == region }
            .mapNotNull { BodySchemaPaths.pathFor(it.bodyPart, region) }
            .distinct()
        if (paths.isEmpty()) return null

        val highlights = paths.joinToString("") {
            """<path d="$it" fill="$HIGHLIGHT" fill-opacity="0.45" stroke="$HIGHLIGHT_STROKE" stroke-width="2"/>"""
        }
        val base = if (region == BodyRegion.FRONT) frontBase else backBase
        val end = base.lastIndexOf("</svg>")
        return base.substring(0, end) + highlights + base.substring(end)
    }

    private fun loadBase(path: String): String {
        val svg = ClassPathResource(path).inputStream.use { it.readBytes().decodeToString() }
        // Size comes from the template's CSS; the fixed pixel size on the root element would override it
        return svg.replaceFirst(Regex("""<svg\s+width="[^"]*"\s+height="[^"]*""""), "<svg")
    }

    private companion object {
        // Same colour as the client's body map selection (Color(0x664FC3F7))
        const val HIGHLIGHT = "#4FC3F7"
        const val HIGHLIGHT_STROKE = "#0288D1"
    }
}
