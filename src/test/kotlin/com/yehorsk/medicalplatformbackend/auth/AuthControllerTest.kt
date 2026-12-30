package com.yehorsk.medicalplatformbackend.auth

import com.yehorsk.medicalplatformbackend.audit_logs.service.AuthEventService
import com.yehorsk.medicalplatformbackend.auth.database.entity.UserEntity
import com.yehorsk.medicalplatformbackend.auth.database.entity.UserRole
import com.yehorsk.medicalplatformbackend.auth.database.entity.UserSessionEntity
import com.yehorsk.medicalplatformbackend.auth.database.repository.UserRepository
import com.yehorsk.medicalplatformbackend.auth.database.repository.UserSessionRepository
import com.yehorsk.medicalplatformbackend.auth.exceptions.AuthExceptionHandler
import com.yehorsk.medicalplatformbackend.auth.service.AuthService
import com.yehorsk.medicalplatformbackend.auth.service.EmailVerificationService
import com.yehorsk.medicalplatformbackend.auth.service.PasswordPolicy
import com.yehorsk.medicalplatformbackend.auth.service.PasswordResetService
import com.yehorsk.medicalplatformbackend.auth.service.SessionService
import com.yehorsk.medicalplatformbackend.auth.service.TermsService
import com.yehorsk.medicalplatformbackend.auth.service.UserLanguageService
import com.yehorsk.medicalplatformbackend.common.api.config.EmailRateLimiter
import com.yehorsk.medicalplatformbackend.common.api.config.IpRateLimitInterceptor
import com.yehorsk.medicalplatformbackend.common.api.config.IpRateLimiter
import com.yehorsk.medicalplatformbackend.common.api.config.IpResolver
import com.yehorsk.medicalplatformbackend.common.api.config.TermsAcceptanceInterceptor
import com.yehorsk.medicalplatformbackend.common.api.config.WebMvcConfig
import com.yehorsk.medicalplatformbackend.common.domain.events.user.UserEvent
import com.yehorsk.medicalplatformbackend.common.exceptions.GlobalExceptionHandler
import com.yehorsk.medicalplatformbackend.common.exceptions.types.RateLimitException
import com.yehorsk.medicalplatformbackend.common.infra.EventPublisher
import com.yehorsk.medicalplatformbackend.common.security.CurrentUserProvider
import com.yehorsk.medicalplatformbackend.common.security.JwtAuthFilter
import com.yehorsk.medicalplatformbackend.common.security.SecurityConfig
import com.yehorsk.medicalplatformbackend.common.service.MailService
import com.yehorsk.medicalplatformbackend.common.util.JwtService
import com.yehorsk.medicalplatformbackend.common.util.PasswordEncoder
import com.yehorsk.medicalplatformbackend.doctor.database.entity.DoctorEntity
import com.yehorsk.medicalplatformbackend.doctor.database.repository.DoctorRepository
import com.yehorsk.medicalplatformbackend.medical_card.database.repository.MedicalCardRepository
import com.yehorsk.medicalplatformbackend.notification.service.PushNotificationService
import org.junit.jupiter.api.BeforeEach
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyString
import org.mockito.Mockito.mock
import org.mockito.Mockito.verifyNoInteractions
import org.mockito.Mockito.`when`
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.context.annotation.Import
import org.springframework.data.redis.core.StringRedisTemplate
import org.springframework.http.MediaType
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity
import org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity
import org.springframework.test.context.TestPropertySource
import org.springframework.test.context.bean.override.mockito.MockitoBean
import org.springframework.test.context.junit.jupiter.web.SpringJUnitWebConfig
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.ResultActions
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.springframework.test.web.servlet.setup.DefaultMockMvcBuilder
import org.springframework.test.web.servlet.setup.MockMvcBuilders
import org.springframework.web.context.WebApplicationContext
import org.springframework.web.servlet.config.annotation.EnableWebMvc
import tools.jackson.databind.json.JsonMapper
import java.time.Instant
import java.util.Optional
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** All /api/auth endpoints with the real security rules and services; only storage, messaging and rate limits are fake. */
@SpringJUnitWebConfig(AuthControllerTest.Config::class)
@TestPropertySource(
    properties = [
        "jwt.secret=$TEST_JWT_SECRET",
        "jwt.expiration-minutes=15",
        "medical-platform.rate-limit.ip.apply-limit=true",
        "medical-platform.terms.version=1.0",
    ]
)
class AuthControllerTest {

