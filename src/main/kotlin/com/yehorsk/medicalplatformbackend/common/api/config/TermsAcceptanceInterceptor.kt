package com.yehorsk.medicalplatformbackend.common.api.config

import com.yehorsk.medicalplatformbackend.auth.exceptions.types.TermsAcceptanceRequiredException
import com.yehorsk.medicalplatformbackend.auth.service.TermsService
import com.yehorsk.medicalplatformbackend.common.domain.type.UserId
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.stereotype.Component
import org.springframework.web.method.HandlerMethod
import org.springframework.web.servlet.HandlerInterceptor

@Component
class TermsAcceptanceInterceptor(
    private val termsService: TermsService,
) : HandlerInterceptor {

    override fun preHandle(request: HttpServletRequest, response: HttpServletResponse, handler: Any): Boolean {
        val userId = SecurityContextHolder.getContext().authentication?.principal as? UserId
            ?: return true

        if (isAllowed(handler)) return true

        if (!termsService.isAccepted(userId)) {
            throw TermsAcceptanceRequiredException()
        }
        return true
    }

    private fun isAllowed(handler: Any): Boolean =
        handler is HandlerMethod &&
            (handler.hasMethodAnnotation(AllowedWithoutTerms::class.java) ||
                handler.beanType.isAnnotationPresent(AllowedWithoutTerms::class.java))
}
