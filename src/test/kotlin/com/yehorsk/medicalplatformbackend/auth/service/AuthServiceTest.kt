package com.yehorsk.medicalplatformbackend.auth.service

import com.yehorsk.medicalplatformbackend.audit_logs.database.model.AuditFailureReason
import com.yehorsk.medicalplatformbackend.audit_logs.database.model.AuditLogAction
import com.yehorsk.medicalplatformbackend.audit_logs.database.model.AuditLogOutcome
import com.yehorsk.medicalplatformbackend.audit_logs.service.AuthEventService
import com.yehorsk.medicalplatformbackend.auth.TEST_JWT_SECRET
import com.yehorsk.medicalplatformbackend.auth.TEST_PASSWORD
import com.yehorsk.medicalplatformbackend.auth.callsTo
import com.yehorsk.medicalplatformbackend.auth.database.entity.RefreshTokenEntity
import com.yehorsk.medicalplatformbackend.auth.database.entity.UserEntity
import com.yehorsk.medicalplatformbackend.auth.database.entity.UserLang
import com.yehorsk.medicalplatformbackend.auth.database.entity.UserRole
import com.yehorsk.medicalplatformbackend.auth.database.repository.RefreshTokenRepository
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
import com.yehorsk.medicalplatformbackend.auth.sha256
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
import com.yehorsk.medicalplatformbackend.medical_card.database.entity.MedicalCardEntity
import com.yehorsk.medicalplatformbackend.medical_card.database.repository.MedicalCardRepository
import com.yehorsk.medicalplatformbackend.notification.service.PushNotificationService
import org.mockito.ArgumentMatchers.any
import org.mockito.Mockito.mock
import org.mockito.Mockito.verify
import org.mockito.Mockito.verifyNoInteractions
import org.mockito.Mockito.`when`
import java.time.Duration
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
    private val push = mock(PushNotificationService::class.java)
    private val refreshTokens = mock(RefreshTokenRepository::class.java)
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
        refreshTokenRepository = refreshTokens,
        userProvider = currentUser,
        emailVerificationService = verification,
        eventPublisher = events,
        pushNotificationService = push,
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
        role: String = "PATIENT", license: String? = null, password: String = TEST_PASSWORD, lang: UserLang? = null
    ) = RegisterRequestDto(
        email = "new@example.com", password = password, passwordConfirm = password, firstName = "Nina",
        lastName = "Novak", phone = "+421900123456", role = role, licenseNumber = license, termsAccepted = true,
        lang = lang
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
    fun `login returns working tokens and stores only the refresh token's hash`() {
        val user = existing(testUser())
        val before = Instant.now()
        val data = login().data

        assertTrue(jwt.validateAccessToken(data.accessToken))
        assertTrue(jwt.validateRefreshToken(data.refreshToken))
        assertEquals(user.id, jwt.getUserIdFromToken(data.accessToken))
        assertEquals(user.id, data.user.id)

        val stored = callsTo(refreshTokens, "save").single().single() as RefreshTokenEntity
        assertEquals(user.id, stored.userId)
        assertEquals(sha256(data.refreshToken), stored.hashedToken)
        assertTrue(stored.expiresAt >= before + Duration.ofDays(30))
        verify(audit).record(user.id!!, AuditLogAction.LOGIN)
    }

    @Test
    fun `approved doctor can sign in`() {
        existing(testUser(UserRole.DOCTOR))
        assertEquals(UserRole.DOCTOR, jwt.getUserRoleFromToken(login().data.accessToken))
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
        verifyNoInteractions(refreshTokens)
    }

    @Test
    fun `unverified email is denied, but only with the right password`() {
        val user = existing(testUser().also { it.hasVerifiedEmail = false })

        assertFailsWith<InvalidCredentialsException> { login(password = "wrong") }
        assertFailsWith<EmailNotVerifiedException> { login() }
        verify(audit).record(
            user.id!!, AuditLogAction.LOGIN, AuditLogOutcome.DENIED, AuditFailureReason.EMAIL_NOT_VERIFIED
        )
        verifyNoInteractions(refreshTokens)
    }

    @Test
    fun `unapproved doctor is denied`() {
        val user = existing(testUser(UserRole.DOCTOR, doctorApproved = false))

        assertFailsWith<DoctorNotApprovedException> { login() }
        verify(audit).record(
            user.id!!, AuditLogAction.LOGIN, AuditLogOutcome.DENIED, AuditFailureReason.DOCTOR_NOT_APPROVED
        )
        verifyNoInteractions(refreshTokens)
    }

    // --- refresh ---

    private fun storedRefreshToken(user: UserEntity): String {
        val token = signedToken(user.id!!, "refresh")
        `when`(refreshTokens.findByUserIdAndHashedToken(user.id!!, sha256(token))).thenReturn(
            RefreshTokenEntity(userId = user.id!!, expiresAt = Instant.now().plusSeconds(60), hashedToken = sha256(token))
        )
        return token
    }

    @Test
    fun `refresh replaces the used token with a new one`() {
        val user = existing(testUser())
        val old = storedRefreshToken(user)
        val data = service.refresh(old).data

        assertNotEquals(old, data.refreshToken)
        assertTrue(jwt.validateAccessToken(data.accessToken))
        verify(refreshTokens).deleteByUserIdAndHashedToken(user.id!!, sha256(old))
        val stored = callsTo(refreshTokens, "save").single().single() as RefreshTokenEntity
        assertEquals(sha256(data.refreshToken), stored.hashedToken)
    }

    @Test
    fun `approved doctor can refresh`() {
        val user = existing(testUser(UserRole.DOCTOR))
        val data = service.refresh(storedRefreshToken(user)).data
        assertEquals(UserRole.DOCTOR, jwt.getUserRoleFromToken(data.accessToken))
    }

    @Test
    fun `doctor whose approval was withdrawn can't refresh`() {
        val user = existing(testUser(UserRole.DOCTOR, doctorApproved = false))
        val token = storedRefreshToken(user)

        assertFailsWith<DoctorNotApprovedException> { service.refresh(token) }
        verify(audit).record(
            user.id!!, AuditLogAction.SESSION_REFRESH, AuditLogOutcome.DENIED, AuditFailureReason.DOCTOR_NOT_APPROVED
        )
        assertEquals(emptyList(), callsTo(refreshTokens, "save"))
    }

    @Test
    fun `access, expired and malformed tokens can't be used to refresh`() {
        val user = existing(testUser())
        listOf(
            jwt.generateAccessToken(user.id!!, user.role),
            signedToken(user.id!!, "refresh", expiresAt = Instant.now().minusSeconds(60)),
            "not-a-token"
        ).forEach { assertFailsWith<InvalidTokenException> { service.refresh(it) } }
        verifyNoInteractions(refreshTokens)
    }

    @Test
    fun `refresh for a deleted user is rejected`() {
        val id = UUID.randomUUID()
        `when`(users.findById(id)).thenReturn(Optional.empty())
        assertFailsWith<UserDoesNotExistException> { service.refresh(signedToken(id, "refresh")) }
        verifyNoInteractions(refreshTokens)
    }

    // --- logout ---

    @Test
    fun `logout ends all sessions, unregisters devices and is audited`() {
        val id = UUID.randomUUID()
        `when`(currentUser.getCurrentUserId()).thenReturn(id)
        service.logout()

        verify(refreshTokens).deleteByUserId(id)
        verify(push).unregisterAllDevices(id)
        verify(audit).record(id, AuditLogAction.LOGOUT)
    }

    @Test
    fun `logout without a signed-in user changes nothing`() {
        `when`(currentUser.getCurrentUserId()).thenThrow(UserNotAuthenticatedException())
        assertFailsWith<UserNotAuthenticatedException> { service.logout() }
        verifyNoInteractions(refreshTokens, push, audit)
    }
}
