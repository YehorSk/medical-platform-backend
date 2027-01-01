package com.yehorsk.medicalplatformbackend.user.service

import com.yehorsk.medicalplatformbackend.audit_logs.database.model.AuditLogAction
import com.yehorsk.medicalplatformbackend.audit_logs.loggedInAs
import com.yehorsk.medicalplatformbackend.audit_logs.service.AuthEventService
import com.yehorsk.medicalplatformbackend.auth.database.entity.UserEntity
import com.yehorsk.medicalplatformbackend.auth.database.entity.UserRole
import com.yehorsk.medicalplatformbackend.auth.database.repository.UserRepository
import com.yehorsk.medicalplatformbackend.auth.service.PasswordPolicy
import com.yehorsk.medicalplatformbackend.auth.service.PasswordResetService
import com.yehorsk.medicalplatformbackend.auth.service.SessionService
import com.yehorsk.medicalplatformbackend.auth.service.TermsService
import com.yehorsk.medicalplatformbackend.auth.service.UserLanguageService
import com.yehorsk.medicalplatformbackend.common.infra.EventPublisher
import com.yehorsk.medicalplatformbackend.common.util.PasswordEncoder
import com.yehorsk.medicalplatformbackend.export.service.ExportFixtures
import com.yehorsk.medicalplatformbackend.user.service.dto.request.UpdateUserRequestDto
import org.mockito.Mockito.mock
import org.mockito.Mockito.verify
import org.mockito.Mockito.verifyNoMoreInteractions
import org.mockito.Mockito.`when`
import tools.jackson.databind.json.JsonMapper
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class UserProfileTest {

    private val user: UserEntity = ExportFixtures.user(UserRole.PATIENT, "patient").also {
        it.hashedPassword = "stored-password-hash"
        it.phone = "+421900000001"
        it.address = "Old street 1"
    }

    private val audit = mock(AuthEventService::class.java)
    private val service = UserService(
        userProvider = loggedInAs(user),
        userRepository = mock(UserRepository::class.java).also {
            `when`(it.findUserEntityById(user.id!!)).thenReturn(user)
            `when`(it.save(user)).thenReturn(user)
        },
        passwordEncoder = PasswordEncoder(),
        sessionService = mock(SessionService::class.java),
        authEventService = audit,
        passwordPolicy = PasswordPolicy(emptySet()),
        passwordResetService = mock(PasswordResetService::class.java),
        eventPublisher = mock(EventPublisher::class.java),
        termsService = mock(TermsService::class.java),
        userLanguageService = mock(UserLanguageService::class.java),
    )

    @Test
    fun `a profile edit changes the signed-in user and audits only the field names`() {
        service.updateUserData(
            UpdateUserRequestDto(firstName = "Changed", lastName = user.lastName, phone = "+421900000002")
        )

        assertEquals("Changed", user.firstName)
        assertEquals("+421900000002", user.phone)
        verify(audit).record(
            userId = user.id!!, action = AuditLogAction.PROFILE_UPDATED, detail = "changedFields=firstName,phone"
        )
        verifyNoMoreInteractions(audit)
    }

    @Test
    fun `fields left out of the request keep their value`() {
        service.updateUserData(UpdateUserRequestDto(firstName = user.firstName, lastName = user.lastName))
        assertEquals("+421900000001", user.phone)
        assertEquals("Old street 1", user.address)
    }

    @Test
    fun `the profile never contains the password hash`() {
        val json = JsonMapper.builder().findAndAddModules().build().writeValueAsString(service.me().data)
        assertFalse("password" in json.lowercase(), json)
    }
}
