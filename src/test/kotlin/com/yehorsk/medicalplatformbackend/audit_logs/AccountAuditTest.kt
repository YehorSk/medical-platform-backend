package com.yehorsk.medicalplatformbackend.audit_logs

import com.yehorsk.medicalplatformbackend.auth.service.UserLanguageService
import com.yehorsk.medicalplatformbackend.audit_logs.database.model.AuditSubject
import com.yehorsk.medicalplatformbackend.audit_logs.database.model.AuditLogAction
import com.yehorsk.medicalplatformbackend.audit_logs.database.model.AuditLogEntity
import com.yehorsk.medicalplatformbackend.audit_logs.database.model.AuditLogOutcome
import com.yehorsk.medicalplatformbackend.audit_logs.database.repository.AuditLogRepository
import com.yehorsk.medicalplatformbackend.audit_logs.service.AuditClientResolver
import com.yehorsk.medicalplatformbackend.audit_logs.service.AuditLogService
import com.yehorsk.medicalplatformbackend.audit_logs.service.AuthEventService
import com.yehorsk.medicalplatformbackend.auth.database.entity.UserRole
import com.yehorsk.medicalplatformbackend.auth.database.repository.RefreshTokenRepository
import com.yehorsk.medicalplatformbackend.auth.database.repository.UserRepository
import com.yehorsk.medicalplatformbackend.auth.exceptions.types.InvalidTokenException
import com.yehorsk.medicalplatformbackend.auth.service.AuthService
import com.yehorsk.medicalplatformbackend.auth.service.EmailVerificationService
import com.yehorsk.medicalplatformbackend.common.util.JwtService
import com.yehorsk.medicalplatformbackend.common.util.PasswordEncoder
import com.yehorsk.medicalplatformbackend.auth.service.PasswordPolicy
import com.yehorsk.medicalplatformbackend.auth.service.TermsService
import com.yehorsk.medicalplatformbackend.chat.database.repository.ConversationRepository
import com.yehorsk.medicalplatformbackend.common.api.config.IpResolver
import com.yehorsk.medicalplatformbackend.common.infra.EventPublisher
import com.yehorsk.medicalplatformbackend.doctor.database.entity.DoctorEntity
import com.yehorsk.medicalplatformbackend.doctor.database.entity.SpecializationEntity
import com.yehorsk.medicalplatformbackend.doctor.database.repository.DoctorRepository
import com.yehorsk.medicalplatformbackend.doctor.database.repository.SpecializationRepository
import com.yehorsk.medicalplatformbackend.doctor.service.DoctorService
import com.yehorsk.medicalplatformbackend.doctor.service.SpecializationService
import com.yehorsk.medicalplatformbackend.doctor.service.dto.request.ChangeDoctorApprovalStatusDto
import com.yehorsk.medicalplatformbackend.doctor.service.dto.request.CreateSpecializationRequestDto
import com.yehorsk.medicalplatformbackend.medical_card.database.repository.MedicalCardRepository
import com.yehorsk.medicalplatformbackend.notification.service.PushNotificationService
import com.yehorsk.medicalplatformbackend.patient_doctor_access.database.repository.PatientHasDoctorRepository
import org.junit.jupiter.api.AfterEach
import org.mockito.ArgumentCaptor
import org.mockito.ArgumentMatchers.any
import org.mockito.Mockito.mock
import org.mockito.Mockito.verify
import org.mockito.Mockito.verifyNoMoreInteractions
import org.mockito.Mockito.`when`
import org.springframework.mock.web.MockHttpServletRequest
import org.springframework.web.context.request.RequestContextHolder
import org.springframework.web.context.request.ServletRequestAttributes
import java.util.Optional
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class AccountAuditTest {

    private val admin = auditUser(UserRole.ADMIN)
    private val patient = auditUser(UserRole.PATIENT)
    private val audit = mock(AuthEventService::class.java)

    @AfterEach
    fun clearRequest() = RequestContextHolder.resetRequestAttributes()

    @Test
    fun `reused or revoked refresh token is audited without the token`() {
        val jwt = mock(JwtService::class.java).also {
            `when`(it.validateRefreshToken("secret-token")).thenReturn(true)
            `when`(it.getUserIdFromToken("secret-token")).thenReturn(patient.id!!)
        }
        val users = mock(UserRepository::class.java).also {
            `when`(it.findById(patient.id!!)).thenReturn(Optional.of(patient))
        }
        val service = AuthService(
            jwt, users, mock(DoctorRepository::class.java), mock(MedicalCardRepository::class.java), PasswordEncoder(),
            mock(RefreshTokenRepository::class.java), loggedInAs(patient), mock(EmailVerificationService::class.java),
            mock(EventPublisher::class.java), mock(PushNotificationService::class.java), audit,
            PasswordPolicy(emptySet()), mock(TermsService::class.java), mock(UserLanguageService::class.java)
        )

        assertFailsWith<InvalidTokenException> { service.refresh("secret-token") }

        verify(audit).record(
            patient.id!!, AuditLogAction.SESSION_REFRESH, AuditLogOutcome.DENIED, null, "Refresh token already used or revoked"
        )
    }

    @Test
    fun `approving a doctor and withdrawing approval are audited`() {
        val doctor = DoctorEntity(id = UUID.randomUUID(), licenseNumber = "L1")
        val service = DoctorService(
            mock(DoctorRepository::class.java).also { `when`(it.findDoctorEntityById(doctor.id!!)).thenReturn(doctor) },
            mock(SpecializationRepository::class.java), mock(PatientHasDoctorRepository::class.java),
            loggedInAs(admin), mock(ConversationRepository::class.java), audit
        )

        service.changeDoctorApprovalStatus(ChangeDoctorApprovalStatusDto(doctor.id!!, true))
        service.changeDoctorApprovalStatus(ChangeDoctorApprovalStatusDto(doctor.id!!, false))

        verify(audit).recordAfterCommit(admin.id!!, AuditLogAction.UPDATE, "Approved doctor ${doctor.id}")
        verify(audit).recordAfterCommit(admin.id!!, AuditLogAction.UPDATE, "Withdrew approval of doctor ${doctor.id}")
    }

    @Test
    fun `specialization changes are audited`() {
        val entity = SpecializationEntity(id = UUID.randomUUID(), name = "Old")
        val id = entity.id!!
        val service = SpecializationService(
            mock(SpecializationRepository::class.java).also {
                `when`(it.save(any(SpecializationEntity::class.java))).thenReturn(entity)
                `when`(it.findSpecializationEntitiesById(id)).thenReturn(entity)
            },
            audit, loggedInAs(admin)
        )

        service.create(CreateSpecializationRequestDto("Old"))
        service.update(id, CreateSpecializationRequestDto("New"))
        service.delete(id)

        verify(audit).recordAfterCommit(admin.id!!, AuditLogAction.CREATE, "Created specialization $id")
        verify(audit).recordAfterCommit(admin.id!!, AuditLogAction.UPDATE, "Updated specialization $id")
        verify(audit).recordAfterCommit(admin.id!!, AuditLogAction.DELETE, "Deleted specialization $id")
        verifyNoMoreInteractions(audit)
    }

    @Test
    fun `patient data entries keep the IP address and device, and are saved even without a card`() {
        val logs = mock(AuditLogRepository::class.java)
        RequestContextHolder.setRequestAttributes(ServletRequestAttributes(MockHttpServletRequest().apply {
            remoteAddr = "10.1.2.3"
            addHeader("User-Agent", "a".repeat(600))
        }))

        AuditLogService(logs, mock(MedicalCardRepository::class.java), AuditClientResolver(IpResolver()))
            .recordForPatient(admin.id!!, patient.id!!, AuditLogAction.READ, AuditSubject.APPOINTMENT, AuditLogOutcome.DENIED, "detail")

        val saved = ArgumentCaptor.forClass(AuditLogEntity::class.java)
        verify(logs).save(saved.capture())
        assertEquals("10.1.2.3", saved.value.ipAddress)
        assertEquals(AuditLogEntity.MAX_USER_AGENT_LENGTH, saved.value.userAgent?.length)
        assertEquals(AuditSubject.APPOINTMENT, saved.value.subject)
        assertNull(saved.value.medicalCardId)
    }
}
