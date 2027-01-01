package com.yehorsk.medicalplatformbackend.common.security

import com.yehorsk.medicalplatformbackend.appointments.controller.AppointmentController
import com.yehorsk.medicalplatformbackend.appointments.service.AppointmentService
import com.yehorsk.medicalplatformbackend.audit_logs.controller.AuditLogController
import com.yehorsk.medicalplatformbackend.audit_logs.service.AuthEventService
import com.yehorsk.medicalplatformbackend.audit_logs.service.PatientAuditLogService
import com.yehorsk.medicalplatformbackend.auth.database.entity.UserRole
import com.yehorsk.medicalplatformbackend.auth.service.SessionService
import com.yehorsk.medicalplatformbackend.common.exceptions.GlobalExceptionHandler
import com.yehorsk.medicalplatformbackend.common.util.JwtService
import com.yehorsk.medicalplatformbackend.doctor.controller.DoctorController
import com.yehorsk.medicalplatformbackend.doctor.controller.SpecializationController
import com.yehorsk.medicalplatformbackend.doctor.service.DoctorService
import com.yehorsk.medicalplatformbackend.doctor.service.SpecializationService
import com.yehorsk.medicalplatformbackend.export.controller.ExportController
import com.yehorsk.medicalplatformbackend.export.service.ExportService
import com.yehorsk.medicalplatformbackend.medical_card.controller.MedicalCardController
import com.yehorsk.medicalplatformbackend.medical_card.service.MedicalCardService
import com.yehorsk.medicalplatformbackend.medical_records.controller.MedicalRecordController
import com.yehorsk.medicalplatformbackend.medical_records.service.MedicalRecordAttachmentService
import com.yehorsk.medicalplatformbackend.medical_records.service.MedicalRecordCorrectionService
import com.yehorsk.medicalplatformbackend.medical_records.service.MedicalRecordService
import org.junit.jupiter.api.BeforeEach
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider
import org.springframework.context.annotation.Configuration
import org.springframework.context.annotation.Import
import org.springframework.core.annotation.AnnotatedElementUtils
import org.springframework.core.type.filter.AnnotationTypeFilter
import org.springframework.data.web.config.EnableSpringDataWebSupport
import org.springframework.http.HttpMethod
import org.springframework.http.MediaType
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity
import org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity
import org.springframework.test.context.TestPropertySource
import org.springframework.test.context.bean.override.mockito.MockitoBean
import org.springframework.test.context.junit.jupiter.web.SpringJUnitWebConfig
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request
import org.springframework.test.web.servlet.setup.DefaultMockMvcBuilder
import org.springframework.test.web.servlet.setup.MockMvcBuilders
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.context.WebApplicationContext
import org.springframework.web.servlet.config.annotation.EnableWebMvc
import tools.jackson.databind.json.JsonMapper
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

/** The real security rules over HTTP: who is refused before any patient data is loaded. */
@SpringJUnitWebConfig(EndpointAccessTest.Config::class)
@TestPropertySource(
    properties = [
        "jwt.secret=dGVzdC1vbmx5LXNlY3JldC10ZXN0LW9ubHktc2VjcmV0LTEyMzQ1Ng==",
        "jwt.expiration-minutes=15",
    ]
)
class EndpointAccessTest {

    @Configuration
    @EnableWebMvc
    @EnableWebSecurity
    @EnableSpringDataWebSupport // Pageable parameters are read before the role is checked
    @Import(
        SecurityConfig::class, JwtAuthFilter::class, JwtService::class, GlobalExceptionHandler::class,
        AppointmentController::class, AuditLogController::class, DoctorController::class, ExportController::class,
        MedicalCardController::class, MedicalRecordController::class, SpecializationController::class,
    )
    class Config {
        @Bean
        fun jsonMapper(): JsonMapper = JsonMapper.builder().findAndAddModules().build()

        // Plain beans instead of @MockitoBean, so @PreAuthorize on the services is applied too
        @Bean fun appointments(): AppointmentService = mock(AppointmentService::class.java)
        @Bean fun patientAuditLogs(): PatientAuditLogService = mock(PatientAuditLogService::class.java)
        @Bean fun authEvents(): AuthEventService = mock(AuthEventService::class.java)
        @Bean fun doctors(): DoctorService = mock(DoctorService::class.java)
        @Bean fun specializations(): SpecializationService = mock(SpecializationService::class.java)
        @Bean fun exports(): ExportService = mock(ExportService::class.java)
        @Bean fun medicalCards(): MedicalCardService = mock(MedicalCardService::class.java)
        @Bean fun records(): MedicalRecordService = mock(MedicalRecordService::class.java)
        @Bean fun attachments(): MedicalRecordAttachmentService = mock(MedicalRecordAttachmentService::class.java)
        @Bean fun corrections(): MedicalRecordCorrectionService = mock(MedicalRecordCorrectionService::class.java)
    }

    private data class Call(val method: HttpMethod, val path: String, val body: String? = null) {
        override fun toString() = "$method $path"
    }

    @MockitoBean lateinit var sessions: SessionService
    @Autowired lateinit var context: WebApplicationContext
    @Autowired lateinit var jwt: JwtService

    private lateinit var mvc: MockMvc
    private val id = UUID.randomUUID()
    private val bodyParts = """"bodyParts":[{"bodyPart":"HEAD","bodyRegion":"FRONT"}]"""