    /** Runs the limited action, or refuses it when its key is in [blocked]. */
    class Limits {
        val blocked = mutableSetOf<String>()

        fun <T> run(key: String, action: () -> T): T {
            if (key in blocked) throw RateLimitException(resetsInSeconds = 61)
            return action()
        }
    }

    @Configuration
    @EnableWebMvc
    @EnableWebSecurity
    @Import(
        SecurityConfig::class, JwtAuthFilter::class, JwtService::class, CurrentUserProvider::class,
        WebMvcConfig::class, TermsAcceptanceInterceptor::class, IpRateLimitInterceptor::class,
        GlobalExceptionHandler::class, AuthExceptionHandler::class, AuthController::class,
        AuthService::class, SessionService::class, EmailVerificationService::class, PasswordResetService::class,
        TermsService::class, UserLanguageService::class, PasswordEncoder::class,
    )
    class Config {
        @Bean
        fun jsonMapper(): JsonMapper = JsonMapper.builder().findAndAddModules().build()

        @Bean
        fun passwordPolicy() = PasswordPolicy(emptySet())

        @Bean
        fun fakeRedis() = FakeRedis()

        @Bean
        fun redisTemplate(redis: FakeRedis): StringRedisTemplate = redis.template

        @Bean
        fun fakeSessions() = FakeSessions()

        @Bean
        fun sessionRepository(sessions: FakeSessions): UserSessionRepository = sessions.repository

        @Bean
        fun limits() = Limits()

        @Bean
        fun emailRateLimiter(limits: Limits): EmailRateLimiter = mock(EmailRateLimiter::class.java) { call ->
            limits.run("email:${call.getArgument<String>(1)}", call.getArgument<() -> Any?>(2))
            null
        }

        @Bean
        fun ipRateLimiter(limits: Limits): IpRateLimiter = mock(IpRateLimiter::class.java) { call ->
            limits.run("ip:${call.getArgument<String>(1)}", call.getArgument<() -> Any?>(4))
        }

        @Bean
        fun ipResolver(): IpResolver = mock(IpResolver::class.java) { "10.0.0.1" }
    }

    @MockitoBean lateinit var users: UserRepository
    @MockitoBean lateinit var doctors: DoctorRepository
    @MockitoBean lateinit var cards: MedicalCardRepository
    @MockitoBean lateinit var events: EventPublisher
    @MockitoBean lateinit var push: PushNotificationService
    @MockitoBean lateinit var audit: AuthEventService
    @MockitoBean lateinit var mail: MailService

    @Autowired lateinit var context: WebApplicationContext
    @Autowired lateinit var encoder: PasswordEncoder
    @Autowired lateinit var redis: FakeRedis
    @Autowired lateinit var limits: Limits
    @Autowired lateinit var sessions: FakeSessions

    private lateinit var mvc: MockMvc
    private val accounts = mutableMapOf<String, UserEntity>()
    private val user = testUser()
    private val email = user.email
    private val unknown = "nobody@example.com"
    private val newPassword = "a brand new passphrase"

