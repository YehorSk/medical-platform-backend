package com.yehorsk.medicalplatformbackend.common.i18n

import kotlin.test.assertEquals
import com.yehorsk.medicalplatformbackend.auth.AuthController
import com.yehorsk.medicalplatformbackend.auth.exceptions.types.WeakPasswordException
import com.yehorsk.medicalplatformbackend.auth.service.PasswordPolicy
import com.yehorsk.medicalplatformbackend.auth.service.dto.request.ResetPasswordRequestDto
import com.yehorsk.medicalplatformbackend.common.api.config.IpRateLimit
import com.yehorsk.medicalplatformbackend.common.api.config.IpRateLimitInterceptor
import com.yehorsk.medicalplatformbackend.common.api.config.IpRateLimiter
import com.yehorsk.medicalplatformbackend.common.api.config.IpResolver
import com.yehorsk.medicalplatformbackend.common.exceptions.GlobalExceptionHandler
import com.yehorsk.medicalplatformbackend.common.exceptions.types.RateLimitException
import com.yehorsk.medicalplatformbackend.common.service.dto.ApiResponse
import com.yehorsk.medicalplatformbackend.common.service.dto.ApiResponseWithData
import com.yehorsk.medicalplatformbackend.doctor.database.entity.WeekDay
import com.yehorsk.medicalplatformbackend.doctor.exceptions.types.InvalidScheduleException
import jakarta.validation.Valid
import org.junit.jupiter.api.Test
import org.mockito.Mockito.mock
import org.springframework.boot.validation.MessageInterpolatorFactory
import org.springframework.http.MediaType
import org.springframework.http.converter.json.JacksonJsonHttpMessageConverter
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.springframework.test.web.servlet.setup.MockMvcBuilders
import org.springframework.validation.beanvalidation.LocalValidatorFactoryBean
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.ModelAttribute
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RestController
import tools.jackson.databind.json.JsonMapper
import java.util.concurrent.TimeUnit

class LocalizedResponsesTest {

    class DayFilter(val day: WeekDay? = null)

    @RestController
    class TestController {
        @GetMapping("/data")
        fun data() = ApiResponseWithData(data = 1, message = localized("appointment.created"))

        @GetMapping("/empty")
        fun empty() = ApiResponse()

        @GetMapping("/weak")
        fun weak(): ApiResponse = throw WeakPasswordException(PasswordPolicy.Rule.TOO_SHORT)

        @GetMapping("/schedule")
        fun schedule(): ApiResponse = throw InvalidScheduleException(
            localized("error.schedule.start-after-end", localized("weekday.MONDAY"))
        )

        @GetMapping("/filter")
        fun filter(@Valid @ModelAttribute filter: DayFilter) = ApiResponse()

        @PostMapping("/validate")
        fun validate(@Valid @RequestBody request: ResetPasswordRequestDto) = ApiResponse()

        @GetMapping("/limited")
        @IpRateLimit(requests = 1, duration = 1L, unit = TimeUnit.HOURS)
        fun limited() = ApiResponse()
    }

    private val messages = testMessageSource()

    private val limiter = mock(IpRateLimiter::class.java) { throw RateLimitException(resetsInSeconds = 61) }
    private val resolver = mock(IpResolver::class.java) { "10.0.0.1" }

    private val mvc = MockMvcBuilders.standaloneSetup(TestController())
        .setControllerAdvice(GlobalExceptionHandler(messages), RequestLanguageAdvice())
        .setLocaleResolver(LocaleConfig().localeResolver())
        .addInterceptors(IpRateLimitInterceptor(limiter, resolver, applyLimit = true))
        .setMessageConverters(
            JacksonJsonHttpMessageConverter(
                JsonMapper.builder().findAndAddModules().addModule(LocalizedTextModule(messages)).build()
            )
        )
        .setValidator(LocalValidatorFactoryBean().apply {
            messageInterpolator = MessageInterpolatorFactory(messages).getObject()
            afterPropertiesSet()
        })
        .build()

    @Test
    fun `message stays a plain string in the requested language`() {
        mvc.perform(get("/data").header("Accept-Language", "sk-SK"))
            .andExpect(jsonPath("$.data").value(1))
            .andExpect(jsonPath("$.message").value("Termín bol rezervovaný."))
        mvc.perform(get("/empty")).andExpect(jsonPath("$.message").value(""))
    }

