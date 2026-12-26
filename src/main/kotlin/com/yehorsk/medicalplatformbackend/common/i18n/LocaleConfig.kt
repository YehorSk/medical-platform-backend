package com.yehorsk.medicalplatformbackend.common.i18n

import com.yehorsk.medicalplatformbackend.auth.database.entity.UserLang
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.web.servlet.LocaleResolver
import org.springframework.web.servlet.i18n.AcceptHeaderLocaleResolver

@Configuration
class LocaleConfig {

    // Languages without a messages_<language>.properties file yet fall back to English (messages.properties)
    @Bean
    fun localeResolver(): LocaleResolver = AcceptHeaderLocaleResolver().apply {
        supportedLocales = UserLang.entries.map { it.locale }
        setDefaultLocale(UserLang.EN.locale)
    }
}