    @BeforeEach
    fun setUp() {
        redis.clear()
        sessions.rows.clear()
        limits.blocked.clear()
        mvc = MockMvcBuilders.webAppContextSetup(context).apply<DefaultMockMvcBuilder>(springSecurity()).build()
        accounts[email] = user
        `when`(users.findByEmail(anyString())).thenAnswer { accounts[it.getArgument<String>(0)] }
        `when`(users.findById(user.id!!)).thenReturn(Optional.of(user))
        `when`(users.findUserEntityById(user.id!!)).thenReturn(user)
        `when`(users.save(any(UserEntity::class.java))).thenAnswer { call ->
            call.getArgument<UserEntity>(0).also {
                it.id = it.id ?: UUID.randomUUID()
                accounts[it.email] = it
            }
        }
    }

    private fun send(endpoint: String, vararg fields: Pair<String, Any?>): ResultActions = mvc.perform(
        post("/api/auth/$endpoint").contentType(MediaType.APPLICATION_JSON)
            .content(JsonMapper.builder().build().writeValueAsString(mapOf(*fields)))
    )

    private fun ResultActions.failsWith(status: Int, errorCode: String) =
        andExpect(status().`is`(status)).andExpect(jsonPath("$.errorCode").value(errorCode))

    private fun ResultActions.invalidFields(): Set<String> {
        failsWith(422, "VALIDATION_ERROR")
        return JsonMapper.builder().build().readTree(body()).get("errors").values().map { it.get("field").asString() }.toSet()
    }

    private fun ResultActions.body(): String = andReturn().response.contentAsString

    private fun register(vararg changes: Pair<String, Any?>) = send(
        "register",
        *(mapOf<String, Any?>(
            "email" to "new@example.com", "password" to TEST_PASSWORD, "passwordConfirm" to TEST_PASSWORD,
            "firstName" to "Nina", "lastName" to "Novak", "phone" to "+421900123456", "role" to "PATIENT",
            "gender" to "FEMALE", "termsAccepted" to true
        ) + changes).toList().toTypedArray()
    )

    private fun login(password: String = TEST_PASSWORD, email: String = this.email) =
        send("login", "email" to email, "password" to password)

    /** Signs in and returns the access and refresh token. */
    private fun signIn(password: String = TEST_PASSWORD, deviceId: UUID? = null): Pair<String, String> {
        val data = JsonMapper.builder().build().readTree(
            send("login", "email" to email, "password" to password, "deviceId" to deviceId)
                .andExpect(status().isOk).body()
        ).get("data")
        return data.get("accessToken").asString() to data.get("refreshToken").asString()
    }

    private fun refresh(token: String) = send("refresh", "refreshToken" to token)

    private fun logout(token: String) =
        mvc.perform(post("/api/auth/logout").header("Authorization", "Bearer $token"))

    private fun requestedResetCode(): String {
        send("forgot-password", "email" to email).andExpect(status().isOk)
        return (callsTo(events, "publish").last().single() as UserEvent.RequestResetPassword).passwordResetToken
    }

    // --- register, verify, resend ---

    @Test
    fun `new user registers, verifies the email and signs in`() {
        register().andExpect(status().isOk)
        login(email = "new@example.com").failsWith(403, "EMAIL_NOT_VERIFIED")

        val created = callsTo(events, "publishAfterCommit").single().single() as UserEvent.Created
        `when`(users.findUserEntityById(created.userId)).thenReturn(accounts["new@example.com"])
        send("verify", "token" to created.verificationToken).andExpect(status().isOk)
        login(email = "new@example.com").andExpect(status().isOk)
            .andExpect(jsonPath("$.data.user.phone").value("+421900123456"))
    }

    @Test
    fun `gender is required for patients in any letter case but not for doctors`() {
        assertEquals(setOf("gender"), register("role" to "patient", "gender" to null).invalidFields())
        register("gender" to "MALE").andExpect(status().isOk)
        register("email" to "doctor@example.com", "role" to "DOCTOR", "licenseNumber" to "L-1", "gender" to null)
            .andExpect(status().isOk)
    }