    @Test
    fun `each supported language is used`() {
        mapOf("uk-UA" to "Ви записані на прийом.", "ru" to "Вы записаны на приём.").forEach { (language, text) ->
            mvc.perform(get("/data").header("Accept-Language", language)).andExpect(jsonPath("$.message").value(text))
        }
    }

    @Test
    fun `unsupported and missing languages get English`() {
        listOf("de", "").forEach {
            mvc.perform(get("/data").header("Accept-Language", it))
                .andExpect(jsonPath("$.message").value("Appointment booked."))
        }
        mvc.perform(get("/data")).andExpect(jsonPath("$.message").value("Appointment booked."))
    }

    @Test
    fun `weak password error names the rule separately from the text`() {
        mvc.perform(get("/weak"))
            .andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.errorCode").value("WEAK_PASSWORD"))
            .andExpect(jsonPath("$.reason").value("TOO_SHORT"))
            .andExpect(jsonPath("$.message").value("Password must be at least 12 characters long."))
    }

    @Test
    fun `localized arguments are translated too`() {
        mvc.perform(get("/schedule").header("Accept-Language", "sk"))
            .andExpect(jsonPath("$.message").value("Pondelok: začiatok musí byť pred koncom."))
    }

    @Test
    fun `validation texts are translated and filled in`() {
        val long = "x".repeat(65)
        mvc.perform(
            post("/validate").contentType(MediaType.APPLICATION_JSON).header("Accept-Language", "sk")
                .content("""{"email":"nope","password":"$long","passwordConfirm":"y","code":"1"}""")
        )
            .andExpect(status().`is`(422))
            .andExpect(jsonPath("$.message").value("Skontrolujte, prosím, zvýraznené polia."))
            .andExpect(jsonPath("$.errors[?(@.field=='email')].message").value("Zadajte platnú e-mailovú adresu."))
            .andExpect(jsonPath("$.errors[?(@.field=='password')].message").value("Heslo môže mať najviac 64 znakov."))
            .andExpect(jsonPath("$.errors[?(@.field=='passwordConfirm')].message").value("Heslá sa nezhodujú."))
    }

    @Test
    fun `lang in an auth request wins over the header, for that request only`() {
        fun send(lang: String, password: String) = mvc.perform(
            post("/validate").contentType(MediaType.APPLICATION_JSON).header("Accept-Language", "sk")
                .content("""{"email":"a@b.sk","password":"x","passwordConfirm":"$password","code":"1"$lang}""")
        )
        send(""","lang":"UA"""", "y").andExpect(jsonPath("$.errors[0].message").value("Паролі не збігаються."))
        send("", "y").andExpect(jsonPath("$.errors[0].message").value("Heslá sa nezhodujú."))
        send(""","lang":null""", "y").andExpect(jsonPath("$.errors[0].message").value("Heslá sa nezhodujú."))
        mvc.perform(get("/data")).andExpect(jsonPath("$.message").value("Appointment booked."))
    }

    @Test
    fun `every auth request body accepts lang`() {
        val bodies = AuthController::class.java.declaredMethods.flatMap { it.parameters.toList() }
            .filter { it.isAnnotationPresent(RequestBody::class.java) }
            .map { it.type }
        assertEquals(8, bodies.size)
        assertEquals(emptyList(), bodies.filterNot { RequestWithLanguage::class.java.isAssignableFrom(it) })
    }

    @Test
    fun `conversion errors do not expose internal text`() {
        mvc.perform(get("/filter").param("day", "NOT_A_DAY"))
            .andExpect(status().`is`(422))
            .andExpect(jsonPath("$.errors[0].message").value("This value is invalid."))
    }

    @Test
    fun `rate limit returns the standard error with the waiting time`() {
        mvc.perform(get("/limited"))
            .andExpect(status().isTooManyRequests)
            .andExpect(jsonPath("$.errorCode").value("RATE_LIMIT_EXCEEDED"))
            .andExpect(jsonPath("$.message").value("Too many requests. Please try again in 2 min."))
    }
}
