package com.yehorsk.medicalplatformbackend.patient_doctor_access.controller

import org.mockito.Mockito.`when`
import com.yehorsk.medicalplatformbackend.auth.service.SessionService
import com.yehorsk.medicalplatformbackend.auth.database.entity.UserRole
import com.yehorsk.medicalplatformbackend.common.exceptions.GlobalExceptionHandler
import com.yehorsk.medicalplatformbackend.common.security.JwtAuthFilter
import com.yehorsk.medicalplatformbackend.common.security.SecurityConfig
import com.yehorsk.medicalplatformbackend.common.util.JwtService
import com.yehorsk.medicalplatformbackend.patient_doctor_access.service.PatientHasDoctorService
import org.junit.jupiter.api.BeforeEach
import org.mockito.Mockito.verifyNoInteractions
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.beans.factory.annotation.Qualifier
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.context.annotation.Import
import org.springframework.http.HttpMethod
import org.springframework.http.MediaType
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity
import org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity
import org.springframework.test.context.TestPropertySource
import org.springframework.test.context.bean.override.mockito.MockitoBean
import org.springframework.test.context.junit.jupiter.web.SpringJUnitWebConfig
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.springframework.test.web.servlet.setup.DefaultMockMvcBuilder
import org.springframework.test.web.servlet.setup.MockMvcBuilders
import org.springframework.web.context.WebApplicationContext
import org.springframework.web.servlet.config.annotation.EnableWebMvc
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping
import tools.jackson.databind.json.JsonMapper
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals

@SpringJUnitWebConfig(PatientHasDoctorEndpointsTest.Config::class)
@TestPropertySource(
    properties = [
        "jwt.secret=dGVzdC1vbmx5LXNlY3JldC10ZXN0LW9ubHktc2VjcmV0LTEyMzQ1Ng==",
        "jwt.expiration-minutes=15",
    ]
)
class PatientHasDoctorEndpointsTest {

    @Configuration
    @EnableWebMvc
    @EnableWebSecurity
    @Import(
        SecurityConfig::class, JwtAuthFilter::class, JwtService::class,
        GlobalExceptionHandler::class, PatientHasDoctorController::class,
    )
    class Config {
        @Bean
        fun jsonMapper(): JsonMapper = JsonMapper.builder().findAndAddModules().build()
    }

    @MockitoBean lateinit var service: PatientHasDoctorService
    @MockitoBean lateinit var sessions: SessionService

    @Autowired lateinit var context: WebApplicationContext
    @Autowired lateinit var jwt: JwtService
    @Autowired @Qualifier("requestMappingHandlerMapping") lateinit var mappings: RequestMappingHandlerMapping

    private lateinit var mvc: MockMvc

    @BeforeEach
    fun setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply<DefaultMockMvcBuilder>(springSecurity()).build()
    }

    @Test
    fun `only give, revoke and my-patients are exposed`() {
        val exposed = mappings.handlerMethods.keys
            .flatMap { info -> info.patternValues.flatMap { path -> info.methodsCondition.methods.map { "$it $path" } } }
            .toSet()

        assertEquals(
            setOf("give-access", "revoke", "my-patients/search")
                .map { "${HttpMethod.POST} /api/patient-doctor-access/$it" }.toSet(),
            exposed
        )
    }

    @Test
    fun `a doctor can't give or revoke access`() {
        val (userId, sessionId) = UUID.randomUUID() to UUID.randomUUID()
        `when`(sessions.isActive(sessionId, userId)).thenReturn(true)
        val token = jwt.generateAccessToken(userId, UserRole.DOCTOR, sessionId)
        listOf("give-access", "revoke").forEach { path ->
            mvc.perform(
                post("/api/patient-doctor-access/$path")
                    .header("Authorization", "Bearer $token")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("""{"id":"${UUID.randomUUID()}"}""")
            ).andExpect(status().isForbidden)
        }
        verifyNoInteractions(service)
    }
}
