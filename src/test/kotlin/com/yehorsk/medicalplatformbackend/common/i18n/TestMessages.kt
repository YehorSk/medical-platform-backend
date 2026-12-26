package com.yehorsk.medicalplatformbackend.common.i18n

import org.springframework.context.support.ResourceBundleMessageSource

/** The real message files, configured like spring.messages.* in application.properties. */
fun testMessageSource() = ResourceBundleMessageSource().apply {
    setBasename("lang/messages")
    setDefaultEncoding("UTF-8")
    setFallbackToSystemLocale(false)
    setAlwaysUseMessageFormat(true)
}
