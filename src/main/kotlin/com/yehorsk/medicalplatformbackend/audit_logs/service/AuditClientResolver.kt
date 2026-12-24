package com.yehorsk.medicalplatformbackend.audit_logs.service

import com.yehorsk.medicalplatformbackend.common.api.config.IpResolver
import org.springframework.stereotype.Component
import org.springframework.web.context.request.RequestContextHolder
import org.springframework.web.context.request.ServletRequestAttributes

/** Where an audited action came from */
data class AuditClient(val ipAddress: String?, val userAgent: String?)

@Component
class AuditClientResolver(
    private val ipResolver: IpResolver
) {

    /** Null outside an HTTP request; WebSocket callers pass their own [AuditClient] */
    fun current(): AuditClient? =
        (RequestContextHolder.getRequestAttributes() as? ServletRequestAttributes)?.request?.let {
            AuditClient(ipAddress = ipResolver.getClientIp(it), userAgent = it.getHeader("User-Agent"))
        }
}
