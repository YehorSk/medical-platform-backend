package com.yehorsk.medicalplatformbackend.common.i18n

import com.yehorsk.medicalplatformbackend.auth.database.entity.UserLang
import org.springframework.context.i18n.LocaleContextHolder
import org.springframework.core.MethodParameter
import org.springframework.http.HttpInputMessage
import org.springframework.http.converter.HttpMessageConverter
import org.springframework.web.bind.annotation.RestControllerAdvice
import org.springframework.web.servlet.mvc.method.annotation.RequestBodyAdviceAdapter
import java.lang.reflect.Type

interface RequestWithLanguage {
    val lang: UserLang?
}

@RestControllerAdvice
class RequestLanguageAdvice : RequestBodyAdviceAdapter() {

    override fun supports(
        methodParameter: MethodParameter,
        targetType: Type,
        converterType: Class<out HttpMessageConverter<*>>
    ): Boolean = RequestWithLanguage::class.java.isAssignableFrom(methodParameter.parameterType)

    override fun afterBodyRead(
        body: Any,
        inputMessage: HttpInputMessage,
        parameter: MethodParameter,
        targetType: Type,
        converterType: Class<out HttpMessageConverter<*>>
    ): Any {
        (body as? RequestWithLanguage)?.lang?.let { LocaleContextHolder.setLocale(it.locale) }
        return body
    }
}
