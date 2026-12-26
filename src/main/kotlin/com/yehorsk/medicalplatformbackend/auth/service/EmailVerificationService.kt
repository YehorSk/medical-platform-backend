package com.yehorsk.medicalplatformbackend.auth.service

import com.yehorsk.medicalplatformbackend.auth.database.entity.UserLang
import com.yehorsk.medicalplatformbackend.common.i18n.localized
import com.yehorsk.medicalplatformbackend.audit_logs.database.model.AuditLogAction
import com.yehorsk.medicalplatformbackend.audit_logs.service.AuthEventService
import com.yehorsk.medicalplatformbackend.auth.database.entity.UserEntity
import com.yehorsk.medicalplatformbackend.auth.database.repository.UserRepository
import com.yehorsk.medicalplatformbackend.auth.exceptions.types.InvalidCredentialsException
import com.yehorsk.medicalplatformbackend.auth.exceptions.types.InvalidTokenException
import com.yehorsk.medicalplatformbackend.auth.exceptions.types.TooManyRequestsException
import com.yehorsk.medicalplatformbackend.auth.exceptions.types.UserDoesNotExistException
import com.yehorsk.medicalplatformbackend.common.domain.events.user.UserEvent
import com.yehorsk.medicalplatformbackend.common.infra.EventPublisher
import com.yehorsk.medicalplatformbackend.common.service.MailService
import com.yehorsk.medicalplatformbackend.common.service.dto.ApiResponse
import jakarta.transaction.Transactional
import org.springframework.data.redis.core.StringRedisTemplate
import org.springframework.stereotype.Service
import org.springframework.web.util.UriComponentsBuilder
import java.security.SecureRandom
import java.time.Duration
import java.util.Base64
import java.util.UUID

@Service
class EmailVerificationService(
    private val redisTemplate: StringRedisTemplate,
    private val mailService: MailService,
    private val userRepository: UserRepository,
    private val eventPublisher: EventPublisher,
    private val authEventService: AuthEventService
) {

    private val secureRandom = SecureRandom()

    companion object {
        private const val MAX_RESEND_PER_HOUR = 5L
    }

    fun generateVerificationToken(email: String): Pair<String, UserEntity> {
        val user = userRepository.findByEmail(email)
            ?: throw UserDoesNotExistException()

        return Pair(createToken(user), user)
    }

    private fun createToken(user: UserEntity): String {
        val token = generateSecureToken()
        redisTemplate.opsForValue().set("verification_token:$token", user.id.toString(), Duration.ofHours(24))
        return token
    }

    @Transactional
    fun resendEmailVerification(email: String, lang: UserLang? = null) {
        // Unknown and already verified emails end silently, so the response can't reveal which emails exist
        val user = userRepository.findByEmail(email) ?: return
        if (user.hasVerifiedEmail) return

        val token = createToken(user)

        eventPublisher.publish(
            event = UserEvent.RequestResendVerification(
                userId = user.id!!,
                email = user.email,
                username = "${user.firstName} ${user.lastName}",
                verificationToken = token,
                // Not saved: anyone can call this with someone else's email
                lang = lang ?: user.lang
            )
        )
    }

    @Transactional
    fun verifyEmail(token: String): ApiResponse{
        val tokenKey = "verification_token:$token"

        val userId = redisTemplate.opsForValue().get(tokenKey)
            ?: throw InvalidTokenException()

        val user = userRepository.findUserEntityById(UUID.fromString(userId))
            ?: throw InvalidCredentialsException()

        if(user.hasVerifiedEmail) {
            return ApiResponse(message = localized("auth.email.already-verified"))
        }

        user.hasVerifiedEmail = true
        userRepository.save(user)
        redisTemplate.delete(tokenKey)
        authEventService.recordAfterCommit(user.id!!, AuditLogAction.EMAIL_VERIFIED)

        return ApiResponse(message = localized("auth.email.verified"))
    }

    fun generateSecureToken(): String {
        val bytes = ByteArray(32)
        secureRandom.nextBytes(bytes)
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    }

}