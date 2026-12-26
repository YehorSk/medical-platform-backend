package com.yehorsk.medicalplatformbackend.common.i18n

import com.yehorsk.medicalplatformbackend.common.service.dto.ApiResponse
import org.junit.jupiter.api.Test
import org.springframework.boot.autoconfigure.AutoConfigurations
import org.springframework.boot.autoconfigure.context.MessageSourceAutoConfiguration
import org.springframework.boot.jackson.autoconfigure.JacksonAutoConfiguration
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer
import org.springframework.boot.test.context.runner.ApplicationContextRunner
import tools.jackson.databind.json.JsonMapper
import kotlin.test.assertEquals

/** Spring Boot's own JsonMapper with application.properties: without the module, message would become an object. */
class LocalizedTextWiringTest {

    @Test
    fun `the application's mapper writes localized text as a string`() {
        ApplicationContextRunner()
            .withInitializer(ConfigDataApplicationContextInitializer())
            .withConfiguration(
                AutoConfigurations.of(MessageSourceAutoConfiguration::class.java, JacksonAutoConfiguration::class.java)
            )
            .withBean(LocalizedTextModule::class.java)
            .run { context ->
                assertEquals(
                    """{"message":"You’re signed out."}""",
                    context.getBean(JsonMapper::class.java).writeValueAsString(ApiResponse(localized("auth.logged-out")))
                )
            }
    }
}
