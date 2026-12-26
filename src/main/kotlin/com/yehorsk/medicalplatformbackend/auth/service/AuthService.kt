package com.yehorsk.medicalplatformbackend.auth.service

import com.yehorsk.medicalplatformbackend.auth.database.entity.UserLang
import com.yehorsk.medicalplatformbackend.common.i18n.localized
import com.yehorsk.medicalplatformbackend.audit_logs.database.model.AuditLogOutcome
import com.yehorsk.medicalplatformbackend.audit_logs.database.model.AuditLogAction
import com.yehorsk.medicalplatformbackend.audit_logs.database.model.AuditFailureReason
import com.yehorsk.medicalplatformbackend.audit_logs.service.AuthEventService
import com.yehorsk.medicalplatformbackend.common.domain.type.UserId
import com.yehorsk.medicalplatformbackend.common.security.CurrentUserProvider
import com.yehorsk.medicalplatformbackend.common.util.JwtService
import com.yehorsk.medicalplatformbackend.common.util.PasswordEncoder
import com.yehorsk.medicalplatformbackend.doctor.database.entity.DoctorEntity
import com.yehorsk.medicalplatformbackend.doctor.database.repository.DoctorRepository
import com.yehorsk.medicalplatformbackend.doctor.exceptions.types.DoctorAlreadyExistException
import com.yehorsk.medicalplatformbackend.doctor.exceptions.types.DoctorNotApprovedException
import com.yehorsk.medicalplatformbackend.medical_card.database.entity.MedicalCardEntity
import com.yehorsk.medicalplatformbackend.auth.database.entity.RefreshTokenEntity
import com.yehorsk.medicalplatformbackend.auth.database.entity.UserEntity
import com.yehorsk.medicalplatformbackend.auth.database.entity.UserRole
import com.yehorsk.medicalplatformbackend.auth.database.repository.RefreshTokenRepository
import com.yehorsk.medicalplatformbackend.auth.database.repository.UserRepository
import com.yehorsk.medicalplatformbackend.auth.exceptions.types.EmailNotVerifiedException
import com.yehorsk.medicalplatformbackend.auth.exceptions.types.InvalidCredentialsException
import com.yehorsk.medicalplatformbackend.auth.exceptions.types.InvalidTokenException
import com.yehorsk.medicalplatformbackend.auth.exceptions.types.UserAlreadyExistException
import com.yehorsk.medicalplatformbackend.auth.exceptions.types.UserDoesNotExistException
import com.yehorsk.medicalplatformbackend.auth.service.dto.request.LoginRequestDto
import com.yehorsk.medicalplatformbackend.auth.service.dto.request.RegisterRequestDto
import com.yehorsk.medicalplatformbackend.auth.service.dto.response.AuthenticatedUserResponseDto
import com.yehorsk.medicalplatformbackend.auth.service.mappers.toUserResponseDto
import com.yehorsk.medicalplatformbackend.auth.service.mappers.toUserRole
import com.yehorsk.medicalplatformbackend.common.domain.events.user.UserEvent
import com.yehorsk.medicalplatformbackend.common.infra.EventPublisher
import com.yehorsk.medicalplatformbackend.common.service.dto.ApiResponse
import com.yehorsk.medicalplatformbackend.common.service.dto.ApiResponseWithData
import com.yehorsk.medicalplatformbackend.medical_card.database.repository.MedicalCardRepository
import com.yehorsk.medicalplatformbackend.notification.service.PushNotificationService
import jakarta.transaction.Transactional
import org.springframework.stereotype.Service
import java.security.MessageDigest
import java.time.Instant
import java.util.Base64

