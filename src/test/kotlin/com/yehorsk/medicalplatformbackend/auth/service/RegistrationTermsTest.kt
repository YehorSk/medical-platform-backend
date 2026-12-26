package com.yehorsk.medicalplatformbackend.auth.service

import com.yehorsk.medicalplatformbackend.audit_logs.database.model.AuditLogAction
import com.yehorsk.medicalplatformbackend.audit_logs.service.AuthEventService
import com.yehorsk.medicalplatformbackend.auth.database.entity.UserEntity
import com.yehorsk.medicalplatformbackend.auth.database.repository.RefreshTokenRepository
import com.yehorsk.medicalplatformbackend.auth.database.repository.UserRepository
import com.yehorsk.medicalplatformbackend.auth.service.dto.request.RegisterRequestDto
import com.yehorsk.medicalplatformbackend.common.infra.EventPublisher
import com.yehorsk.medicalplatformbackend.common.security.CurrentUserProvider
import com.yehorsk.medicalplatformbackend.common.util.JwtService
import com.yehorsk.medicalplatformbackend.common.util.PasswordEncoder
import com.yehorsk.medicalplatformbackend.doctor.database.repository.DoctorRepository
import com.yehorsk.medicalplatformbackend.medical_card.database.repository.MedicalCardRepository
import com.yehorsk.medicalplatformbackend.notification.service.PushNotificationService
import jakarta.validation.Validation
import org.mockito.ArgumentMatchers.any
import org.mockito.Mockito.mock
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class RegistrationTermsTest {

    private val email = "jane@example.com"
    private val password = "Tr1cky-Horse-Battery!"
    private val userId = UUID.randomUUID()
    private var saved: UserEntity? = null

    private val audit = mock(AuthEventService::class.java)
    private val users = mock(UserRepository::class.java).also {
        `when`(it.save(any(UserEntity::class.java))).thenAnswer { call ->
            call.getArgument<UserEntity>(0).also { user ->
                user.id = userId
                saved = user
            }
        }
    }
    private val verification = mock(EmailVerificationService::class.java).also {
        `when`(it.generateVerificationToken(email)).thenReturn("token" to UserEntity(email = email, hashedPassword = "x", firstName = "Jane", lastName = "Doe"))
    }

    private val service = AuthService(
        jwtService = mock(JwtService::class.java),
        userRepository = users,
        doctorRepository = mock(DoctorRepository::class.java),
        medicalCardRepository = mock(MedicalCardRepository::class.java),
        passwordEncoder = PasswordEncoder(),
        refreshTokenRepository = mock(RefreshTokenRepository::class.java),
        userProvider = mock(CurrentUserProvider::class.java),
        emailVerificationService = verification,
        eventPublisher = mock(EventPublisher::class.java),
        pushNotificationService = mock(PushNotificationService::class.java),
        authEventService = audit,
        passwordPolicy = PasswordPolicy(emptySet()),
        termsService = TermsService(users, audit, "1.0"),
        userLanguageService = UserLanguageService(users, audit)
    )

    private fun request(role: String, accepted: Boolean) = RegisterRequestDto(
        email = email, password = password, passwordConfirm = password,
        firstName = "Jane", lastName = "Doe", phone = "123", role = role,
        licenseNumber = if (role.equals("DOCTOR", ignoreCase = true)) "L-1" else null,
        termsAccepted = accepted
    )

    private fun invalidFields(request: RegisterRequestDto) =
        Validation.buildDefaultValidatorFactory().use { factory ->
            factory.validator.validate(request).map { it.propertyPath.toString() }
        }

    @Test
    fun `terms are required for patients and doctors`() {
        listOf("PATIENT", "DOCTOR").forEach { role ->
            assertEquals(emptyList(), invalidFields(request(role, accepted = true)))
            assertEquals(listOf("termsAccepted"), invalidFields(request(role, accepted = false)))
        }
    }

    @Test
    fun `registration stores and audits acceptance`() {
        service.register(request("PATIENT", accepted = true))

        assertNotNull(assertNotNull(saved).termsAcceptedAt)
        verify(audit).record(userId, AuditLogAction.TERMS_ACCEPTED, detail = "version=1.0")
    }

    @Test
    fun `existing user can accept later and repeating it keeps the first timestamp`() {
        val terms = TermsService(users, audit, "1.0")
        val existing = UserEntity(email = email, hashedPassword = "x", firstName = "Jane", lastName = "Doe")

        assertTrue(terms.markAccepted(existing))
        val first = assertNotNull(existing.termsAcceptedAt)
        assertFalse(terms.markAccepted(existing))
        assertEquals(first, existing.termsAcceptedAt)
    }
}
