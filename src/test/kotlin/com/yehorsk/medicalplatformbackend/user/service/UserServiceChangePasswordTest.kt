package com.yehorsk.medicalplatformbackend.user.service

import org.mockito.Mockito.verifyNoInteractions
import com.yehorsk.medicalplatformbackend.auth.database.entity.SessionEndReason
import com.yehorsk.medicalplatformbackend.auth.service.SessionService
import com.yehorsk.medicalplatformbackend.auth.service.UserLanguageService
import com.yehorsk.medicalplatformbackend.audit_logs.database.model.AuditFailureReason
import com.yehorsk.medicalplatformbackend.audit_logs.database.model.AuditLogAction
import com.yehorsk.medicalplatformbackend.audit_logs.database.model.AuditLogOutcome
import com.yehorsk.medicalplatformbackend.audit_logs.service.AuthEventService
import com.yehorsk.medicalplatformbackend.auth.database.entity.UserEntity
import com.yehorsk.medicalplatformbackend.auth.database.repository.UserRepository
import com.yehorsk.medicalplatformbackend.auth.exceptions.types.WeakPasswordException
import com.yehorsk.medicalplatformbackend.auth.exceptions.types.WrongCurrentPasswordException
import com.yehorsk.medicalplatformbackend.auth.service.PasswordPolicy
import com.yehorsk.medicalplatformbackend.auth.service.PasswordResetService
import com.yehorsk.medicalplatformbackend.auth.service.TermsService
import com.yehorsk.medicalplatformbackend.common.infra.EventPublisher
import com.yehorsk.medicalplatformbackend.common.security.CurrentUserProvider
import com.yehorsk.medicalplatformbackend.common.util.PasswordEncoder
import com.yehorsk.medicalplatformbackend.user.service.dto.request.ChangePasswordRequestDto
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class UserServiceChangePasswordTest {

    private val userId = UUID.randomUUID()
    private val encoder = PasswordEncoder()
    private val current = "the current password"

    private val user = UserEntity(
        id = userId, email = "jane@example.com", hashedPassword = encoder.encode(current)!!,
        firstName = "Jane", lastName = "Doe"
    )

    private val audit = mock(AuthEventService::class.java)
    private val sessions = mock(SessionService::class.java)
    private val resetService = mock(PasswordResetService::class.java)

    private val service = UserService(
        userProvider = mock(CurrentUserProvider::class.java).also { `when`(it.getCurrentUserId()).thenReturn(userId) },
        userRepository = mock(UserRepository::class.java).also { `when`(it.findUserEntityById(userId)).thenReturn(user) },
        passwordEncoder = encoder,
        sessionService = sessions,
        authEventService = audit,
        passwordPolicy = PasswordPolicy(emptySet()),
        passwordResetService = resetService,
        eventPublisher = mock(EventPublisher::class.java),
        termsService = mock(TermsService::class.java),
        userLanguageService = mock(UserLanguageService::class.java)
    )

    private fun change(currentPassword: String, newPassword: String) =
        service.changePassword(ChangePasswordRequestDto(currentPassword, newPassword, newPassword))

    @Test
    fun `wrong current password is a 400 and is audited`() {
        val e = assertFailsWith<WrongCurrentPasswordException> { change("not it at all", "a brand new passphrase") }
        assertEquals(400, e.httpStatus.value())
        verify(audit).record(userId, AuditLogAction.PASSWORD_CHANGED, AuditLogOutcome.FAILED, AuditFailureReason.WRONG_PASSWORD)
    }

    @Test
    fun `new password equal to the current one is rejected`() {
        val e = assertFailsWith<WeakPasswordException> { change(current, current) }
        assertEquals(PasswordPolicy.Rule.SAME_AS_CURRENT, e.rule)
    }

    @Test
    fun `weak new password is rejected and nothing is changed`() {
        assertFailsWith<WeakPasswordException> { change(current, "short") }
        verifyNoInteractions(sessions)
        verify(resetService, never()).clearResetState(userId, "jane@example.com")
    }

    @Test
    fun `successful change ends all sessions, clears any outstanding reset code and is audited`() {
        change(current, "a brand new passphrase")
        verify(sessions).endAll(userId, SessionEndReason.PASSWORD_CHANGED)
        verify(resetService).clearResetState(userId, "jane@example.com")
        verify(audit).record(userId, AuditLogAction.PASSWORD_CHANGED)
    }
}
