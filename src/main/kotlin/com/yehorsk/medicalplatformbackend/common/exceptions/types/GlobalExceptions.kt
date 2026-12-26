package com.yehorsk.medicalplatformbackend.common.exceptions.types

import com.yehorsk.medicalplatformbackend.common.i18n.localized
import com.yehorsk.medicalplatformbackend.common.domain.exceptions.AppException
import org.springframework.http.HttpStatus

class AccessDeniedException : AppException("ACCESS_DENIED", HttpStatus.FORBIDDEN, localized("error.access-denied"))
class RateLimitException(resetsInSeconds: Long) : AppException("RATE_LIMIT_EXCEEDED", HttpStatus.TOO_MANY_REQUESTS, localized("error.rate-limit", minutesUntil(resetsInSeconds)))

// Rounded up, so waiting the given time is always enough
private fun minutesUntil(seconds: Long): Long = ((seconds + 59) / 60).coerceAtLeast(1)
