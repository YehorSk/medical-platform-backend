package com.yehorsk.medicalplatformbackend.common.i18n

import com.yehorsk.medicalplatformbackend.auth.database.entity.UserLang
import com.yehorsk.medicalplatformbackend.auth.service.PasswordPolicy
import com.yehorsk.medicalplatformbackend.doctor.database.entity.WeekDay
import com.yehorsk.medicalplatformbackend.notification.infra.notifications.model.AppointmentNotificationType
import org.junit.jupiter.api.Test
import java.io.File
import java.text.MessageFormat
import java.util.Properties
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class MessageFilesTest {

    private val files = File("src/main/resources/lang").listFiles { f -> f.extension == "properties" }!!.toList()

    private fun load(file: File) = file.reader().use { Properties().apply { load(it) } }
        .entries.associate { it.key.toString() to it.value.toString() }

    private val english = load(files.single { it.name == "messages.properties" })

    private val usedKeys: Set<String> = buildSet {
        File("src/main/kotlin").walk().filter { it.extension == "kt" }.forEach { file ->
            val code = file.readText()
            Regex("""localized\(\s*"([^"$]+)"""").findAll(code).forEach { add(it.groupValues[1]) }
            Regex(""""\{(validation\.[^}]+)}"""").findAll(code).forEach { add(it.groupValues[1]) }
            Regex("""subjectKey = "([^"]+)"""").findAll(code).forEach { add(it.groupValues[1]) }
        }
        File("src/main/resources/templates/email").walk().filter { it.extension == "html" }.forEach { file ->
            Regex("""#\{([\w.-]+)""").findAll(file.readText()).forEach { add(it.groupValues[1]) }
        }
        PasswordPolicy.Rule.entries.forEach { add("error.auth.password.${it.name}") }
        WeekDay.entries.forEach { add("weekday.${it.name}") }
        AppointmentNotificationType.entries.forEach {
            add("push.appointment.${it.name}.title")
            add("push.appointment.${it.name}.body")
        }
    }

    @Test
    fun `every key used in the code has a text, and no text is unused`() {
        assertTrue(usedKeys.size > 100, "the scan found too few keys: ${usedKeys.size}")
        assertEquals(emptySet(), usedKeys - english.keys, "missing in messages.properties")
        assertEquals(emptySet(), english.keys - usedKeys, "unused in messages.properties")
    }

    private fun placeholders(text: String) = Regex("""'?\{\w+}'?""").findAll(text).map { it.value }.sorted().toList()

    @Test
    fun `every selectable language has a file`() {
        val expected = UserLang.entries.filter { it != UserLang.EN }.map { "messages_${it.locale.language}.properties" }
        assertEquals((expected + "messages.properties").toSet(), files.map { it.name }.toSet())
    }

    @Test
    fun `every language file has the same keys and arguments`() {
        files.forEach { file ->
            val texts = load(file)
            assertEquals(english.keys, texts.keys, file.name)
            texts.forEach { (key, text) ->
                assertEquals(placeholders(english.getValue(key)), placeholders(text), "${file.name}: $key")
                // A plain ' starts a quoted section and would swallow text; only '{max}' may use it
                assertFalse(text.replace("'{max}'", "").contains("'"), "${file.name}: $key has a plain apostrophe")
                MessageFormat(text)
                assertTrue(text.isNotBlank(), "${file.name}: $key is blank")
            }
        }
    }

    @Test
    fun `accept-language header is matched to a supported language`() {
        assertEquals(UserLang.SK, UserLang.fromAcceptLanguage("sk-SK,sk;q=0.9,en;q=0.8"))
        assertEquals(UserLang.UA, UserLang.fromAcceptLanguage("uk"))
        assertEquals(UserLang.EN, UserLang.fromAcceptLanguage("fr, en;q=0.5"))
        listOf(null, "", "fr", "*", ";;;not a header").forEach {
            assertEquals(null, UserLang.fromAcceptLanguage(it), "header: $it")
        }
    }
}
