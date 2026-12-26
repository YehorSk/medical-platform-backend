package com.yehorsk.medicalplatformbackend.common.i18n

import org.springframework.context.MessageSource
import org.springframework.context.i18n.LocaleContextHolder
import org.springframework.stereotype.Component
import tools.jackson.core.JsonGenerator
import tools.jackson.databind.SerializationContext
import tools.jackson.databind.module.SimpleModule
import tools.jackson.databind.ser.std.StdSerializer

/** Writes [LocalizedText] as a string in the language of the current request. Registered by Spring Boot. */
@Component
class LocalizedTextModule(messageSource: MessageSource) : SimpleModule("LocalizedTextModule") {

    init {
        addSerializer(LocalizedText::class.java, LocalizedTextSerializer(messageSource))
    }

    private class LocalizedTextSerializer(
        private val messageSource: MessageSource
    ) : StdSerializer<LocalizedText>(LocalizedText::class.java) {

        override fun serialize(value: LocalizedText, gen: JsonGenerator, context: SerializationContext) {
            gen.writeString(messageSource.resolve(value, LocaleContextHolder.getLocale()))
        }
    }
}
