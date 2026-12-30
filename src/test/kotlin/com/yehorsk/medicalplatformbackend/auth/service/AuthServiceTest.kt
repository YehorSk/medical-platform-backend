package com.yehorsk.medicalplatformbackend.auth.service

import com.yehorsk.medicalplatformbackend.audit_logs.database.model.AuditFailureReason
import com.yehorsk.medicalplatformbackend.audit_logs.database.model.AuditLogAction
import com.yehorsk.medicalplatformbackend.audit_logs.database.model.AuditLogOutcome
import com.yehorsk.medicalplatformbackend.audit_logs.service.AuthEventService
import com.yehorsk.medicalplatformbackend.auth.TEST_JWT_SECRET
import com.yehorsk.medicalplatformbackend.auth.TEST_PASSWORD
import com.yehorsk.medicalplatformbackend.auth.callsTo
import com.yehorsk.medicalplatformbackend.auth.database.entity.UserEntity
import com.yehorsk.medicalplatformbackend.auth.database.entity.UserLang
import com.yehorsk.medicalplatformbackend.auth.database.entity.UserRole
import com.yehorsk.medicalplatformbackend.auth.database.repository.UserRepository
import com.yehorsk.medicalplatformbackend.auth.exceptions.types.EmailNotVerifiedException
import com.yehorsk.medicalplatformbackend.auth.exceptions.types.InvalidCredentialsException
import com.yehorsk.medicalplatformbackend.auth.exceptions.types.InvalidTokenException
import com.yehorsk.medicalplatformbackend.auth.exceptions.types.UserAlreadyExistException
import com.yehorsk.medicalplatformbackend.auth.exceptions.types.UserDoesNotExistException
import com.yehorsk.medicalplatformbackend.auth.exceptions.types.UserNotAuthenticatedException
import com.yehorsk.medicalplatformbackend.auth.exceptions.types.WeakPasswordException
import com.yehorsk.medicalplatformbackend.auth.service.dto.request.LoginRequestDto
import com.yehorsk.medicalplatformbackend.auth.service.dto.request.RegisterRequestDto
import com.yehorsk.medicalplatformbackend.auth.signedToken
import com.yehorsk.medicalplatformbackend.auth.testUser
import com.yehorsk.medicalplatformbackend.common.domain.events.user.UserEvent
import com.yehorsk.medicalplatformbackend.common.infra.EventPublisher
import com.yehorsk.medicalplatformbackend.common.security.CurrentUserProvider
import com.yehorsk.medicalplatformbackend.common.util.JwtService
import com.yehorsk.medicalplatformbackend.common.util.PasswordEncoder
import com.yehorsk.medicalplatformbackend.doctor.database.repository.DoctorRepository
import com.yehorsk.medicalplatformbackend.doctor.exceptions.types.DoctorAlreadyExistException
import com.yehorsk.medicalplatformbackend.doctor.exceptions.types.DoctorNotApprovedException
import com.yehorsk.medicalplatformbackend.medical_card.database.entity.Gender
import com.yehorsk.medicalplatformbackend.medical_card.database.entity.MedicalCardEntity
import com.yehorsk.medicalplatformbackend.medical_card.database.repository.MedicalCardRepository
import org.mockito.ArgumentMatchers.any
import org.mockito.Mockito.mock
import org.mockito.Mockito.verify
import org.mockito.Mockito.verifyNoInteractions
import org.mockito.Mockito.`when`
import java.time.Instant
import java.util.Optional
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class AuthServiceTest {

    private val newUserId = UUID.randomUUID()
    private val encoder = PasswordEncoder()
    private val jwt = JwtService(TEST_JWT_SECRET, 15)
    private val audit = mock(AuthEventService::class.java)
    private val events = mock(EventPublisher::class.java)
    private val sessions = mock(SessionService::class.java)
    private val doctors = mock(DoctorRepository::class.java)
    private val cards = mock(MedicalCardRepository::class.java)
    private val currentUser = mock(CurrentUserProvider::class.java)
    private val verification = mock(EmailVerificationService::class.java)
    private val users = mock(UserRepository::class.java).also {
        `when`(it.save(any(UserEntity::class.java))).thenAnswer { call ->
            call.getArgument<UserEntity>(0).also { user -> user.id = user.id ?: newUserId }
        }
    }

    private val service = AuthService(
        jwtService = jwt,
        userRepository = users,
        doctorRepository = doctors,
        medicalCardRepository = cards,
        passwordEncoder = encoder,
        sessionService = sessions,
        userProvider = currentUser,
        emailVerificationService = verification,
        eventPublisher = events,
        authEventService = audit,
        passwordPolicy = PasswordPolicy(emptySet()),
        termsService = TermsService(users, audit, "1.0"),
        userLanguageService = UserLanguageService(users, audit)
    )

    private fun existing(user: UserEntity) = user.also {
        `when`(users.findByEmail(it.email)).thenReturn(it)
        `when`(users.findById(it.id!!)).thenReturn(Optional.of(it))
    }

    // --- register ---

    private fun request(
        role: String = "PATIENT", license: String? = null, password: String = TEST_PASSWORD, lang: UserLang? = null,
        gender: Gender? = Gender.FEMALE
    ) = RegisterRequestDto(
        email = "new@example.com", password = password, passwordConfirm = password, firstName = "Nina",
        lastName = "Novak", phone = "+421900123456", role = role, licenseNumber = license, termsAccepted = true,
        lang = lang, gender = gender
    )

    private fun register(request: RegisterRequestDto = request(), acceptLanguage: String? = null): UserEntity {
        `when`(verification.generateVerificationToken(request.email)).thenReturn("verify-me" to testUser())
        service.register(request, acceptLanguage)
        return callsTo(users, "save").last().single() as UserEntity
    }

    private fun assertNothingRegistered() {
        assertEquals(emptyList(), callsTo(users, "save"))
        verifyNoInteractions(cards, events, audit)
    }

    @Test
    fun `patient is registered with a hashed password, phone and medical card`() {
        val user = register()

        assertEquals(UserRole.PATIENT, user.role)
        assertEquals("+421900123456", user.phone)
        assertNull(user.doctor)
        assertFalse(user.hasVerifiedEmail)
        assertNotEquals(TEST_PASSWORD, user.hashedPassword)
        assertTrue(encoder.matches(TEST_PASSWORD, user.hashedPassword))
        assertSame(user, (callsTo(cards, "save").single().single() as MedicalCardEntity).patient)
        verify(audit).recordAfterCommit(newUserId, AuditLogAction.REGISTERED, "role=PATIENT")
    }

    @Test
    fun `gender is saved on the patient's card but ignored for a doctor`() {
        fun savedGender() = (callsTo(cards, "save").last().single() as MedicalCardEntity).gender

        listOf(Gender.MALE, Gender.FEMALE).forEach {
            register(request(gender = it))
            assertEquals(it, savedGender())
        }
        register(request(role = "doctor", license = "L-9", gender = Gender.MALE))
        assertEquals(Gender.UNKNOWN, savedGender())
    }

    @Test
    fun `verification email is requested only after commit`() {
        register(request(lang = UserLang.SK))

        assertEquals(emptyList(), callsTo(events, "publish"))
        val event = callsTo(events, "publishAfterCommit").single().single() as UserEvent.Created
        assertEquals(newUserId, event.userId)
        assertEquals("new@example.com", event.email)
        assertEquals("verify-me", event.verificationToken)
        assertEquals(UserLang.SK, event.lang)
    }

    @Test
    fun `doctor is registered unapproved with the licence number`() {
        val user = register(request(role = "doctor", license = "L-9"))

        assertEquals(UserRole.DOCTOR, user.role)
        assertEquals("L-9", user.doctor?.licenseNumber)
        assertEquals(false, user.doctor?.approved)
        assertSame(user, user.doctor?.user)
    }

    @Test
    fun `language comes from the request, then the header, then English`() {
        assertEquals(UserLang.UA, register(request(lang = UserLang.UA), "sk").lang)
        assertEquals(UserLang.SK, register(request(), "sk-SK").lang)
        assertEquals(UserLang.EN, register(request(), "de").lang)
        assertEquals(UserLang.EN, register(request(), null).lang)
    }

    @Test
    fun `taken email is rejected`() {
        `when`(users.findByEmail("new@example.com")).thenReturn(testUser())
        assertFailsWith<UserAlreadyExistException> { service.register(request()) }
        assertNothingRegistered()
    }

    @Test
    fun `taken licence number is rejected`() {
        `when`(doctors.existsByLicenseNumber("L-9")).thenReturn(true)
        assertFailsWith<DoctorAlreadyExistException> { service.register(request("DOCTOR", "L-9")) }
        assertNothingRegistered()
    }

    @Test
    fun `doctor without a licence number is rejected`() {
        listOf(null, "", "  ").forEach {
            assertFailsWith<InvalidCredentialsException> { service.register(request("DOCTOR", it)) }
        }
        assertNothingRegistered()
    }

    @Test
    fun `weak password is rejected`() {
        assertFailsWith<WeakPasswordException> { service.register(request(password = "short")) }
        assertFailsWith<WeakPasswordException> { service.register(request(password = "nina-novak-password")) }
        assertNothingRegistered()
    }

    // --- login ---

    private fun login(password: String = TEST_PASSWORD, email: String = "jane@example.com") =
        service.login(LoginRequestDto(email, password))

    @Test
    fun `login starts a session for the device and is audited`() {
        val user = existing(testUser(UserRole.DOCTOR))
        val device = UUID.randomUUID()
        `when`(sessions.start(user, device, "Pixel 8")).thenReturn(SessionTokens("a", "r"))

        val data = service.login(LoginRequestDto(user.email, TEST_PASSWORD, deviceId = device, deviceName = "Pixel 8")).data
        assertEquals("a" to "r", data.accessToken to data.refreshToken)
        assertEquals(user.id, data.user.id)
        verify(audit).record(user.id!!, AuditLogAction.LOGIN)
    }

    @Test
    fun `unknown email and wrong password fail the same way`() {
        val user = existing(testUser())
        val wrongPassword = assertFailsWith<InvalidCredentialsException> { login(password = "wrong") }
        val unknownEmail = assertFailsWith<InvalidCredentialsException> { login(email = "nobody@example.com") }

        assertEquals(wrongPassword.errorCode, unknownEmail.errorCode)
        assertEquals(wrongPassword.message, unknownEmail.message)
        verify(audit).record(
            user.id!!, AuditLogAction.LOGIN, AuditLogOutcome.FAILED, AuditFailureReason.WRONG_PASSWORD
        )
        verifyNoInteractions(sessions)
    }

    @Test
    fun `unverified email is denied, but only with the right password`() {
        val user = existing(testUser().also { it.hasVerifiedEmail = false })

        assertFailsWith<InvalidCredentialsException> { login(password = "wrong") }
        assertFailsWith<EmailNotVerifiedException> { login() }
        verify(audit).record(
            user.id!!, AuditLogAction.LOGIN, AuditLogOutcome.DENIED, AuditFailureReason.EMAIL_NOT_VERIFIED
        )
        verifyNoInteractions(sessions)
    }

    @Test
    fun `unapproved doctor is denied`() {
        val user = existing(testUser(UserRole.DOCTOR, doctorApproved = false))

        assertFailsWith<DoctorNotApprovedException> { login() }
        verify(audit).record(
            user.id!!, AuditLogAction.LOGIN, AuditLogOutcome.DENIED, AuditFailureReason.DOCTOR_NOT_APPROVED
        )
        verifyNoInteractions(sessions)
    }

    // --- refresh ---

    @Test
    fun `refresh returns the renewed session's tokens`() {
        val user = existing(testUser(UserRole.DOCTOR))
        val token = signedToken(user.id!!, "refresh")
        `when`(sessions.refresh(user, token)).thenReturn(SessionTokens("a", "r"))

        val data = service.refresh(token).data
        assertEquals("a" to "r", data.accessToken to data.refreshToken)
    }

    @Test
    fun `refresh is refused when the session can't be renewed`() {
        val user = existing(testUser())
        assertFailsWith<InvalidTokenException> { service.refresh(signedToken(user.id!!, "refresh")) }
    }

    @Test
    fun `doctor whose approval was withdrawn can't refresh`() {
        val user = existing(testUser(UserRole.DOCTOR, doctorApproved = false))

        assertFailsWith<DoctorNotApprovedException> { service.refresh(signedToken(user.id!!, "refresh")) }
        verify(audit).record(
            user.id!!, AuditLogAction.SESSION_REFRESH, AuditLogOutcome.DENIED, AuditFailureReason.DOCTOR_NOT_APPROVED
        )
        verifyNoInteractions(sessions)
    }

    @Test
    fun `access, expired, malformed and session-less tokens can't be used to refresh`() {
        val user = existing(testUser())
        listOf(
            signedToken(user.id!!, "access"),
            signedToken(user.id!!, "refresh", expiresAt = Instant.now().minusSeconds(60)),
            signedToken(user.id!!, "refresh", sessionId = null),
            "not-a-token"
        ).forEach { assertFailsWith<InvalidTokenException> { service.refresh(it) } }
        verifyNoInteractions(sessions)
    }

    @Test
    fun `refresh for a deleted user is rejected`() {
        val id = UUID.randomUUID()
        `when`(users.findById(id)).thenReturn(Optional.empty())
        assertFailsWith<UserDoesNotExistException> { service.refresh(signedToken(id, "refresh")) }
        verifyNoInteractions(sessions)
    }

    // --- logout ---

    @Test
    fun `logout ends the current session and is audited`() {
        val (id, sessionId) = UUID.randomUUID() to UUID.randomUUID()
        `when`(currentUser.getCurrentUserId()).thenReturn(id)
        `when`(currentUser.getCurrentSessionId()).thenReturn(sessionId)
        service.logout()

        verify(sessions).logout(sessionId, id)
        verify(audit).record(id, AuditLogAction.LOGOUT)
    }

    @Test
    fun `logout without a signed-in user changes nothing`() {
        `when`(currentUser.getCurrentUserId()).thenThrow(UserNotAuthenticatedException())
        assertFailsWith<UserNotAuthenticatedException> { service.logout() }
        verifyNoInteractions(sessions, audit)
    }
}
