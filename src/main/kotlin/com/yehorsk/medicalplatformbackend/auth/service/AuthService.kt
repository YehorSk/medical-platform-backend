package com.yehorsk.medicalplatformbackend.auth.service

import com.yehorsk.medicalplatformbackend.auth.database.entity.UserLang
import com.yehorsk.medicalplatformbackend.common.i18n.localized
import com.yehorsk.medicalplatformbackend.audit_logs.database.model.AuditLogOutcome
import com.yehorsk.medicalplatformbackend.audit_logs.database.model.AuditLogAction
import com.yehorsk.medicalplatformbackend.audit_logs.database.model.AuditFailureReason
import com.yehorsk.medicalplatformbackend.audit_logs.service.AuthEventService
import com.yehorsk.medicalplatformbackend.common.security.CurrentUserProvider
import com.yehorsk.medicalplatformbackend.common.util.JwtService
import com.yehorsk.medicalplatformbackend.common.util.PasswordEncoder
import com.yehorsk.medicalplatformbackend.doctor.database.entity.DoctorEntity
import com.yehorsk.medicalplatformbackend.doctor.database.repository.DoctorRepository
import com.yehorsk.medicalplatformbackend.doctor.exceptions.types.DoctorAlreadyExistException
import com.yehorsk.medicalplatformbackend.doctor.exceptions.types.DoctorNotApprovedException
import com.yehorsk.medicalplatformbackend.medical_card.database.entity.MedicalCardEntity
import com.yehorsk.medicalplatformbackend.auth.database.entity.UserEntity
import com.yehorsk.medicalplatformbackend.auth.database.entity.UserRole
import com.yehorsk.medicalplatformbackend.auth.database.repository.UserRepository
import com.yehorsk.medicalplatformbackend.auth.exceptions.types.EmailNotVerifiedException
import com.yehorsk.medicalplatformbackend.auth.exceptions.types.InvalidCredentialsException
import com.yehorsk.medicalplatformbackend.auth.exceptions.types.InvalidTokenException
import com.yehorsk.medicalplatformbackend.auth.exceptions.types.UserAlreadyExistException
import com.yehorsk.medicalplatformbackend.auth.exceptions.types.UserDoesNotExistException
import com.yehorsk.medicalplatformbackend.auth.service.dto.request.LoginRequestDto
import com.yehorsk.medicalplatformbackend.auth.service.dto.request.RegisterRequestDto
import com.yehorsk.medicalplatformbackend.auth.service.dto.response.AuthenticatedUserResponseDto
import com.yehorsk.medicalplatformbackend.auth.service.dto.response.SessionResponseDto
import com.yehorsk.medicalplatformbackend.auth.service.mappers.toUserResponseDto
import com.yehorsk.medicalplatformbackend.auth.service.mappers.toUserRole
import com.yehorsk.medicalplatformbackend.common.domain.events.user.UserEvent
import com.yehorsk.medicalplatformbackend.common.domain.type.SessionId
import com.yehorsk.medicalplatformbackend.common.infra.EventPublisher
import com.yehorsk.medicalplatformbackend.common.service.dto.ApiResponse
import com.yehorsk.medicalplatformbackend.common.service.dto.ApiResponseWithData
import com.yehorsk.medicalplatformbackend.medical_card.database.repository.MedicalCardRepository
import jakarta.transaction.Transactional
import org.springframework.stereotype.Service

@Service
class AuthService(
    private val jwtService: JwtService,
    private val userRepository: UserRepository,
    private val doctorRepository: DoctorRepository,
    private val medicalCardRepository: MedicalCardRepository,
    private val passwordEncoder: PasswordEncoder,
    private val sessionService: SessionService,
    private val userProvider: CurrentUserProvider,
    private val emailVerificationService: EmailVerificationService,
    private val eventPublisher: EventPublisher,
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
        if (user.role == UserRole.PATIENT) {
            request.gender?.let { medicalCard.gender = it }
        }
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

        val tokens = sessionService.start(user, request.deviceId, request.deviceName)

        return ApiResponseWithData(
            data = authenticated(user, tokens),
            message = localized("auth.logged-in")
        )
    }

    // Not transactional: a session ended because of a reused token must stay ended when this throws
    fun refresh(token: String): ApiResponseWithData<AuthenticatedUserResponseDto>{
        if(!jwtService.validateRefreshToken(token)) throw InvalidTokenException()

        val userId = jwtService.getUserIdFromToken(token)
        val user = userRepository.findById(userId).orElseThrow{
            UserDoesNotExistException()
        }

        // Before the session check: withdrawing approval ends the sessions, and the client should learn the reason
        if (user.role == UserRole.DOCTOR && user.doctor?.approved != true) {
            authEventService.record(
                userId, AuditLogAction.SESSION_REFRESH, AuditLogOutcome.DENIED, AuditFailureReason.DOCTOR_NOT_APPROVED
            )
            throw DoctorNotApprovedException()
        }

        val tokens = sessionService.refresh(user, token) ?: throw InvalidTokenException()
        return ApiResponseWithData(data = authenticated(user, tokens))
    }

    /** Ends only the session this request was made with. */
    @Transactional
    fun logout(): ApiResponse {
        val userId = userProvider.getCurrentUserId()
        sessionService.logout(userProvider.getCurrentSessionId(), userId)
        authEventService.record(userId, AuditLogAction.LOGOUT)
        return ApiResponse(message = localized("auth.logged-out"))
    }

    fun sessions(): ApiResponseWithData<List<SessionResponseDto>> =
        ApiResponseWithData(sessionService.list(userProvider.getCurrentUserId(), userProvider.getCurrentSessionId()))

    fun endSession(sessionId: SessionId): ApiResponse {
        sessionService.endOne(sessionId, userProvider.getCurrentUserId())
        return ApiResponse(message = localized("auth.session.ended"))
    }

    fun endOtherSessions(): ApiResponse {
        sessionService.endOthers(userProvider.getCurrentUserId(), userProvider.getCurrentSessionId())
        return ApiResponse(message = localized("auth.sessions.others-ended"))
    }

    private fun authenticated(user: UserEntity, tokens: SessionTokens) = AuthenticatedUserResponseDto(
        user = user.toUserResponseDto(),
        accessToken = tokens.accessToken,
        refreshToken = tokens.refreshToken
    )
}
