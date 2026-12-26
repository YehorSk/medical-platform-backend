package com.yehorsk.medicalplatformbackend.auth.service

import com.yehorsk.medicalplatformbackend.audit_logs.service.AuthEventService
import com.yehorsk.medicalplatformbackend.auth.database.entity.UserEntity
import com.yehorsk.medicalplatformbackend.auth.database.entity.UserLang
import com.yehorsk.medicalplatformbackend.auth.database.repository.RefreshTokenRepository
import com.yehorsk.medicalplatformbackend.auth.database.repository.UserRepository
import com.yehorsk.medicalplatformbackend.auth.service.dto.request.GetResetTokenRequestDto
import com.yehorsk.medicalplatformbackend.auth.service.dto.request.ResetPasswordRequestDto
import com.yehorsk.medicalplatformbackend.common.domain.events.user.UserEvent
import com.yehorsk.medicalplatformbackend.common.infra.EventPublisher
import com.yehorsk.medicalplatformbackend.common.service.MailService
import com.yehorsk.medicalplatformbackend.common.util.PasswordEncoder
import com.yehorsk.medicalplatformbackend.notification.infra.NotificationUserEventListener
import com.yehorsk.medicalplatformbackend.notification.service.PushNotificationService
import org.junit.jupiter.api.Test
import org.mockito.Mockito.mock
import org.mockito.Mockito.mockingDetails
import org.mockito.Mockito.`when`
import org.springframework.data.redis.core.StringRedisTemplate
import org.springframework.data.redis.core.ValueOperations
import java.util.UUID
import kotlin.test.assertEquals

class AccountEmailLanguageTest {

    private val encoder = PasswordEncoder()
    private val user = UserEntity(
        id = UUID.randomUUID(), email = "jane@example.com", hashedPassword = "x",
        firstName = "Jane", lastName = "Doe", lang = UserLang.SK
    )

    @Suppress("UNCHECKED_CAST")
    private val ops = mock(ValueOperations::class.java) as ValueOperations<String, String>
    private val redis = mock(StringRedisTemplate::class.java).also { `when`(it.opsForValue()).thenReturn(ops) }
    private val users = mock(UserRepository::class.java).also {
        `when`(it.findByEmail(user.email)).thenReturn(user)
        `when`(it.findUserEntityById(user.id!!)).thenReturn(user)
    }
    private val events = mock(EventPublisher::class.java)
    private val mail = mock(MailService::class.java)

    private val reset = PasswordResetService(
        encoder, redis, users, mock(RefreshTokenRepository::class.java), events,
        mock(PushNotificationService::class.java), mock(AuthEventService::class.java), PasswordPolicy(emptySet())
    )
    private val verification = EmailVerificationService(redis, mail, users, events, mock(AuthEventService::class.java))

    /** Passes the published events to the real listener and returns the languages of the emails it sends. */
    private fun emailLanguages(): List<UserLang> {
        val listener = NotificationUserEventListener(mail, users)
        mockingDetails(events).invocations.flatMap { it.arguments.toList() }
            .filterIsInstance<UserEvent>().forEach(listener::handleUserEvent)
        assertEquals(UserLang.SK, user.lang, "the saved language must not change")
        return mockingDetails(mail).invocations.map { call -> call.arguments.filterIsInstance<UserLang>().single() }
    }

    @Test
    fun `reset code email uses the requested language, then the saved one`() {
        reset.requestReset(GetResetTokenRequestDto(user.email, UserLang.UA))
        reset.requestReset(GetResetTokenRequestDto(user.email))
        assertEquals(listOf(UserLang.UA, UserLang.SK), emailLanguages())
    }

    @Test
    fun `resent verification email uses the requested language, then the saved one`() {
        verification.resendEmailVerification(user.email, UserLang.UA)
        verification.resendEmailVerification(user.email)
        assertEquals(listOf(UserLang.UA, UserLang.SK), emailLanguages())
    }

    @Test
    fun `password changed email uses the requested language, then the saved one`() {
        `when`(ops.increment("reset:attempts:${user.email}")).thenReturn(1)
        `when`(ops.get("reset:code:${user.id}")).thenReturn(encoder.encode("123456"))
        listOf(UserLang.UA, null).forEach { lang ->
            val password = "a brand new passphrase"
            reset.resetPassword(ResetPasswordRequestDto(user.email, password, password, "123456", lang))
        }
        assertEquals(listOf(UserLang.UA, UserLang.SK), emailLanguages())
    }
}
