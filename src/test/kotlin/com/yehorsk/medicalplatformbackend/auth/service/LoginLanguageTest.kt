package com.yehorsk.medicalplatformbackend.auth.service

import com.yehorsk.medicalplatformbackend.audit_logs.database.model.AuditLogAction
import com.yehorsk.medicalplatformbackend.audit_logs.service.AuthEventService
import com.yehorsk.medicalplatformbackend.auth.database.entity.UserEntity
import com.yehorsk.medicalplatformbackend.auth.database.entity.UserLang
import com.yehorsk.medicalplatformbackend.auth.database.entity.UserRole
import com.yehorsk.medicalplatformbackend.auth.database.repository.RefreshTokenRepository
import com.yehorsk.medicalplatformbackend.auth.database.repository.UserRepository
import com.yehorsk.medicalplatformbackend.auth.exceptions.types.EmailNotVerifiedException
import com.yehorsk.medicalplatformbackend.auth.exceptions.types.InvalidCredentialsException
import com.yehorsk.medicalplatformbackend.auth.service.dto.request.LoginRequestDto
import com.yehorsk.medicalplatformbackend.common.infra.EventPublisher
import com.yehorsk.medicalplatformbackend.common.security.CurrentUserProvider
import com.yehorsk.medicalplatformbackend.common.util.JwtService
import com.yehorsk.medicalplatformbackend.common.util.PasswordEncoder
import com.yehorsk.medicalplatformbackend.doctor.database.repository.DoctorRepository
import com.yehorsk.medicalplatformbackend.doctor.exceptions.types.DoctorNotApprovedException
import com.yehorsk.medicalplatformbackend.medical_card.database.repository.MedicalCardRepository
import com.yehorsk.medicalplatformbackend.notification.service.PushNotificationService
import org.junit.jupiter.api.Test
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class LoginLanguageTest {

    private val encoder = PasswordEncoder()
    private val user = UserEntity(
        id = UUID.randomUUID(), email = "jane@example.com", hashedPassword = encoder.encode("right")!!,
        firstName = "Jane", lastName = "Doe", hasVerifiedEmail = true
    )
    private val audit = mock(AuthEventService::class.java)
    private val users = mock(UserRepository::class.java).also { `when`(it.findByEmail(user.email)).thenReturn(user) }

    private val service = AuthService(
        jwtService = JwtService("dGVzdC1vbmx5LXNlY3JldC10ZXN0LW9ubHktc2VjcmV0LTEyMzQ1Ng==", 15),
        userRepository = users,
        doctorRepository = mock(DoctorRepository::class.java),
        medicalCardRepository = mock(MedicalCardRepository::class.java),
        passwordEncoder = encoder,
        refreshTokenRepository = mock(RefreshTokenRepository::class.java),
        userProvider = mock(CurrentUserProvider::class.java),
        emailVerificationService = mock(EmailVerificationService::class.java),
        eventPublisher = mock(EventPublisher::class.java),
        pushNotificationService = mock(PushNotificationService::class.java),
        authEventService = audit,
        passwordPolicy = PasswordPolicy(emptySet()),
        termsService = mock(TermsService::class.java),
        userLanguageService = UserLanguageService(users, audit)
    )

    private fun login(password: String = "right", lang: UserLang? = UserLang.SK) =
        service.login(LoginRequestDto(user.email, password, lang))

    private fun assertLanguageUntouched() {
        assertEquals(UserLang.EN, user.lang)
        verify(users, never()).save(user)
        verify(audit, never()).record(user.id!!, AuditLogAction.PROFILE_UPDATED, detail = "changedFields=lang")
    }

    @Test
    fun `language picked at login is saved, returned and audited`() {
        assertEquals(UserLang.SK, login().data.user.lang)
        verify(users).save(user)
        verify(audit).record(user.id!!, AuditLogAction.PROFILE_UPDATED, detail = "changedFields=lang")
    }

    @Test
    fun `login without a language keeps the saved one`() {
        assertEquals(UserLang.EN, login(lang = null).data.user.lang)
        assertLanguageUntouched()
    }

    @Test
    fun `a wrong password does not change the language`() {
        assertFailsWith<InvalidCredentialsException> { login(password = "wrong") }
        assertLanguageUntouched()
    }

    @Test
    fun `an unverified email does not change the language`() {
        user.hasVerifiedEmail = false
        assertFailsWith<EmailNotVerifiedException> { login() }
        assertLanguageUntouched()
    }

    @Test
    fun `an unapproved doctor does not change the language`() {
        user.role = UserRole.DOCTOR
        assertFailsWith<DoctorNotApprovedException> { login() }
        assertLanguageUntouched()
    }
}
