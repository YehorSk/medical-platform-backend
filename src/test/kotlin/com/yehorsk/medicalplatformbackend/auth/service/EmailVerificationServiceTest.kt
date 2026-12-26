package com.yehorsk.medicalplatformbackend.auth.service

import com.yehorsk.medicalplatformbackend.audit_logs.database.model.AuditLogAction
import com.yehorsk.medicalplatformbackend.audit_logs.service.AuthEventService
import com.yehorsk.medicalplatformbackend.auth.FakeRedis
import com.yehorsk.medicalplatformbackend.auth.callsTo
import com.yehorsk.medicalplatformbackend.auth.database.repository.UserRepository
import com.yehorsk.medicalplatformbackend.auth.exceptions.types.InvalidCredentialsException
import com.yehorsk.medicalplatformbackend.auth.exceptions.types.InvalidTokenException
import com.yehorsk.medicalplatformbackend.auth.exceptions.types.UserDoesNotExistException
import com.yehorsk.medicalplatformbackend.auth.testUser
import com.yehorsk.medicalplatformbackend.common.domain.events.user.UserEvent
import com.yehorsk.medicalplatformbackend.common.i18n.localized
import com.yehorsk.medicalplatformbackend.common.infra.EventPublisher
import com.yehorsk.medicalplatformbackend.common.service.MailService
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.Mockito.verifyNoInteractions
import org.mockito.Mockito.`when`
import java.time.Duration
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class EmailVerificationServiceTest {

    private val user = testUser().also { it.hasVerifiedEmail = false }
    private val redis = FakeRedis()
    private val events = mock(EventPublisher::class.java)
    private val audit = mock(AuthEventService::class.java)
    private val users = mock(UserRepository::class.java).also {
        `when`(it.findByEmail(user.email)).thenReturn(user)
        `when`(it.findUserEntityById(user.id!!)).thenReturn(user)
    }
    private val service =
        EmailVerificationService(redis.template, mock(MailService::class.java), users, events, audit)

    @Test
    fun `token is stored for 24 hours and differs each time`() {
        val (first, owner) = service.generateVerificationToken(user.email)
        val (second, _) = service.generateVerificationToken(user.email)

        assertEquals(user, owner)
        assertNotEquals(first, second)
        assertEquals(user.id.toString(), redis.values["verification_token:$first"])
        assertEquals(Duration.ofHours(24), redis.ttls["verification_token:$first"])
    }

    @Test
    fun `token can't be created for an unknown email`() {
        assertFailsWith<UserDoesNotExistException> { service.generateVerificationToken("nobody@example.com") }
        assertTrue(redis.values.isEmpty())
    }

    @Test
    fun `resend sends a token that verifies the email`() {
        service.resendEmailVerification(user.email)

        val event = callsTo(events, "publish").single().single() as UserEvent.RequestResendVerification
        assertEquals(user.email, event.email)
        service.verifyEmail(event.verificationToken)
        assertTrue(user.hasVerifiedEmail)
    }

    @Test
    fun `resend for an unknown or verified email ends silently`() {
        user.hasVerifiedEmail = true
        service.resendEmailVerification(user.email)
        service.resendEmailVerification("nobody@example.com")

        assertTrue(redis.values.isEmpty())
        verifyNoInteractions(events)
    }

    @Test
    fun `verifying saves and audits it, and the token works once`() {
        val (token, _) = service.generateVerificationToken(user.email)

        assertEquals(localized("auth.email.verified"), service.verifyEmail(token).message)
        assertTrue(user.hasVerifiedEmail)
        verify(users).save(user)
        verify(audit).recordAfterCommit(user.id!!, AuditLogAction.EMAIL_VERIFIED)
        assertFailsWith<InvalidTokenException> { service.verifyEmail(token) }
    }

    @Test
    fun `verifying an already verified email changes nothing`() {
        val (token, _) = service.generateVerificationToken(user.email)
        user.hasVerifiedEmail = true

        assertEquals(localized("auth.email.already-verified"), service.verifyEmail(token).message)
        verify(users, never()).save(user)
        verifyNoInteractions(audit)
    }

    @Test
    fun `unknown token is rejected`() {
        assertFailsWith<InvalidTokenException> { service.verifyEmail("unknown") }
        assertFalse(user.hasVerifiedEmail)
    }

    @Test
    fun `token of a deleted user is rejected`() {
        redis.values["verification_token:orphan"] = UUID.randomUUID().toString()
        assertFailsWith<InvalidCredentialsException> { service.verifyEmail("orphan") }
    }
}
