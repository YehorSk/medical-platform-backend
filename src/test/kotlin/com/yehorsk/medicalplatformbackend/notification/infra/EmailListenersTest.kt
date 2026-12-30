package com.yehorsk.medicalplatformbackend.notification.infra

import ch.qos.logback.classic.Logger
import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.core.read.ListAppender
import com.yehorsk.medicalplatformbackend.auth.callsTo
import com.yehorsk.medicalplatformbackend.auth.database.entity.UserEntity
import com.yehorsk.medicalplatformbackend.auth.database.repository.UserRepository
import com.yehorsk.medicalplatformbackend.common.domain.events.audit.AuditLogEvent
import com.yehorsk.medicalplatformbackend.common.domain.events.user.UserEvent
import com.yehorsk.medicalplatformbackend.common.service.MailService
import com.yehorsk.medicalplatformbackend.notification.service.PushNotificationService
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.mockito.Mockito.mock
import org.mockito.Mockito.verify
import org.mockito.Mockito.verifyNoInteractions
import org.mockito.Mockito.`when`
import org.slf4j.LoggerFactory
import org.springframework.mail.MailSendException
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertFalse

/** A failed email must neither be rethrown (RabbitMQ would redeliver it in a loop) nor leak the address to the logs. */
class EmailListenersTest {

    private val address = "jane@example.com"
    private val user = UserEntity(
        id = UUID.randomUUID(), email = address, hashedPassword = "x", firstName = "Jane", lastName = "Doe"
    )
    private val id = user.id!!

    // Every send fails with an error that quotes the address
    private val mail = mock(MailService::class.java) { throw MailSendException("550 $address rejected") }
    private val users = mock(UserRepository::class.java).also { `when`(it.findUserEntityById(id)).thenReturn(user) }

    private val push = mock(PushNotificationService::class.java)

    private val logs = ListAppender<ILoggingEvent>()
    private val loggers = listOf(NotificationUserEventListener::class, AuditLogEventListener::class)
        .map { LoggerFactory.getLogger(it.java) as Logger }

    @BeforeEach
    fun capture() {
        logs.start()
        loggers.forEach { it.addAppender(logs) }
    }

    @AfterEach
    fun release() = loggers.forEach { it.detachAppender(logs) }

    private fun assertLoggedSafely(count: Int) {
        assertEquals(count, logs.list.size)
        logs.list.forEach {
            assertFalse(it.formattedMessage.contains(address), it.formattedMessage)
            assertEquals(null, it.throwableProxy, "the full exception must not be logged")
        }
    }

    @Test
    fun `failed account emails are logged, not rethrown`() {
        val listener = NotificationUserEventListener(mail, users, push)
        listOf(
            UserEvent.Created(id, address, "Jane Doe", "token"),
            UserEvent.RequestResendVerification(id, address, "Jane Doe", "token"),
            UserEvent.RequestResetPassword(id, address, "Jane Doe", "123456", 10),
            UserEvent.PasswordChanged(id),
            UserEvent.SignedInOnNewDevice(id, UUID.randomUUID(), otherDevicesSignedIn = false),
        ).forEach(listener::handleUserEvent)
        assertLoggedSafely(5)
    }

    @Test
    fun `other devices get a push about a new sign-in even if the email fails`() {
        val session = UUID.randomUUID()
        val listener = NotificationUserEventListener(mail, users, push)
        listener.handleUserEvent(UserEvent.SignedInOnNewDevice(id, session, otherDevicesSignedIn = true))
        verify(push).sendNewSignInNotification(id, session)
        assertLoggedSafely(1)
    }

    @Test
    fun `without another device there is an email but no push`() {
        val workingMail = mock(MailService::class.java)
        NotificationUserEventListener(workingMail, users, push)
            .handleUserEvent(UserEvent.SignedInOnNewDevice(id, UUID.randomUUID(), otherDevicesSignedIn = false))
        verifyNoInteractions(push)
        assertEquals(1, callsTo(workingMail, "sendNewSignInEmail").size)
    }

    @Test
    fun `a failed push is logged and the email is still sent`() {
        val workingMail = mock(MailService::class.java)
        val failingPush = mock(PushNotificationService::class.java) { throw IllegalStateException(address) }
        NotificationUserEventListener(workingMail, users, failingPush)
            .handleUserEvent(UserEvent.SignedInOnNewDevice(id, UUID.randomUUID(), otherDevicesSignedIn = true))
        assertEquals(1, callsTo(workingMail, "sendNewSignInEmail").size)
        assertLoggedSafely(1)
    }

    @Test
    fun `a failed medical card email is logged, not rethrown`() {
        AuditLogEventListener(mail, users).handle(AuditLogEvent.MedicalCardAccessed(patientId = id, doctorId = id))
        assertLoggedSafely(1)
    }
}
