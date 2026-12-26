package com.yehorsk.medicalplatformbackend.common.api.config

import com.yehorsk.medicalplatformbackend.auth.service.UserLanguageService
import com.yehorsk.medicalplatformbackend.auth.database.entity.UserLang
import com.yehorsk.medicalplatformbackend.audit_logs.database.model.AuditLogAction
import com.yehorsk.medicalplatformbackend.audit_logs.service.AuthEventService
import com.yehorsk.medicalplatformbackend.auth.AuthController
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
import com.yehorsk.medicalplatformbackend.chat.contoller.ConversationController
import com.yehorsk.medicalplatformbackend.chat.service.ConversationService
import com.yehorsk.medicalplatformbackend.common.exceptions.GlobalExceptionHandler
import com.yehorsk.medicalplatformbackend.common.infra.EventPublisher
import com.yehorsk.medicalplatformbackend.common.security.CurrentUserProvider
import com.yehorsk.medicalplatformbackend.common.security.JwtAuthFilter
import com.yehorsk.medicalplatformbackend.common.security.SecurityConfig
import com.yehorsk.medicalplatformbackend.common.util.JwtService
import com.yehorsk.medicalplatformbackend.common.util.PasswordEncoder
import com.yehorsk.medicalplatformbackend.notification.service.PushNotificationService
import com.yehorsk.medicalplatformbackend.user.UserController
import com.yehorsk.medicalplatformbackend.user.service.UserService
import org.junit.jupiter.api.BeforeEach
import org.mockito.Mockito.times
import org.mockito.Mockito.verify
import org.mockito.Mockito.verifyNoInteractions
import org.mockito.Mockito.`when`
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.context.annotation.Import
import org.springframework.http.MediaType
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity
import org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity
import org.springframework.test.context.TestPropertySource
import org.springframework.test.context.bean.override.mockito.MockitoBean
import org.springframework.test.context.junit.jupiter.web.SpringJUnitWebConfig
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.springframework.test.web.servlet.setup.DefaultMockMvcBuilder
import org.springframework.test.web.servlet.setup.MockMvcBuilders
import org.springframework.web.context.WebApplicationContext
import org.springframework.web.servlet.config.annotation.EnableWebMvc
import tools.jackson.databind.json.JsonMapper
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals

@SpringJUnitWebConfig(TermsAcceptanceFlowTest.Config::class)
@TestPropertySource(
    properties = [
        "jwt.secret=dGVzdC1vbmx5LXNlY3JldC10ZXN0LW9ubHktc2VjcmV0LTEyMzQ1Ng==",
        "jwt.expiration-minutes=15",
        "medical-platform.rate-limit.ip.apply-limit=false",
        "medical-platform.terms.version=1.0",
    ]
)
class TermsAcceptanceFlowTest {

    @Configuration
    @EnableWebMvc
    @EnableWebSecurity
    @Import(
        SecurityConfig::class, JwtAuthFilter::class, JwtService::class, CurrentUserProvider::class,
        WebMvcConfig::class, TermsAcceptanceInterceptor::class, IpRateLimitInterceptor::class,
        GlobalExceptionHandler::class, AuthExceptionHandler::class,
        TermsService::class, UserLanguageService::class, UserService::class,
        UserController::class, AuthController::class, ConversationController::class,
    )
    class Config {
        @Bean
        fun jsonMapper(): JsonMapper = JsonMapper.builder().findAndAddModules().build()
    }

    @MockitoBean lateinit var users: UserRepository
    @MockitoBean lateinit var audit: AuthEventService
    @MockitoBean lateinit var authService: AuthService
    @MockitoBean lateinit var conversations: ConversationService
    @MockitoBean lateinit var passwordEncoder: PasswordEncoder
    @MockitoBean lateinit var refreshTokens: RefreshTokenRepository
    @MockitoBean lateinit var push: PushNotificationService
    @MockitoBean lateinit var passwordPolicy: PasswordPolicy
    @MockitoBean lateinit var passwordReset: PasswordResetService
    @MockitoBean lateinit var events: EventPublisher
    @MockitoBean lateinit var emailVerification: EmailVerificationService
    @MockitoBean lateinit var emailRateLimiter: EmailRateLimiter
    @MockitoBean lateinit var ipRateLimiter: IpRateLimiter
    @MockitoBean lateinit var ipResolver: IpResolver