    @Test
    fun `invalid registrations are rejected before reaching the service`() {
        mapOf(
            ("email" to "nope") to "email",
            ("password" to "x".repeat(65)) to "password",
            ("passwordConfirm" to "different") to "passwordConfirm",
            ("firstName" to " ") to "firstName",
            ("lastName" to "") to "lastName",
            ("phone" to "") to "phone",
            ("role" to "ADMIN") to "role",
            ("gender" to null) to "gender",
            ("gender" to "UNKNOWN") to "gender",
            ("termsAccepted" to false) to "termsAccepted",
        ).forEach { (change, field) ->
            assertTrue(field in register(change).invalidFields(), field)
        }
        verifyNoInteractions(users)
    }

    @Test
    fun `registration conflicts and weak passwords have their own error codes`() {
        `when`(doctors.existsByLicenseNumber("L-1")).thenReturn(true)
        register("email" to email).failsWith(409, "USER_EXISTS")
        register("role" to "DOCTOR", "licenseNumber" to "L-1").failsWith(409, "DOCTOR_EXISTS")
        register("password" to "short", "passwordConfirm" to "short").failsWith(400, "WEAK_PASSWORD")
            .andExpect(jsonPath("$.reason").value("TOO_SHORT"))
    }

    @Test
    fun `resend answers the same for unverified, verified and unknown emails`() {
        val verified = send("resend", "email" to email).andExpect(status().isOk).body()
        val missing = send("resend", "email" to unknown).andExpect(status().isOk).body()
        verifyNoInteractions(events)

        user.hasVerifiedEmail = false
        val unverified = send("resend", "email" to email).andExpect(status().isOk).body()
        assertEquals(1, callsTo(events, "publish").size)
        assertEquals(setOf(unverified), setOf(verified, missing))
    }

    @Test
    fun `unknown verification token is a 401`() {
        send("verify", "token" to "unknown").failsWith(401, "INVALID_TOKEN")
    }

    // --- login, refresh, logout ---

    @Test
    fun `login returns the user and tokens, but not the password hash`() {
        val body = login().andExpect(status().isOk)
            .andExpect(jsonPath("$.data.user.email").value(email))
            .andExpect(jsonPath("$.data.accessToken").isNotEmpty)
            .andExpect(jsonPath("$.data.refreshToken").isNotEmpty)
            .body()
        assertFalse(user.hashedPassword in body)
    }

    @Test
    fun `wrong password and unknown email get the same 401`() {
        login(password = "wrong").failsWith(401, "INVALID_CREDENTIALS")
        login(email = unknown).failsWith(401, "INVALID_CREDENTIALS")
    }

    @Test
    fun `unapproved doctor can neither sign in nor refresh`() {
        val (_, refreshToken) = signIn()
        user.role = UserRole.DOCTOR
        user.doctor = DoctorEntity(licenseNumber = "L-1", user = user)
        login().failsWith(403, "DOCTOR_NOT_APPROVED")
        refresh(refreshToken).failsWith(403, "DOCTOR_NOT_APPROVED")
    }

    @Test
    fun `refresh accepts the current refresh token only`() {
        val (access, first) = signIn()
        refresh(first).andExpect(status().isOk).andExpect(jsonPath("$.data.accessToken").isNotEmpty)
        listOf(first, access, "garbage", signedToken(user.id!!, "refresh", sessionId = null)).forEach {
            refresh(it).failsWith(401, "INVALID_TOKEN")
        }
    }

    private fun ResultActions.sessionIds(): List<String> = andExpect(status().isOk).let {
        JsonMapper.builder().build().readTree(it.body()).get("data").values().map { s -> s.get("id").asString() }
    }

    private fun withToken(request: MockHttpServletRequestBuilder, token: String) =
        mvc.perform(request.header("Authorization", "Bearer $token"))

