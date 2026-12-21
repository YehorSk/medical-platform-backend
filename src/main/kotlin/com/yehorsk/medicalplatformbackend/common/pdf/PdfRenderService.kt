package com.yehorsk.medicalplatformbackend.common.pdf

import com.openhtmltopdf.outputdevice.helper.BaseRendererBuilder.FontStyle
import com.openhtmltopdf.outputdevice.helper.ExternalResourceControlPriority
import com.openhtmltopdf.pdfboxout.PdfRendererBuilder
import com.openhtmltopdf.svgsupport.BatikSVGDrawer
import com.openhtmltopdf.util.XRLog
import org.jsoup.Jsoup
import org.jsoup.helper.W3CDom
import org.jsoup.parser.ParseSettings
import org.jsoup.parser.Parser
import org.slf4j.LoggerFactory
import org.springframework.core.io.ClassPathResource
import org.springframework.stereotype.Service
import org.thymeleaf.ITemplateEngine
import org.thymeleaf.context.Context
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.Locale

/**
 * Renders a Thymeleaf template (templates/pdf/...) to PDF bytes, fully in memory.
 *
 * Security:
 *  - every external resource (http, file, classpath URLs inside the document) is refused, so content in a
 *    medical record can never make the server fetch something;
 *  - SVG scripts and SVG external resources are disabled;
 *  - OpenHTMLtoPDF's own logging is off, and failures are reported without document content.
 */
@Service
class PdfRenderService(
    private val templateEngine: ITemplateEngine
) {

    private val logger = LoggerFactory.getLogger(javaClass)

    private val fonts: List<PdfFont> = listOf(
        PdfFont("fonts/NotoSans-Regular.ttf", 400, FontStyle.NORMAL),
        PdfFont("fonts/NotoSans-Bold.ttf", 700, FontStyle.NORMAL),
    ).onEach { it.bytes }

    init {
        // OpenHTMLtoPDF logs through java.util.logging; its messages can quote document fragments
        XRLog.setLoggingEnabled(false)
    }

    /**
     * @param template template name under templates/, e.g. "pdf/medical-record"
     * @param variables template model; values are escaped by Thymeleaf except where a template uses th:utext
     */
    fun render(template: String, variables: Map<String, Any?>): ByteArray {
        try {
            val html = templateEngine.process(template, Context(Locale.ENGLISH, variables))

            // Case-preserving parse: the default lowercases attribute names, which breaks SVG's viewBox
            val parser = Parser.htmlParser().settings(ParseSettings.preserveCase)
            val document = W3CDom().fromJsoup(Jsoup.parse(html, BASE_URI, parser))

            val output = ByteArrayOutputStream()
            PdfRendererBuilder()
                .useFastMode()
                .withW3cDocument(document, BASE_URI)
                .useUriResolver { _, _ -> null }
                .useExternalResourceAccessControl({ _, _ -> false }, ExternalResourceControlPriority.RUN_BEFORE_RESOLVING_URI)
                .useExternalResourceAccessControl({ _, _ -> false }, ExternalResourceControlPriority.RUN_AFTER_RESOLVING_URI)
                .useSVGDrawer(
                    BatikSVGDrawer(
                        BatikSVGDrawer.SvgScriptMode.SECURE,
                        BatikSVGDrawer.SvgExternalResourceMode.SECURE
                    )
                )
                .apply {
                    fonts.forEach { font ->
                        useFont({ ByteArrayInputStream(font.bytes) }, FONT_FAMILY, font.weight, font.style, true)
                    }
                }
                .withProducer(PRODUCER)
                .toStream(output)
                .run()
            return output.toByteArray()
        } catch (e: Exception) {
            // Exception messages from the template/HTML/PDF layers may quote document content: log the type only
            logger.error("Failed to render PDF template {} ({})", template, e.javaClass.name)
            throw PdfRenderingException(template)
        }
    }

    private class PdfFont(val path: String, val weight: Int, val style: FontStyle) {
        val bytes: ByteArray by lazy { ClassPathResource(path).inputStream.use { it.readBytes() } }
    }

    companion object {
        const val FONT_FAMILY = "Noto Sans"
        private const val PRODUCER = "MedConnect"

        // Never resolved: every external resource is refused above
        private const val BASE_URI = "about:blank"
    }
}

/** Rendering failed. Carries no document content; the cause is logged by type only. */
class PdfRenderingException(template: String) : RuntimeException("Failed to render PDF template $template")