    @Autowired lateinit var context: WebApplicationContext
    @Autowired lateinit var jwt: JwtService

    private lateinit var mvc: MockMvc
    private val userId = UUID.randomUUID()
    private val user = UserEntity(
        id = userId, email = "jane@example.com", hashedPassword = "x", firstName = "Jane", lastName = "Doe"
    )

    @BeforeEach
    fun setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context)
            .apply<DefaultMockMvcBuilder>(springSecurity())
            .build()
        `when`(users.findUserEntityById(userId)).thenReturn(user)
        `when`(users.existsByIdAndTermsAcceptedAtIsNotNull(userId)).thenAnswer { user.termsAcceptedAt != null }
        `when`(conversations.findConversationByUser()).thenReturn(emptyList())
    }

    private fun MockHttpServletRequestBuilder.signedIn() =
        header("Authorization", "Bearer ${jwt.generateAccessToken(userId, UserRole.PATIENT)}")

    @Test
    fun `older account is blocked, accepts, and is then allowed`() {
        mvc.perform(get("/api/conversations").signedIn())
            .andExpect(status().isForbidden)
            .andExpect(jsonPath("$.errorCode").value("TERMS_ACCEPTANCE_REQUIRED"))
        verifyNoInteractions(conversations)

        mvc.perform(get("/api/user/me").signedIn())
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.data.termsAccepted").value(false))

        repeat(2) {
            mvc.perform(post("/api/user/accept-terms").signedIn())
                .andExpect(status().isOk)
                .andExpect(jsonPath("$.data.termsAccepted").value(true))
        }
        verify(audit, times(1)).record(userId, AuditLogAction.TERMS_ACCEPTED, detail = "version=1.0")

        mvc.perform(get("/api/conversations").signedIn()).andExpect(status().isOk)
    }

    @Test
    fun `accepting terms requires a valid token`() {
        mvc.perform(post("/api/user/accept-terms")).andExpect(status().isUnauthorized)
        verifyNoInteractions(audit)
    }

    private fun changeLanguage(body: String) =
        post("/api/user/language").contentType(MediaType.APPLICATION_JSON).content(body)

    @Test
    fun `language can be changed before accepting terms and is audited once`() {
        repeat(2) {
            mvc.perform(changeLanguage("""{"lang":"SK"}""").signedIn())
                .andExpect(status().isOk)
                .andExpect(jsonPath("$.data.lang").value("SK"))
        }
        assertEquals(UserLang.SK, user.lang)
        verify(users, times(1)).save(user)
        verify(audit, times(1)).record(userId, AuditLogAction.PROFILE_UPDATED, detail = "changedFields=lang")
    }

    @Test
    fun `invalid or unauthenticated language changes are rejected`() {
        mvc.perform(changeLanguage("{}").signedIn())
            .andExpect(status().`is`(422))
            .andExpect(jsonPath("$.errors[0].field").value("lang"))
        mvc.perform(changeLanguage("""{"lang":"XX"}""").signedIn()).andExpect(status().isBadRequest)
        mvc.perform(changeLanguage("""{"lang":"SK"}""")).andExpect(status().isUnauthorized)
        assertEquals(UserLang.EN, user.lang)
        verifyNoInteractions(audit)
    }

    @Test
    fun `registration without terms is declined`() {
        listOf("", ""","termsAccepted":false""").forEach { terms ->
            mvc.perform(
                post("/api/auth/register").contentType(MediaType.APPLICATION_JSON).content(
                    """{"email":"new@example.com","password":"Tr1cky-Horse!","passwordConfirm":"Tr1cky-Horse!",
                        "firstName":"New","lastName":"User","phone":"123","role":"PATIENT"$terms}"""
                )
            )
                .andExpect(status().`is`(422))
                .andExpect(jsonPath("$.errors.length()").value(1))
                .andExpect(jsonPath("$.errors[0].field").value("termsAccepted"))
        }
        verifyNoInteractions(authService)
    }
}