    @Test
    fun `a user sees their sessions and ends one of them`() {
        val device = UUID.randomUUID()
        send("login", "email" to email, "password" to TEST_PASSWORD, "deviceId" to device, "deviceName" to "Pixel 8")
            .andExpect(status().isOk)
        val phone = sessions.active.single()
        val (access, _) = signIn()

        val list = withToken(get("/api/auth/sessions"), access)
            .andExpect(jsonPath("$.data[?(@.current == true)].id").value(sessions.active.last().id.toString()))
            .andExpect(jsonPath("$.data[?(@.deviceName == 'Pixel 8')].id").value(phone.id.toString()))
        assertEquals(sessions.active.map { it.id.toString() }.toSet(), list.sessionIds().toSet())
        listOf(phone.refreshTokenHash, device.toString()).forEach { assertFalse(it in list.body()) }

        withToken(delete("/api/auth/sessions/${phone.id}"), access).andExpect(status().isOk)
        assertEquals(1, withToken(get("/api/auth/sessions"), access).sessionIds().size)
        withToken(delete("/api/auth/sessions/${phone.id}"), access).failsWith(404, "SESSION_NOT_FOUND")
    }

    @Test
    fun `ending the other sessions refuses their tokens at once`() {
        val (oldAccess, oldRefresh) = signIn(deviceId = UUID.randomUUID())
        val (access, _) = signIn(deviceId = UUID.randomUUID())

        withToken(delete("/api/auth/sessions"), access).andExpect(status().isOk)
        withToken(get("/api/auth/sessions"), oldAccess).andExpect(status().isUnauthorized)
        refresh(oldRefresh).failsWith(401, "INVALID_TOKEN")
        withToken(get("/api/auth/sessions"), access).andExpect(status().isOk)
    }

    @Test
    fun `another user's session looks like an unknown one`() {
        val (access, _) = signIn()
        val now = Instant.now()
        val foreign = UserSessionEntity(
            id = UUID.randomUUID(), userId = UUID.randomUUID(), refreshTokenHash = "h", createdAt = now, expiresAt = now.plusSeconds(60)
        )
        sessions.rows[foreign.id] = foreign

        listOf(foreign.id, UUID.randomUUID()).forEach {
            withToken(delete("/api/auth/sessions/$it"), access).failsWith(404, "SESSION_NOT_FOUND")
        }
        assertTrue(foreign.isActive(Instant.now()))
        withToken(delete("/api/auth/sessions/not-an-id"), access).andExpect(status().isBadRequest)
    }

    @Test
    fun `sessions can't be seen or ended without signing in`() {
        listOf(get("/api/auth/sessions"), delete("/api/auth/sessions"), delete("/api/auth/sessions/${UUID.randomUUID()}"))
            .forEach { mvc.perform(it).andExpect(status().isUnauthorized) }
    }

    @Test
    fun `a device name that is too long is refused`() {
        assertEquals(
            setOf("deviceName"),
            send("login", "email" to email, "password" to TEST_PASSWORD, "deviceName" to "x".repeat(101)).invalidFields()
        )
    }

    @Test
    fun `invalid device ID is refused`() {
        send("login", "email" to email, "password" to TEST_PASSWORD, "deviceId" to "my-phone")
            .andExpect(status().isBadRequest)
    }

    @Test
    fun `logout needs a valid access token and ends the session at once`() {
        val (access, refreshToken) = signIn()
        mvc.perform(post("/api/auth/logout")).failsWith(401, "UNAUTHORIZED")
        logout(refreshToken).failsWith(401, "UNAUTHORIZED")
        logout(signedToken(user.id!!, "access", sessionId = null)).failsWith(401, "UNAUTHORIZED")

        logout(access).andExpect(status().isOk)
        logout(access).failsWith(401, "UNAUTHORIZED")
        refresh(refreshToken).failsWith(401, "INVALID_TOKEN")
    }

    // --- password reset ---

