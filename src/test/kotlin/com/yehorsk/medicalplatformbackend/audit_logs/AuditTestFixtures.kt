package com.yehorsk.medicalplatformbackend.audit_logs

import com.yehorsk.medicalplatformbackend.audit_logs.database.model.AuditSubject
import com.yehorsk.medicalplatformbackend.audit_logs.database.model.AuditLogAction
import com.yehorsk.medicalplatformbackend.audit_logs.database.model.AuditLogOutcome
import com.yehorsk.medicalplatformbackend.audit_logs.service.AuditLogService
import com.yehorsk.medicalplatformbackend.auth.database.entity.UserEntity
import com.yehorsk.medicalplatformbackend.auth.database.entity.UserRole
import com.yehorsk.medicalplatformbackend.common.security.CurrentUserProvider
import org.mockito.Mockito.mock
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import java.util.UUID

fun auditUser(role: UserRole) = UserEntity(
    id = UUID.randomUUID(), email = "$role@example.com", hashedPassword = "x",
    firstName = "Secretname", lastName = "Doe", role = role
)

fun loggedInAs(user: UserEntity): CurrentUserProvider = mock(CurrentUserProvider::class.java).also {
    `when`(it.getCurrentUserEntity()).thenReturn(user)
    `when`(it.getCurrentUserId()).thenReturn(user.id!!)
}

fun AuditLogService.verifyEntry(
    user: UserEntity, patient: UserEntity, action: AuditLogAction, subject: AuditSubject, outcome: AuditLogOutcome, detail: String
) = verify(this).recordForPatient(user.id!!, patient.id!!, action, subject, outcome, detail)