    private val adminOnly = listOf(
        Call(HttpMethod.POST, "/api/doctors/approval", """{"doctorId":"$id","status":true}"""),
        Call(HttpMethod.POST, "/api/specializations", """{"name":"Cardiology"}"""),
        Call(HttpMethod.PUT, "/api/specializations/$id", """{"name":"Cardiology"}"""),
        Call(HttpMethod.DELETE, "/api/specializations/$id"),
    )
    private val patientOnly = listOf(
        Call(HttpMethod.GET, "/api/medical-cards/me"),
        Call(HttpMethod.PUT, "/api/medical-cards/me", "{}"),
        Call(HttpMethod.GET, "/api/audit-logs/me"),
        Call(HttpMethod.POST, "/api/exports", """{"recordId":"$id"}"""),
        Call(HttpMethod.GET, "/api/exports"),
        Call(HttpMethod.GET, "/api/exports/$id/file"),
        Call(HttpMethod.DELETE, "/api/exports/$id"),
        Call(HttpMethod.POST, "/api/appointments", """{"doctorId":"$id","date":"2030-01-01","time":"09:00"}"""),
    )
    private val doctorOnly = listOf(
        Call(HttpMethod.POST, "/api/appointments/$id/status", """{"appointmentId":"$id","status":"CONFIRMED"}"""),
        Call(
            HttpMethod.POST, "/api/medical-records",
            """{"appointmentId":"$id","patientId":"$id","title":"t","diagnosis":"d","type":"VISIT",$bodyParts}"""
        ),
        Call(
            HttpMethod.PUT, "/api/medical-records/$id",
            """{"title":"t","diagnosis":"d","description":"","recommendations":"","type":"VISIT",$bodyParts,"reason":"r","expectedVersion":1}"""
        ),
        Call(HttpMethod.POST, "/api/medical-records/$id/entered-in-error", """{"reason":"r","expectedVersion":1}"""),
    )
    private val notForAdmins = listOf(
        Call(HttpMethod.POST, "/api/medical-records/search", "{}"),
        Call(HttpMethod.POST, "/api/medical-records/attachments/search", "{}"),
        Call(HttpMethod.GET, "/api/medical-records/$id/versions"),
        Call(HttpMethod.GET, "/api/medical-records/$id/versions/1"),
        Call(HttpMethod.GET, "/api/appointments/$id"),
        Call(HttpMethod.DELETE, "/api/appointments/$id"),
        Call(HttpMethod.POST, "/api/appointments/search", "{}"),
        Call(HttpMethod.POST, "/api/appointments/my-appointments/search", "{}"),
        Call(HttpMethod.GET, "/api/appointments/upcoming"),
    )

    @BeforeEach
    fun setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply<DefaultMockMvcBuilder>(springSecurity()).build()
    }

    private fun statusOf(call: Call, role: UserRole? = null): Int {
        val builder = request(call.method, call.path)
        call.body?.let { builder.contentType(MediaType.APPLICATION_JSON).content(it) }
        if (role != null) {
            val (userId, sessionId) = UUID.randomUUID() to UUID.randomUUID()
            `when`(sessions.isActive(sessionId, userId)).thenReturn(true)
            builder.header("Authorization", "Bearer ${jwt.generateAccessToken(userId, role, sessionId)}")
        }
        return mvc.perform(builder).andReturn().response.status
    }

    /** 403 for the listed roles; the allowed role must get past security, so a wrong request can't pass the test. */
    private fun assertOnly(allowed: Set<UserRole>, calls: List<Call>) {
        UserRole.entries.forEach { role ->
            calls.forEach { call ->
                // An exception means security let the call through to the mocked service, which has no answer
                val status = runCatching { statusOf(call, role) }.getOrDefault(200)
                assertEquals(role !in allowed, status == 403, "$role $call gave $status")
                if (role in allowed) assertFalse(status in listOf(400, 401, 404, 405, 415), "$role $call gave $status")
            }
        }
    }

    @Test
    fun `only an admin approves doctors and edits specializations`() = assertOnly(setOf(UserRole.ADMIN), adminOnly)

    @Test
    fun `only a patient has an own card, access log and exports, and books appointments`() =
        assertOnly(setOf(UserRole.PATIENT), patientOnly)

    @Test
    fun `only a doctor writes medical records and decides about appointments`() =
        assertOnly(setOf(UserRole.DOCTOR), doctorOnly)

    @Test
    fun `an admin can't read medical records, list appointments or open them`() =
        assertOnly(setOf(UserRole.PATIENT, UserRole.DOCTOR), notForAdmins)

    @Test
    fun `without signing in only the account endpoints answer`() {
        val open = allEndpoints().filter { statusOf(it) != 401 }.map { it.toString() }.toSet()
        assertEquals(
            setOf(
                "register", "login", "refresh", "logout", "forgot-password", "verify-reset-code", "reset-password",
                "resend", "verify"
            ).map { "POST /api/auth/$it" }.toSet(),
            open
        )
    }

    /** Found by scanning, so a new controller is checked without changing this test. */
    private fun allEndpoints(): List<Call> {
        val scanner = ClassPathScanningCandidateComponentProvider(false)
        scanner.addIncludeFilter(AnnotationTypeFilter(RestController::class.java))
        return scanner.findCandidateComponents("com.yehorsk.medicalplatformbackend")
            .map { Class.forName(it.beanClassName) }
            .flatMap { controller ->
                val base = AnnotatedElementUtils.findMergedAnnotation(controller, RequestMapping::class.java)?.path?.firstOrNull().orEmpty()
                controller.declaredMethods.mapNotNull { AnnotatedElementUtils.findMergedAnnotation(it, RequestMapping::class.java) }
                    .flatMap { mapping ->
                        val paths = mapping.path.ifEmpty { arrayOf("") }
                        paths.flatMap { path ->
                            mapping.method.map { Call(it.asHttpMethod(), (base + path).replace(Regex("\\{[^}]+}"), id.toString())) }
                        }
                    }
            }
    }
}
