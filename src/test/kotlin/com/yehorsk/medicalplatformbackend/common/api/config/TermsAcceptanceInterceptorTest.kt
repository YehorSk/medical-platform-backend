package com.yehorsk.medicalplatformbackend.common.api.config

import com.yehorsk.medicalplatformbackend.auth.exceptions.types.TermsAcceptanceRequiredException
import com.yehorsk.medicalplatformbackend.auth.service.TermsService
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider
import org.springframework.core.type.filter.AnnotationTypeFilter
import org.springframework.mock.web.MockHttpServletRequest
import org.springframework.mock.web.MockHttpServletResponse
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.method.HandlerMethod
import java.util.UUID
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class TermsAcceptanceInterceptorTest {

    class SampleController {
        @AllowedWithoutTerms
        fun open() = Unit

        fun gated() = Unit
    }

    @AllowedWithoutTerms
    class OpenController {
        fun any() = Unit
    }

    private val userId = UUID.randomUUID()
    private val terms = mock(TermsService::class.java)
    private val interceptor = TermsAcceptanceInterceptor(terms)

    @AfterTest
    fun clear() = SecurityContextHolder.clearContext()

    private fun signIn(accepted: Boolean) {
        SecurityContextHolder.getContext().authentication =
            UsernamePasswordAuthenticationToken(userId, null, emptyList())
        `when`(terms.isAccepted(userId)).thenReturn(accepted)
    }

    private fun call(handler: Any) =
        interceptor.preHandle(MockHttpServletRequest(), MockHttpServletResponse(), handler)

    private fun handler(bean: Any, method: String) = HandlerMethod(bean, method)

    @Test
    fun `unmarked endpoint is blocked until terms are accepted`() {
        signIn(accepted = false)
        assertFailsWith<TermsAcceptanceRequiredException> { call(handler(SampleController(), "gated")) }

        signIn(accepted = true)
        assertTrue(call(handler(SampleController(), "gated")))
    }

    @Test
    fun `marked method and marked class are open`() {
        signIn(accepted = false)
        assertTrue(call(handler(SampleController(), "open")))
        assertTrue(call(handler(OpenController(), "any")))
    }

    @Test
    fun `unknown handler type is blocked`() {
        signIn(accepted = false)
        assertFailsWith<TermsAcceptanceRequiredException> { call(Any()) }
    }

    @Test
    fun `unauthenticated request is left to Spring Security`() {
        assertTrue(call(handler(SampleController(), "gated")))
    }

    @Test
    fun `only the agreed endpoints are open without terms`() {
        val scanner = ClassPathScanningCandidateComponentProvider(false)
        scanner.addIncludeFilter(AnnotationTypeFilter(RestController::class.java))
        val controllers = scanner.findCandidateComponents("com.yehorsk.medicalplatformbackend")
            .map { Class.forName(it.beanClassName) }

        val open = controllers.flatMap { controller ->
            if (controller.isAnnotationPresent(AllowedWithoutTerms::class.java)) {
                listOf("${controller.simpleName}.*")
            } else {
                controller.declaredMethods
                    .filter { it.isAnnotationPresent(AllowedWithoutTerms::class.java) }
                    .map { "${controller.simpleName}.${it.name}" }
            }
        }.sorted()

        assertEquals(
            listOf(
                "AuthController.*",
                "DeviceTokenController.unregisterDeviceToken",
                "DoctorController.getAllDoctors",
                "DoctorController.getDoctor",
                "DoctorScheduleController.getAvailableTimes",
                "DoctorScheduleController.getAvailableWorkingDays",
                "DoctorScheduleController.getDoctorSchedule",
                "SpecializationController.getAll",
                "SpecializationController.getById",
                "UserController.acceptTerms",
                "UserController.changePassword",
                "UserController.me", "UserController.updateLanguage",
            ),
            open
        )
    }
}
