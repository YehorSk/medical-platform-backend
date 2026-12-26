package com.yehorsk.medicalplatformbackend.user.service

import com.yehorsk.medicalplatformbackend.auth.service.UserLanguageService
import com.yehorsk.medicalplatformbackend.user.service.dto.request.UpdateLanguageRequestDto
import com.yehorsk.medicalplatformbackend.common.i18n.localized
import com.yehorsk.medicalplatformbackend.audit_logs.database.model.AuditFailureReason
import com.yehorsk.medicalplatformbackend.audit_logs.database.model.AuditLogAction
import com.yehorsk.medicalplatformbackend.audit_logs.database.model.AuditLogOutcome
import com.yehorsk.medicalplatformbackend.audit_logs.service.AuthEventService
import com.yehorsk.medicalplatformbackend.auth.database.repository.RefreshTokenRepository
import com.yehorsk.medicalplatformbackend.auth.database.repository.UserRepository
import com.yehorsk.medicalplatformbackend.auth.exceptions.types.WeakPasswordException
import com.yehorsk.medicalplatformbackend.auth.exceptions.types.WrongCurrentPasswordException
import com.yehorsk.medicalplatformbackend.auth.service.PasswordPolicy
import com.yehorsk.medicalplatformbackend.auth.service.PasswordResetService
import com.yehorsk.medicalplatformbackend.auth.service.TermsService
import com.yehorsk.medicalplatformbackend.common.domain.events.user.UserEvent
import com.yehorsk.medicalplatformbackend.common.infra.EventPublisher
import com.yehorsk.medicalplatformbackend.auth.exceptions.types.UserDoesNotExistException
import com.yehorsk.medicalplatformbackend.auth.service.dto.response.UserResponseDto
import com.yehorsk.medicalplatformbackend.auth.service.mappers.toUserResponseDto
import com.yehorsk.medicalplatformbackend.common.security.CurrentUserProvider
import com.yehorsk.medicalplatformbackend.common.service.dto.ApiResponse
import com.yehorsk.medicalplatformbackend.common.service.dto.ApiResponseWithData
import com.yehorsk.medicalplatformbackend.common.util.PasswordEncoder
import com.yehorsk.medicalplatformbackend.notification.service.PushNotificationService
import com.yehorsk.medicalplatformbackend.user.service.dto.request.ChangePasswordRequestDto
import com.yehorsk.medicalplatformbackend.user.service.dto.request.UpdateUserRequestDto
import jakarta.transaction.Transactional
import org.slf4j.LoggerFactory
import org.springframework.security.access.prepost.PreAuthorize
import org.springframework.stereotype.Service

