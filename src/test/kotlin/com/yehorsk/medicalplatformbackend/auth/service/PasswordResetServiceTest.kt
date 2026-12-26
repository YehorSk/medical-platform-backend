package com.yehorsk.medicalplatformbackend.auth.service

import com.yehorsk.medicalplatformbackend.common.i18n.localized
import com.yehorsk.medicalplatformbackend.audit_logs.service.AuthEventService
import com.yehorsk.medicalplatformbackend.auth.database.entity.UserEntity
import com.yehorsk.medicalplatformbackend.auth.database.repository.RefreshTokenRepository
import com.yehorsk.medicalplatformbackend.auth.database.repository.UserRepository
import com.yehorsk.medicalplatformbackend.auth.exceptions.types.InvalidResetCodeException
import com.yehorsk.medicalplatformbackend.auth.exceptions.types.TooManyAttemptsException
import com.yehorsk.medicalplatformbackend.auth.service.dto.request.GetResetTokenRequestDto
import com.yehorsk.medicalplatformbackend.auth.service.dto.request.ResetPasswordRequestDto
import com.yehorsk.medicalplatformbackend.auth.service.dto.request.VerifyResetTokenRequestDto
import com.yehorsk.medicalplatformbackend.common.infra.EventPublisher
import com.yehorsk.medicalplatformbackend.common.util.PasswordEncoder
import com.yehorsk.medicalplatformbackend.notification.service.PushNotificationService
import jakarta.validation.Validation
import org.mockito.Mockito.mock
import org.mockito.Mockito.verifyNoInteractions
import org.mockito.Mockito.`when`
import org.springframework.data.redis.core.StringRedisTemplate
import org.springframework.data.redis.core.ValueOperations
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

    private val service = PasswordResetService(
        passwordEncoder = encoder,
        redisTemplate = redis,
        userRepository = users,
        refreshTokenRepository = mock(RefreshTokenRepository::class.java),
        eventPublisher = events,
        pushNotificationService = mock(PushNotificationService::class.java),
        authEventService = mock(AuthEventService::class.java),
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
}
