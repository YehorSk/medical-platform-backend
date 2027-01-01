package com.yehorsk.medicalplatformbackend.common.service

import com.yehorsk.medicalplatformbackend.auth.database.entity.UserLang
import com.yehorsk.medicalplatformbackend.common.i18n.localized
import com.yehorsk.medicalplatformbackend.common.i18n.resolve
import jakarta.mail.internet.MimeMessage
import org.eclipse.angus.mail.smtp.SMTPAddressFailedException
import org.eclipse.angus.mail.smtp.SMTPSendFailedException
import org.eclipse.angus.mail.smtp.SMTPSenderFailedException
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Value
import org.springframework.context.MessageSource
import org.springframework.mail.MailAuthenticationException
import org.springframework.mail.MailException
import org.springframework.mail.MailSendException
import org.springframework.mail.javamail.JavaMailSender
import org.springframework.mail.javamail.MimeMessageHelper
import org.springframework.stereotype.Service
import org.springframework.web.util.UriComponentsBuilder
import org.thymeleaf.ITemplateEngine
import org.thymeleaf.context.Context
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/**
 * Sends the emails in templates/email, in the recipient's language.
 * Subjects never contain user data; template values are HTML-escaped by Thymeleaf.
 *
 * Short failures are retried here with a growing delay. Callers must catch what is still thrown and must not log it
 * in full: mail errors can quote the recipient's address.
 */
@Service
class MailService(
    private val mailSender: JavaMailSender,
    private val templateEngine: ITemplateEngine,
    private val messageSource: MessageSource,
    @param:Value($$"${spring.mail.from}")
    private val from: String,
    @param:Value($$"${medical-platform.mail.retry-backoff:PT2S}")
    private val retryBackoff: Duration
) {

    private val logger = LoggerFactory.getLogger(javaClass)

    // No name in the reset and verification emails: a stranger can register someone else's address with any text as name
    fun sendPasswordResetEmail(
        email: String,
        token: String,
        expiresIn: Duration,
        lang: UserLang
    ) = send(
        to = email,
        lang = lang,
        template = "password-reset",
        subjectKey = "email.password-reset.subject",
        variables = mapOf(
            "code" to token,
            "expiresInMinutes" to expiresIn.toMinutes()
        )
    )

    fun sendPasswordChangedEmail(
        email: String,
        username: String,
        changedAt: Instant,
        lang: UserLang
    ) = send(
        to = email,
        lang = lang,
        template = "password-changed",
        subjectKey = "email.password-changed.subject",
        variables = mapOf(
            "username" to username,
            "changedAt" to TIME_FORMAT.format(changedAt)
        )
    )

    fun sendNewSignInEmail(
        email: String,
        username: String,
        signedInAt: Instant,
        lang: UserLang
    ) = send(
        to = email,
        lang = lang,
        template = "new-sign-in",
        subjectKey = "email.new-sign-in.subject",
        variables = mapOf(
            "username" to username,
            "signedInAt" to TIME_FORMAT.format(signedInAt)
        )
    )

    fun sendVerificationEmail(
        email: String,
        token: String,
        lang: UserLang
    ) {
        val verificationLink = UriComponentsBuilder
            .newInstance()
            .scheme("medicalplatform")
            .host("app")
            .path("/verify-email")
            .queryParam("token", token)
            .build()
            .toUriString()

        send(
            to = email,
            lang = lang,
            template = "verify-email",
            subjectKey = "email.verify.subject",
            variables = mapOf("verificationLink" to verificationLink)
        )
    }

    fun sendMedicalCardAccessedEmail(
        email: String,
        username: String,
        doctorUsername: String,
        lang: UserLang
    ) = send(
        to = email,
        lang = lang,
        template = "medical-card-accessed",
        subjectKey = "email.card-accessed.subject",
        variables = mapOf("username" to username, "doctorUsername" to doctorUsername)
    )

    private fun send(to: String, lang: UserLang, template: String, subjectKey: String, variables: Map<String, Any>) {
        val message = mailSender.createMimeMessage()
        val helper = MimeMessageHelper(message, "UTF-8")
        helper.setFrom(from)
        helper.setTo(to)
        helper.setSubject(messageSource.resolve(localized(subjectKey), lang.locale))
        helper.setText(templateEngine.process("email/$template", Context(lang.locale, variables)), true)
        sendWithRetry(message, template)
    }

    private fun sendWithRetry(message: MimeMessage, template: String) {
        for (attempt in 1..MAX_ATTEMPTS) {
            try {
                mailSender.send(message)
                return
            } catch (e: MailException) {
                val code = smtpCode(e)
                logger.warn(
                    "Sending email {} failed, attempt {}/{} ({}, SMTP code {})",
                    template, attempt, MAX_ATTEMPTS, e.javaClass.simpleName, code ?: "none"
                )
                if (attempt == MAX_ATTEMPTS || isPermanent(e, code)) throw e
                Thread.sleep(retryBackoff.multipliedBy(1L shl (attempt - 1)).toMillis())
            }
        }
    }

    // Wrong login, or a 5xx reply such as a rejected address or a used-up sending limit: trying again can't help
    private fun isPermanent(e: MailException, smtpCode: Int?): Boolean =
        e is MailAuthenticationException || (smtpCode != null && smtpCode >= 500)

    private fun smtpCode(e: MailException): Int? {
        val roots = listOf<Throwable>(e) + (e as? MailSendException)?.messageExceptions.orEmpty()
        return roots.asSequence()
            .flatMap { root -> generateSequence(root) { it.cause } }
            .firstNotNullOfOrNull {
                when (it) {
                    is SMTPAddressFailedException -> it.returnCode
                    is SMTPSenderFailedException -> it.returnCode
                    is SMTPSendFailedException -> it.returnCode
                    else -> null
                }
            }
    }

    private companion object {
        const val MAX_ATTEMPTS = 3

        val TIME_FORMAT: DateTimeFormatter =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm 'UTC'").withZone(ZoneOffset.UTC)
    }
}