@Service
class UserService(
    private val userProvider: CurrentUserProvider,
    private val userRepository: UserRepository,
    private val passwordEncoder: PasswordEncoder,
    private val refreshTokenRepository: RefreshTokenRepository,
    private val pushNotificationService: PushNotificationService,
    private val authEventService: AuthEventService,
    private val passwordPolicy: PasswordPolicy,
    private val passwordResetService: PasswordResetService,
    private val eventPublisher: EventPublisher,
    private val termsService: TermsService,
    private val userLanguageService: UserLanguageService,
) {

    private val logger = LoggerFactory.getLogger(UserService::class.java)

    @PreAuthorize("isAuthenticated()")
    fun me(): ApiResponseWithData<UserResponseDto> {
        val userId = userProvider.getCurrentUserId()
        val user = userRepository.findUserEntityById(userId)
            ?: throw UserDoesNotExistException()
        return ApiResponseWithData(data = user.toUserResponseDto())
    }

    @PreAuthorize("isAuthenticated()")
    @Transactional
    fun acceptTerms(): ApiResponseWithData<UserResponseDto> {
        val userId = userProvider.getCurrentUserId()
        val user = userRepository.findUserEntityById(userId)
            ?: throw UserDoesNotExistException()

        // Idempotent: a repeated call keeps the first timestamp and writes no second audit entry
        if (termsService.markAccepted(user)) {
            userRepository.save(user)
            termsService.recordAcceptedAfterCommit(userId)
        }

        return ApiResponseWithData(
            data = user.toUserResponseDto(),
            message = localized("user.terms-accepted")
        )
    }

    @PreAuthorize("isAuthenticated()")
    @Transactional
    fun updateUserData(request: UpdateUserRequestDto): ApiResponseWithData<UserResponseDto> {
        val userId = userProvider.getCurrentUserId()
        val user = userRepository.findUserEntityById(userId)
            ?: throw UserDoesNotExistException()

        val changedFields = buildList {
            if (user.firstName != request.firstName) add("firstName")
            if (user.lastName != request.lastName) add("lastName")
            if (request.title != null && user.title != request.title) add("title")
            if (request.address != null && user.address != request.address) add("address")
            if (request.phone != null && user.phone != request.phone) add("phone")
            if (request.emergencyContactName != null && user.emergencyContactName != request.emergencyContactName) add("emergencyContactName")
            if (request.emergencyContactPhone != null && user.emergencyContactPhone != request.emergencyContactPhone) add("emergencyContactPhone")
            if (request.lang != null && user.lang != request.lang) add("lang")
        }

        user.firstName = request.firstName
        user.lastName = request.lastName
        request.title?.let { user.title = it }
        request.address?.let { user.address = it }
        request.phone?.let { user.phone = it }
        request.emergencyContactName?.let { user.emergencyContactName = it }
        request.emergencyContactPhone?.let { user.emergencyContactPhone = it }
        request.lang?.let { user.lang = it }

        val newUser = userRepository.save(user)

        authEventService.record(
            userId = userId,
            action = AuditLogAction.PROFILE_UPDATED,
            detail = "changedFields=${changedFields.joinToString(",")}"
        )

        return ApiResponseWithData(
            data = newUser.toUserResponseDto(),
            message = localized("user.profile-updated")
        )
    }

    /** The language of emails and push notifications; API responses follow Accept-Language. */
    @PreAuthorize("isAuthenticated()")
    @Transactional
    fun updateLanguage(request: UpdateLanguageRequestDto): ApiResponseWithData<UserResponseDto> {
        val userId = userProvider.getCurrentUserId()
        val user = userRepository.findUserEntityById(userId)
            ?: throw UserDoesNotExistException()

        userLanguageService.change(user, request.lang!!)

        return ApiResponseWithData(
            data = user.toUserResponseDto(),
            message = localized("user.language-updated")
        )
    }

    @PreAuthorize("isAuthenticated()")
    @Transactional
    fun changePassword(request: ChangePasswordRequestDto): ApiResponse {
        val userId = userProvider.getCurrentUserId()
        val user = userRepository.findUserEntityById(userId)
            ?: throw UserDoesNotExistException()

        if (!passwordEncoder.matches(request.currentPassword, user.hashedPassword)) {
            authEventService.record(
                userId, AuditLogAction.PASSWORD_CHANGED, AuditLogOutcome.FAILED, AuditFailureReason.WRONG_PASSWORD
            )
            throw WrongCurrentPasswordException()
        }

        if (passwordEncoder.matches(request.password, user.hashedPassword)) {
            throw WeakPasswordException(PasswordPolicy.Rule.SAME_AS_CURRENT)
        }
        passwordPolicy.validate(request.password, user.email, user.firstName, user.lastName)

        user.hashedPassword = passwordEncoder.encode(request.password)!!
        userRepository.save(user)
        refreshTokenRepository.deleteByUserId(userId)
        pushNotificationService.unregisterAllDevices(userId)
        // An outstanding reset code must not outlive the password it was issued for
        passwordResetService.clearResetState(userId, user.email)
        authEventService.record(userId, AuditLogAction.PASSWORD_CHANGED)
        eventPublisher.publishAfterCommit(UserEvent.PasswordChanged(userId = userId))

        return ApiResponse(
            message = localized("user.password-changed")
        )
    }

}