    @Test
    fun `forgotten password is reset with the emailed code, which works once and ends the sessions`() {
        val (access, _) = signIn()
        val code = requestedResetCode()
        fun reset() = send(
            "reset-password",
            "email" to email, "password" to newPassword, "passwordConfirm" to newPassword, "code" to code
        )

        send("verify-reset-code", "email" to email, "code" to code).andExpect(status().isOk)
        reset().andExpect(status().isOk)
        logout(access).failsWith(401, "UNAUTHORIZED")
        login().failsWith(401, "INVALID_CREDENTIALS")
        login(password = newPassword).andExpect(status().isOk)
        reset().failsWith(400, "INVALID_RESET_CODE")
    }

    @Test
    fun `forgot-password answers the same for known and unknown emails`() {
        val known = send("forgot-password", "email" to email).andExpect(status().isOk).body()
        val missing = send("forgot-password", "email" to unknown).andExpect(status().isOk).body()
        assertEquals(known, missing)
    }

    @Test
    fun `reset codes can't be guessed or used to probe emails`() {
        requestedResetCode()
        listOf(email, unknown).forEach { address ->
            repeat(5) {
                send("verify-reset-code", "email" to address, "code" to "000000").failsWith(400, "INVALID_RESET_CODE")
            }
            send("verify-reset-code", "email" to address, "code" to "000000").failsWith(429, "TOO_MANY_ATTEMPTS")
        }
    }

    // --- all endpoints ---

    @Test
    fun `missing and malformed fields are rejected`() {
        val invalid = mapOf(
            "login" to mapOf("email" to "nope", "password" to ""),
            "refresh" to mapOf("refreshToken" to " "),
            "forgot-password" to mapOf("email" to "nope"),
            "verify-reset-code" to mapOf("email" to "", "code" to ""),
            "reset-password" to mapOf("email" to "nope", "password" to "", "passwordConfirm" to " ", "code" to ""),
            "resend" to mapOf("email" to "nope"),
            "verify" to mapOf("token" to ""),
        )
        invalid.forEach { (endpoint, fields) ->
            assertEquals(fields.keys, send(endpoint, *fields.toList().toTypedArray()).invalidFields(), endpoint)
        }
        verifyNoInteractions(users)
    }

    @Test
    fun `rate limits stop the request`() {
        val body = arrayOf<Pair<String, Any?>>(
            "email" to email, "password" to newPassword, "passwordConfirm" to newPassword, "code" to "1",
            "token" to "t", "refreshToken" to "t"
        )
        listOf(
            "login" to "ip:AuthController.login",
            "refresh" to "ip:AuthController.refresh",
            "register" to "ip:AuthController.register",
            "verify" to "ip:AuthController.verifyEmail",
            "verify-reset-code" to "ip:AuthController.verifyResetCode",
            "reset-password" to "ip:AuthController.resetPassword",
            "forgot-password" to "ip:AuthController.forgotPassword",
            "forgot-password" to "email:password_reset",
            "resend" to "email:resend_verification",
        ).forEach { (endpoint, limit) ->
            limits.blocked.clear()
            limits.blocked += limit
            send(endpoint, *body).failsWith(429, "RATE_LIMIT_EXCEEDED")
        }
        verifyNoInteractions(users)
    }

    @Test
    fun `errors never repeat passwords, codes or tokens`() {
        val secret = "S3cret-Value-12345"
        listOf(
            login(password = secret),
            register("password" to secret, "passwordConfirm" to "$secret-2"),
            register("email" to email, "password" to secret, "passwordConfirm" to secret),
            register("firstName" to "Value", "password" to secret, "passwordConfirm" to secret),
            send("refresh", "refreshToken" to secret),
            send("verify", "token" to secret),
            send("verify-reset-code", "email" to email, "code" to secret),
            send("reset-password", "email" to "nope", "password" to secret, "passwordConfirm" to "", "code" to secret),
        ).forEach {
            it.andExpect(status().is4xxClientError)
            assertFalse(secret in it.body(), it.body())
        }
    }
}
