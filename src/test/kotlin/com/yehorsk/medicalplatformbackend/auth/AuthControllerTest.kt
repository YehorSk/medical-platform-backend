package com.yehorsk.medicalplatformbackend.auth

import com.yehorsk.medicalplatformbackend.audit_logs.service.AuthEventService
import com.yehorsk.medicalplatformbackend.auth.database.entity.RefreshTokenEntity
import com.yehorsk.medicalplatformbackend.auth.database.entity.UserEntity
import com.yehorsk.medicalplatformbackend.auth.database.entity.UserRole
import com.yehorsk.medicalplatformbackend.auth.database.repository.RefreshTokenRepository
import com.yehorsk.medicalplatformbackend.auth.database.repository.UserRepository
import com.yehorsk.medicalplatformbackend.auth.exceptions.AuthExceptionHandler
import com.yehorsk.medicalplatformbackend.auth.service.AuthService
import com.yehorsk.medicalplatformbackend.auth.service.EmailVerificationService
import com.yehorsk.medicalplatformbackend.auth.service.PasswordPolicy
import com.yehorsk.medicalplatformbackend.auth.service.PasswordResetService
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
import org.mockito.Mockito.verify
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
        AuthService::class, EmailVerificationService::class, PasswordResetService::class,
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
    @MockitoBean lateinit var refreshTokens: RefreshTokenRepository
    @MockitoBean lateinit var doctors: DoctorRepository
    @MockitoBean lateinit var cards: MedicalCardRepository
    @MockitoBean lateinit var events: EventPublisher
    @MockitoBean lateinit var push: PushNotificationService
    @MockitoBean lateinit var audit: AuthEventService
    @MockitoBean lateinit var mail: MailService

    @Autowired lateinit var context: WebApplicationContext
    @Autowired lateinit var jwt: JwtService
    @Autowired lateinit var encoder: PasswordEncoder
    @Autowired lateinit var redis: FakeRedis
    @Autowired lateinit var limits: Limits

    private lateinit var mvc: MockMvc
    private val accounts = mutableMapOf<String, UserEntity>()
    private val user = testUser()
    private val email = user.email
    private val unknown = "nobody@example.com"
    private val newPassword = "a brand new passphrase"

    @BeforeEach
    fun setUp() {
        redis.clear()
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
            "termsAccepted" to true
        ) + changes).toList().toTypedArray()
    )

    private fun login(password: String = TEST_PASSWORD, email: String = this.email) =
        send("login", "email" to email, "password" to password)

    private fun storedRefreshToken(): String = signedToken(user.id!!, "refresh").also {
        `when`(refreshTokens.findByUserIdAndHashedToken(user.id!!, sha256(it))).thenReturn(
            RefreshTokenEntity(userId = user.id!!, expiresAt = Instant.now().plusSeconds(60), hashedToken = sha256(it))
        )
    }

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
    fun `invalid registrations are rejected before reaching the service`() {
        mapOf(
            ("email" to "nope") to "email",
            ("password" to "x".repeat(65)) to "password",
            ("passwordConfirm" to "different") to "passwordConfirm",
            ("firstName" to " ") to "firstName",
            ("lastName" to "") to "lastName",
            ("phone" to "") to "phone",
            ("role" to "ADMIN") to "role",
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
        user.role = UserRole.DOCTOR
        user.doctor = DoctorEntity(licenseNumber = "L-1", user = user)
        login().failsWith(403, "DOCTOR_NOT_APPROVED")
        send("refresh", "refreshToken" to storedRefreshToken()).failsWith(403, "DOCTOR_NOT_APPROVED")
    }

    @Test
    fun `refresh accepts a stored refresh token only`() {
        send("refresh", "refreshToken" to storedRefreshToken()).andExpect(status().isOk)
            .andExpect(jsonPath("$.data.accessToken").isNotEmpty)

        val revoked = signedToken(user.id!!, "refresh", issuedAt = Instant.now().minusSeconds(7200))
        listOf(revoked, jwt.generateAccessToken(user.id!!, user.role), "garbage").forEach {
            send("refresh", "refreshToken" to it).failsWith(401, "INVALID_TOKEN")
        }
    }

    @Test
    fun `logout needs a valid access token`() {
        mvc.perform(post("/api/auth/logout")).failsWith(401, "UNAUTHORIZED")
        mvc.perform(
            post("/api/auth/logout").header("Authorization", "Bearer ${jwt.generateRefreshToken(user.id!!, user.role)}")
        ).failsWith(401, "UNAUTHORIZED")
        verifyNoInteractions(refreshTokens, push)

        mvc.perform(
            post("/api/auth/logout").header("Authorization", "Bearer ${jwt.generateAccessToken(user.id!!, user.role)}")
        ).andExpect(status().isOk)
        verify(refreshTokens).deleteByUserId(user.id!!)
    }

    // --- password reset ---

    @Test
    fun `forgotten password is reset with the emailed code, which works once`() {
        val code = requestedResetCode()
        fun reset() = send(
            "reset-password",
            "email" to email, "password" to newPassword, "passwordConfirm" to newPassword, "code" to code
        )

        send("verify-reset-code", "email" to email, "code" to code).andExpect(status().isOk)
        reset().andExpect(status().isOk)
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
