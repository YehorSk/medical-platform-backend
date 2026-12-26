package com.yehorsk.medicalplatformbackend.auth.service

import com.yehorsk.medicalplatformbackend.common.i18n.localized
import com.yehorsk.medicalplatformbackend.audit_logs.database.model.AuditFailureReason
import com.yehorsk.medicalplatformbackend.audit_logs.database.model.AuditLogAction
import com.yehorsk.medicalplatformbackend.audit_logs.database.model.AuditLogOutcome
import com.yehorsk.medicalplatformbackend.audit_logs.service.AuthEventService
import com.yehorsk.medicalplatformbackend.auth.callsTo
import com.yehorsk.medicalplatformbackend.auth.database.entity.UserEntity
import com.yehorsk.medicalplatformbackend.auth.database.repository.RefreshTokenRepository
import com.yehorsk.medicalplatformbackend.auth.database.repository.UserRepository
import com.yehorsk.medicalplatformbackend.auth.exceptions.types.InvalidResetCodeException
import com.yehorsk.medicalplatformbackend.auth.exceptions.types.TooManyAttemptsException
import com.yehorsk.medicalplatformbackend.auth.exceptions.types.WeakPasswordException
import com.yehorsk.medicalplatformbackend.auth.service.dto.request.GetResetTokenRequestDto
import com.yehorsk.medicalplatformbackend.auth.service.dto.request.ResetPasswordRequestDto
import com.yehorsk.medicalplatformbackend.auth.service.dto.request.VerifyResetTokenRequestDto
import com.yehorsk.medicalplatformbackend.common.domain.events.user.UserEvent
import com.yehorsk.medicalplatformbackend.common.infra.EventPublisher
import com.yehorsk.medicalplatformbackend.common.util.PasswordEncoder
import com.yehorsk.medicalplatformbackend.notification.service.PushNotificationService
import jakarta.validation.Validation
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.Mockito.verifyNoInteractions
import org.mockito.Mockito.`when`
import org.springframework.data.redis.core.StringRedisTemplate
import org.springframework.data.redis.core.ValueOperations
import java.time.Duration
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class PasswordResetServiceTest {

    private val known = "jane@example.com"
    private val unknown = "nobody@example.com"
    private val userId = UUID.randomUUID()
    private val encoder = PasswordEncoder()

    private val user = UserEntity(
        id = userId, email = known, hashedPassword = "x", firstName = "Jane", lastName = "Doe"
    )

    @Suppress("UNCHECKED_CAST")
    private val ops = mock(ValueOperations::class.java) as ValueOperations<String, String>
    private val redis = mock(StringRedisTemplate::class.java).also { `when`(it.opsForValue()).thenReturn(ops) }
    private val users = mock(UserRepository::class.java).also { `when`(it.findByEmail(known)).thenReturn(user) }
    private val events = mock(EventPublisher::class.java)
    private val refreshTokens = mock(RefreshTokenRepository::class.java)
    private val push = mock(PushNotificationService::class.java)
    private val audit = mock(AuthEventService::class.java)

    private val service = PasswordResetService(
        passwordEncoder = encoder,
        redisTemplate = redis,
        userRepository = users,
        refreshTokenRepository = refreshTokens,
        eventPublisher = events,
        pushNotificationService = push,
        authEventService = audit,
        passwordPolicy = PasswordPolicy(emptySet())
    )

    private fun attempts(email: String, count: Long) =
        `when`(ops.increment("reset:attempts:$email")).thenReturn(count)

    @Test
    fun `reset request gives the same answer for unknown and known emails`() {
        val forUnknown = service.requestReset(GetResetTokenRequestDto(unknown))
        val forKnown = service.requestReset(GetResetTokenRequestDto(known))

        assertEquals(forKnown.message, forUnknown.message)
    }

    @Test
    fun `reset request for an unknown email sends nothing`() {
        service.requestReset(GetResetTokenRequestDto(unknown))
        verifyNoInteractions(events)
    }

    @Test
    fun `wrong code and unknown email fail the same way`() {
        attempts(known, 1)
        attempts(unknown, 1)
        `when`(ops.get("reset:code:$userId")).thenReturn(encoder.encode("123456"))

        val forKnown = assertFailsWith<InvalidResetCodeException> {
            service.verifyCode(VerifyResetTokenRequestDto(known, "654321"))
        }
        val forUnknown = assertFailsWith<InvalidResetCodeException> {
            service.verifyCode(VerifyResetTokenRequestDto(unknown, "654321"))
        }
        assertEquals(forKnown.errorCode, forUnknown.errorCode)
        assertEquals(forKnown.message, forUnknown.message)
    }

    @Test
    fun `missing code fails the same way as a wrong code`() {
        attempts(known, 1)
        `when`(ops.get("reset:code:$userId")).thenReturn(null)

        assertFailsWith<InvalidResetCodeException> {
            service.verifyCode(VerifyResetTokenRequestDto(known, "123456"))
        }
    }

    @Test
    fun `unknown emails also hit the attempt limit`() {
        attempts(unknown, 6)
        assertFailsWith<TooManyAttemptsException> {
            service.verifyCode(VerifyResetTokenRequestDto(unknown, "123456"))
        }
    }

    @Test
    fun `correct code passes`() {
        attempts(known, 1)
        `when`(ops.get("reset:code:$userId")).thenReturn(encoder.encode("123456"))

        assertEquals(localized("auth.reset-code.verified"), service.verifyCode(VerifyResetTokenRequestDto(known, "123456")).message)
    }

    @Test
    fun `reset request DTO rejects a mismatched confirmation`() {
        val validator = Validation.buildDefaultValidatorFactory().validator
        val violations = validator.validate(
            ResetPasswordRequestDto(known, "correct horse battery", "something else entirely", "123456")
        )
        assertTrue(violations.any { it.propertyPath.toString() == "passwordConfirm" })
    }

    private val newPassword = "a brand new passphrase"

    private fun storedCode(code: String = "123456") =
        `when`(ops.get("reset:code:$userId")).thenReturn(encoder.encode(code))

    private fun reset(password: String = newPassword, code: String = "123456") =
        service.resetPassword(ResetPasswordRequestDto(known, password, password, code))

    private fun verifyFailureAudited(reason: AuditFailureReason) =
        verify(audit).record(userId, AuditLogAction.PASSWORD_RESET_CODE_CHECK, AuditLogOutcome.FAILED, reason)

    private fun assertPasswordUnchanged() {
        assertEquals("x", user.hashedPassword)
        verify(users, never()).save(user)
        verifyNoInteractions(refreshTokens, push, events)
    }

    @Test
    fun `reset request emails a 6-digit code, stores its hash for 10 minutes and restarts the attempts`() {
        service.requestReset(GetResetTokenRequestDto(known))

        val code = (callsTo(events, "publish").single().single() as UserEvent.RequestResetPassword).passwordResetToken
        assertTrue(code.matches(Regex("\\d{6}")))
        val (key, hash, ttl) = callsTo(ops, "set").single()
        assertEquals("reset:code:$userId", key)
        assertTrue(encoder.matches(code, hash as String))
        assertEquals(Duration.ofMinutes(10), ttl)
        verify(redis).delete("reset:attempts:$known")
        verify(audit).record(userId, AuditLogAction.PASSWORD_RESET_REQUESTED)
    }

    @Test
    fun `reset changes the password, ends all sessions and uses up the code`() {
        attempts(known, 1)
        storedCode()
        reset()

        assertTrue(encoder.matches(newPassword, user.hashedPassword))
        verify(users).save(user)
        verify(refreshTokens).deleteByUserId(userId)
        verify(push).unregisterAllDevices(userId)
        verify(redis).delete(listOf("reset:code:$userId", "reset:attempts:$known"))
        verify(audit).record(userId, AuditLogAction.PASSWORD_RESET)
        val event = callsTo(events, "publishAfterCommit").single().single() as UserEvent.PasswordChanged
        assertEquals(userId, event.userId)
    }

    @Test
    fun `reset with a wrong code changes nothing and is audited`() {
        attempts(known, 1)
        storedCode()
        assertFailsWith<InvalidResetCodeException> { reset(code = "654321") }
        assertPasswordUnchanged()
        verifyFailureAudited(AuditFailureReason.INVALID_RESET_CODE)
    }

    @Test
    fun `reset with an expired code changes nothing and is audited`() {
        attempts(known, 1)
        assertFailsWith<InvalidResetCodeException> { reset() }
        assertPasswordUnchanged()
        verifyFailureAudited(AuditFailureReason.EXPIRED_RESET_CODE)
    }

    @Test
    fun `reset with a weak password changes nothing and keeps the code`() {
        attempts(known, 1)
        storedCode()
        assertFailsWith<WeakPasswordException> { reset(password = "short") }
        assertPasswordUnchanged()
        assertEquals(emptyList(), callsTo(redis, "delete"))
    }

    @Test
    fun `fifth attempt still works, the sixth removes the code`() {
        storedCode()
        attempts(known, 5)
        service.verifyCode(VerifyResetTokenRequestDto(known, "123456"))

        attempts(known, 6)
        assertFailsWith<TooManyAttemptsException> { reset() }
        assertPasswordUnchanged()
        verify(redis).delete("reset:code:$userId")
        verifyFailureAudited(AuditFailureReason.TOO_MANY_ATTEMPTS)
    }
}
