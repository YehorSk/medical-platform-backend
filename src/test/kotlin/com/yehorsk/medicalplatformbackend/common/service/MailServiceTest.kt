package com.yehorsk.medicalplatformbackend.common.service

import org.mockito.Mockito.clearInvocations
import com.yehorsk.medicalplatformbackend.auth.database.entity.UserLang
import com.yehorsk.medicalplatformbackend.common.i18n.testMessageSource
import jakarta.mail.internet.MimeMessage
import jakarta.mail.internet.InternetAddress
import org.eclipse.angus.mail.smtp.SMTPAddressFailedException
import org.mockito.ArgumentMatchers.any
import org.mockito.Mockito.doThrow
import org.mockito.Mockito.times
import org.springframework.mail.MailAuthenticationException
import org.springframework.mail.MailException
import org.springframework.mail.MailSendException
import kotlin.test.assertFailsWith
import org.junit.jupiter.api.Test
import org.mockito.ArgumentCaptor
import org.mockito.Mockito.mock
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.springframework.mail.javamail.JavaMailSender
import org.thymeleaf.spring6.SpringTemplateEngine
import org.thymeleaf.templatemode.TemplateMode
import org.thymeleaf.templateresolver.ClassLoaderTemplateResolver
import java.time.Duration
import java.time.Instant
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse

/** Renders the real email templates with the real texts. */
class MailServiceTest {

    private val messages = testMessageSource()
    private val sender = mock(JavaMailSender::class.java).also {
        `when`(it.createMimeMessage()).thenAnswer { MimeMessage(null as jakarta.mail.Session?) }
    }
    private val service = MailService(
        mailSender = sender,
        templateEngine = SpringTemplateEngine().apply {
            setTemplateResolver(ClassLoaderTemplateResolver().apply {
                prefix = "templates/"
                suffix = ".html"
                templateMode = TemplateMode.HTML
                characterEncoding = "UTF-8"
            })
            setTemplateEngineMessageSource(messages)
        },
        messageSource = messages,
        from = "info@example.com",
        retryBackoff = Duration.ofMillis(1)
    )

    private fun sent(): Pair<String, String> {
        val captor = ArgumentCaptor.forClass(MimeMessage::class.java)
        verify(sender).send(captor.capture())
        val html = captor.value.content as String
        assertFalse(html.contains("??"), "missing text in: $html")
        assertFalse(Regex("""\sth:""").containsMatchIn(html), "unprocessed template attribute in: $html")
        assertFalse(Regex("""<img|<link|<script|https?://(?!www\.thymeleaf)""").containsMatchIn(html), "external content in: $html")
        return captor.value.subject to html
    }

    @Test
    fun `verification email has the link as a button and as text`() {
        service.sendVerificationEmail("jane@example.com", "tok-1", UserLang.EN)
        val (subject, html) = sent()
        assertEquals("Verify your email", subject)
        assertContains(html, "Hello,")
        assertContains(html, """href="medicalplatform://app/verify-email?token=tok-1"""")
        assertContains(html, ">medicalplatform://app/verify-email?token=tok-1<")
    }

    @Test
    fun `reset email uses the recipient's language`() {
        service.sendPasswordResetEmail("jane@example.com", "123456", Duration.ofMinutes(10), UserLang.SK)
        val (subject, html) = sent()
        assertEquals("Obnovenie hesla", subject)
        assertContains(html, """lang="sk"""")
        assertContains(html, "Dobrý deň,")
        assertContains(html, ">123456<")
        assertContains(html, "Platnosť kódu vyprší o 10 min.")
    }

    @Test
    fun `password changed email shows the time`() {
        service.sendPasswordChangedEmail("jane@example.com", "Jane Doe", Instant.parse("2026-12-25T10:15:00Z"), UserLang.EN)
        val html = sent().second
        assertContains(html, "Hello Jane Doe,")
        assertContains(html, "was changed on 2026-12-25 10:15 UTC.")
    }

    @Test
    fun `new sign-in email shows the time in every language`() {
        UserLang.entries.forEach {
            clearInvocations(sender)
            service.sendNewSignInEmail("jane@example.com", "Jane Doe", Instant.parse("2026-12-26T10:15:00Z"), it)
            assertContains(sent().second, "2026-12-26 10:15 UTC")
        }
    }

    @Test
    fun `names are escaped`() {
        service.sendMedicalCardAccessedEmail(
            "jane@example.com", "<b>Jane</b>", "<a href='x'>Doc</a> {0} \${7*7}", UserLang.EN
        )
        val html = sent().second
        assertContains(html, "&lt;b&gt;Jane&lt;/b&gt;")
        assertFalse(html.contains("<a href='x'>"))
        assertContains(html, "{0} \${7*7}")
    }

    private val anyMail get() = any(MimeMessage::class.java)

    private fun sendAny() = service.sendVerificationEmail("jane@example.com", "tok-1", UserLang.EN)

    private fun smtpFailure(code: Int) = MailSendException(
        mapOf<Any, Exception>(
            "mail" to SMTPAddressFailedException(InternetAddress("jane@example.com"), "RCPT TO", code, "jane@example.com refused")
        )
    )

    @Test
    fun `short failures are retried until the email is sent`() {
        doThrow(MailSendException("connection failed")).doThrow(smtpFailure(451)).doNothing().`when`(sender).send(anyMail)
        sendAny()
        verify(sender, times(3)).send(anyMail)
    }

    @Test
    fun `sending stops after three attempts`() {
        doThrow(MailSendException("connection failed")).`when`(sender).send(anyMail)
        assertFailsWith<MailSendException> { sendAny() }
        verify(sender, times(3)).send(anyMail)
    }

    @Test
    fun `failures that cannot fix themselves are not retried`() {
        listOf(MailAuthenticationException("bad login"), smtpFailure(550)).forEachIndexed { index, error ->
            doThrow(error).`when`(sender).send(anyMail)
            assertFailsWith<MailException> { sendAny() }
            verify(sender, times(index + 1)).send(anyMail)
        }
    }
}
