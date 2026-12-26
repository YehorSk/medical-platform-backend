package com.yehorsk.medicalplatformbackend.auth.service

import com.yehorsk.medicalplatformbackend.common.i18n.localized
import com.yehorsk.medicalplatformbackend.audit_logs.database.model.AuditLogOutcome
import com.yehorsk.medicalplatformbackend.audit_logs.database.model.AuditLogAction
import com.yehorsk.medicalplatformbackend.audit_logs.database.model.AuditFailureReason
import com.yehorsk.medicalplatformbackend.audit_logs.service.AuthEventService
import com.yehorsk.medicalplatformbackend.auth.database.entity.UserEntity
import com.yehorsk.medicalplatformbackend.common.util.PasswordEncoder
import com.yehorsk.medicalplatformbackend.auth.database.repository.RefreshTokenRepository
import com.yehorsk.medicalplatformbackend.auth.database.repository.UserRepository
import com.yehorsk.medicalplatformbackend.common.domain.type.UserId
import com.yehorsk.medicalplatformbackend.auth.exceptions.types.InvalidResetCodeException
import com.yehorsk.medicalplatformbackend.auth.exceptions.types.TooManyAttemptsException
import com.yehorsk.medicalplatformbackend.auth.service.dto.request.GetResetTokenRequestDto
import com.yehorsk.medicalplatformbackend.auth.service.dto.request.ResetPasswordRequestDto
import com.yehorsk.medicalplatformbackend.auth.service.dto.request.VerifyResetTokenRequestDto
import com.yehorsk.medicalplatformbackend.common.domain.events.user.UserEvent
import com.yehorsk.medicalplatformbackend.common.infra.EventPublisher
import com.yehorsk.medicalplatformbackend.common.service.dto.ApiResponse
import com.yehorsk.medicalplatformbackend.notification.service.PushNotificationService
import org.springframework.data.redis.core.StringRedisTemplate
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.security.SecureRandom
import java.time.Duration

@Service
class PasswordResetService(
    private val passwordEncoder: PasswordEncoder,
    private val redisTemplate: StringRedisTemplate,
    private val userRepository: UserRepository,
    private val refreshTokenRepository: RefreshTokenRepository,
    private val eventPublisher: EventPublisher,
    private val pushNotificationService: PushNotificationService,
    private val authEventService: AuthEventService,
    private val passwordPolicy: PasswordPolicy
    ) {

    companion object {
        private const val OTP_TTL_MINUTES = 10L
        private const val MAX_ATTEMPTS = 5

        // Same message whether or not the email has an account
        val RESET_REQUESTED_MESSAGE = localized("auth.reset-code.sent")

        private fun codeKey(userId: UserId) = "reset:code:$userId"

        // Keyed by email, not user id, so unknown emails are limited the same way and can't be told apart
        private fun attemptsKey(email: String) = "reset:attempts:${normalize(email)}"

        private fun normalize(email: String) = email.trim().lowercase()
    }

    private val secureRandom = SecureRandom()

    @Transactional
    fun requestReset(request: GetResetTokenRequestDto): ApiResponse{
        val user = userRepository.findByEmail(request.email)
            ?: return ApiResponse(message = RESET_REQUESTED_MESSAGE)

        val otp = (secureRandom.nextInt(900_000) + 100_000).toString()
        val hashedToken = passwordEncoder.encode(otp)

        redisTemplate.opsForValue().set(codeKey(user.id!!), hashedToken!!, Duration.ofMinutes(OTP_TTL_MINUTES))
        redisTemplate.delete(attemptsKey(request.email))

        eventPublisher.publish(
            event = UserEvent.RequestResetPassword(
                userId = user.id!!,
                email = user.email,
                username = "${user.firstName} ${user.lastName}",
                passwordResetToken = otp,
                expiresInMinutes = OTP_TTL_MINUTES,
                lang = user.lang
            )
        )

        authEventService.record(user.id!!, AuditLogAction.PASSWORD_RESET_REQUESTED)

        return ApiResponse(message = RESET_REQUESTED_MESSAGE)
    }

    @Transactional
    fun verifyCode(request: VerifyResetTokenRequestDto): ApiResponse{
        checkResetCode(request.email, request.code)
        return ApiResponse(message = localized("auth.reset-code.verified"))
    }

    @Transactional
    fun resetPassword(request: ResetPasswordRequestDto): ApiResponse{
        val user = checkResetCode(request.email, request.code)
        val userId = user.id!!

        // Checked only after the code, so password errors can't be used to probe accounts
        passwordPolicy.validate(request.password, user.email, user.firstName, user.lastName)

        user.hashedPassword = passwordEncoder.encode(request.password)!!
        userRepository.save(user)
        refreshTokenRepository.deleteByUserId(userId)
        pushNotificationService.unregisterAllDevices(userId)

        clearResetState(userId, request.email)
        authEventService.record(userId, AuditLogAction.PASSWORD_RESET)
        eventPublisher.publishAfterCommit(UserEvent.PasswordChanged(userId = userId))
        return ApiResponse(message = localized("auth.password.reset"))
    }

    /** Removes any outstanding reset code and attempt counter, e.g. after the password was changed. */
    fun clearResetState(userId: UserId, email: String) {
        redisTemplate.delete(listOf(codeKey(userId), attemptsKey(email)))
    }

    /**
     * Shared by verifyCode and resetPassword so both count towards MAX_ATTEMPTS.
     * Every failure (unknown email, no code, wrong code) gives the same response; only real accounts are audited.
     */
    private fun checkResetCode(email: String, code: String): UserEntity {
        val attemptsKey = attemptsKey(email)
        val attempts = redisTemplate.opsForValue().increment(attemptsKey) ?: 1
        redisTemplate.expire(attemptsKey, Duration.ofMinutes(OTP_TTL_MINUTES))

        val user = userRepository.findByEmail(email)
        val userId = user?.id

        if (attempts > MAX_ATTEMPTS) {
            if (userId != null) {
                redisTemplate.delete(codeKey(userId))
                recordCodeFailure(userId, AuditFailureReason.TOO_MANY_ATTEMPTS)
            }
            throw TooManyAttemptsException()
        }

        if (user == null || userId == null) throw InvalidResetCodeException()

        val hashedToken = redisTemplate.opsForValue().get(codeKey(userId))
            ?: run {
                recordCodeFailure(userId, AuditFailureReason.EXPIRED_RESET_CODE)
                throw InvalidResetCodeException()
            }

        if (!passwordEncoder.matches(code, hashedToken)) {
            recordCodeFailure(userId, AuditFailureReason.INVALID_RESET_CODE)
            throw InvalidResetCodeException()
        }

        return user
    }

    private fun recordCodeFailure(userId: UserId, reason: AuditFailureReason) {
        authEventService.record(userId, AuditLogAction.PASSWORD_RESET_CODE_CHECK, AuditLogOutcome.FAILED, reason)
    }

}