@Service
class AuthService(
    private val jwtService: JwtService,
    private val userRepository: UserRepository,
    private val doctorRepository: DoctorRepository,
    private val medicalCardRepository: MedicalCardRepository,
    private val passwordEncoder: PasswordEncoder,
    private val refreshTokenRepository: RefreshTokenRepository,
    private val userProvider: CurrentUserProvider,
    private val emailVerificationService: EmailVerificationService,
    private val eventPublisher: EventPublisher,
    private val pushNotificationService: PushNotificationService,
    private val authEventService: AuthEventService,
    private val passwordPolicy: PasswordPolicy,
    private val termsService: TermsService,
    private val userLanguageService: UserLanguageService,
) {

    @Transactional
    fun register(request: RegisterRequestDto, acceptLanguage: String? = null): ApiResponse {

        if (userRepository.findByEmail(request.email) != null) {
            throw UserAlreadyExistException()
        }

        passwordPolicy.validate(request.password, request.email, request.firstName, request.lastName)

        val user = UserEntity(
            email = request.email,
            hashedPassword = passwordEncoder.encode(request.password)!!,
            firstName = request.firstName,
            lastName = request.lastName,
            phone = request.phone,
            role = request.role.toUserRole(),
            lang = request.lang ?: UserLang.fromAcceptLanguage(acceptLanguage) ?: UserLang.EN
        )
        termsService.markAccepted(user)

        if (request.role.toUserRole() == UserRole.DOCTOR) {

            val licenseNumber = request.licenseNumber
                ?.takeIf { it.isNotBlank() }
                ?: throw InvalidCredentialsException()

            if (doctorRepository.existsByLicenseNumber(licenseNumber)) {
                throw DoctorAlreadyExistException()
            }

            val doctor = DoctorEntity(
                licenseNumber = licenseNumber
            )

            doctor.user = user
            user.doctor = doctor
        }

        val medicalCard = MedicalCardEntity()
        userRepository.save(user)
        medicalCard.patient = user
        medicalCardRepository.save(medicalCard)
        authEventService.recordAfterCommit(user.id!!, AuditLogAction.REGISTERED, "role=${user.role}")
        termsService.recordAcceptedAfterCommit(user.id!!)

        val (token, _) = emailVerificationService.generateVerificationToken(user.email)

        eventPublisher.publishAfterCommit(
            event = UserEvent.Created(
                userId = user.id!!,
                email = user.email,
                username = "${user.firstName} ${user.lastName}",
                verificationToken = token,
                lang = user.lang
            )
        )

        return ApiResponse(
            message = localized("auth.registered")
        )
    }

    fun login(request: LoginRequestDto): ApiResponseWithData<AuthenticatedUserResponseDto>{
        val user = userRepository.findByEmail(email = request.email)
            ?: throw InvalidCredentialsException()

        val userId = user.id ?: throw UserDoesNotExistException()

        if(!passwordEncoder.matches(request.password, user.hashedPassword)){
            authEventService.record(userId, AuditLogAction.LOGIN, AuditLogOutcome.FAILED, AuditFailureReason.WRONG_PASSWORD)
            throw InvalidCredentialsException()
        }

        if(!user.hasVerifiedEmail){
            authEventService.record(userId, AuditLogAction.LOGIN, AuditLogOutcome.DENIED, AuditFailureReason.EMAIL_NOT_VERIFIED)
            throw EmailNotVerifiedException()
        }

        if(user.role == UserRole.DOCTOR && user.doctor?.approved != true){
            authEventService.record(userId, AuditLogAction.LOGIN, AuditLogOutcome.DENIED, AuditFailureReason.DOCTOR_NOT_APPROVED)
            throw DoctorNotApprovedException()
        }

        authEventService.record(userId, AuditLogAction.LOGIN)

        // Only after every check above, so nobody can change the language of an account they can't sign in to
        request.lang?.let { userLanguageService.change(user, it) }

        return user.id?.let { id ->
            val accessToken = jwtService.generateAccessToken(id, user.role)
            val refreshToken = jwtService.generateRefreshToken(id, user.role)

            user.id?.let {
                storeRefreshToken(it, refreshToken)
            }

            ApiResponseWithData(
                data = AuthenticatedUserResponseDto(
                    user = user.toUserResponseDto(),
                    accessToken = accessToken,
                    refreshToken = refreshToken
                ),
                message = localized("auth.logged-in")
            )
        } ?: throw UserDoesNotExistException()
    }

    @Transactional
    fun refresh(token: String): ApiResponseWithData<AuthenticatedUserResponseDto>{
        if(!jwtService.validateRefreshToken(token)) throw InvalidTokenException()

        val userId = jwtService.getUserIdFromToken(token)
        val user = userRepository.findById(userId).orElseThrow{
            UserDoesNotExistException()
        }

        val hashed = hashToken(token)
        refreshTokenRepository.findByUserIdAndHashedToken(userId, hashed)
            ?: run {
                authEventService.record(
                    userId, AuditLogAction.SESSION_REFRESH, AuditLogOutcome.DENIED,
                    detail = "Refresh token already used or revoked"
                )
                throw InvalidTokenException()
            }

        if (user.role == UserRole.DOCTOR && user.doctor?.approved != true) {
            authEventService.record(
                userId, AuditLogAction.SESSION_REFRESH, AuditLogOutcome.DENIED, AuditFailureReason.DOCTOR_NOT_APPROVED
            )
            throw DoctorNotApprovedException()
        }

        refreshTokenRepository.deleteByUserIdAndHashedToken(userId, hashed)

        val newAccessToken = jwtService.generateAccessToken(userId, user.role)
        val newRefreshToken = jwtService.generateRefreshToken(userId, user.role)

        user.id?.let {
            storeRefreshToken(it, newRefreshToken)
        }

        return ApiResponseWithData(
            data = AuthenticatedUserResponseDto(
                user = user.toUserResponseDto(),
                accessToken = newAccessToken,
                refreshToken = newRefreshToken
            )
        )
    }

    @Transactional
    fun logout(): ApiResponse {
        val userId = userProvider.getCurrentUserId()
        refreshTokenRepository.deleteByUserId(userId)
        pushNotificationService.unregisterAllDevices(userId)
        authEventService.record(userId, AuditLogAction.LOGOUT)
        return ApiResponse(message = localized("auth.logged-out"))
    }

    private fun storeRefreshToken(userId: UserId, token: String){
        val hashed = hashToken(token)
        val expiresAt = Instant.now().plusMillis(jwtService.refreshTokenValidityMs)

        refreshTokenRepository.save(
            RefreshTokenEntity(
                userId = userId,
                hashedToken = hashed,
                expiresAt = expiresAt
            )
        )
    }

    private fun hashToken(token: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val hashBytes = digest.digest(token.encodeToByteArray())
        return Base64.getEncoder().encodeToString(hashBytes)
    }
}