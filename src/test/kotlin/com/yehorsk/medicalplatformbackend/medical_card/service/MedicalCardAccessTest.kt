package com.yehorsk.medicalplatformbackend.medical_card.service

import com.yehorsk.medicalplatformbackend.audit_logs.database.model.AuditLogAction
import com.yehorsk.medicalplatformbackend.audit_logs.database.model.AuditLogOutcome
import com.yehorsk.medicalplatformbackend.audit_logs.database.model.AuditSubject
import com.yehorsk.medicalplatformbackend.audit_logs.loggedInAs
import com.yehorsk.medicalplatformbackend.audit_logs.service.AuditLogService
import com.yehorsk.medicalplatformbackend.auth.database.entity.UserEntity
import com.yehorsk.medicalplatformbackend.auth.database.entity.UserRole
import com.yehorsk.medicalplatformbackend.common.domain.events.audit.AuditLogEvent
import com.yehorsk.medicalplatformbackend.common.infra.EventPublisher
import com.yehorsk.medicalplatformbackend.export.service.ExportFixtures
import com.yehorsk.medicalplatformbackend.medical_card.database.repository.MedicalCardRepository
import com.yehorsk.medicalplatformbackend.patient_doctor_access.database.entity.AccessStatus
import com.yehorsk.medicalplatformbackend.patient_doctor_access.exceptions.types.PatientNotFoundException
import org.mockito.Mockito.mock
import org.mockito.Mockito.verify
import org.mockito.Mockito.verifyNoInteractions
import org.mockito.Mockito.verifyNoMoreInteractions
import org.mockito.Mockito.`when`
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class MedicalCardAccessTest {

    private val patient = ExportFixtures.user(UserRole.PATIENT, "patient")
    private val card = ExportFixtures.card(patient)

    private val audit = mock(AuditLogService::class.java)
    private val events = mock(EventPublisher::class.java)
    private val cards = mock(MedicalCardRepository::class.java).also {
        `when`(it.findMedicalCardEntityByPatientId(patient.id!!)).thenReturn(card)
    }

    private fun openAs(user: UserEntity, patientId: UUID = patient.id!!) =
        MedicalCardService(cards, loggedInAs(user), audit, events).getMedicalCardByPatientId(patientId)

    private fun verifyAudit(user: UserEntity, outcome: AuditLogOutcome, detail: String) =
        verify(audit).record(user, card, AuditLogAction.READ, AuditSubject.MEDICAL_CARD, outcome, detail)

    @Test
    fun `doctor with approved access opens the card, which is audited and announced by IDs`() {
        val doctor = ExportFixtures.user(UserRole.DOCTOR, "doctor")
        ExportFixtures.grant(card, doctor, AccessStatus.APPROVED)

        assertEquals(card.id, openAs(doctor).id)

        verifyAudit(doctor, AuditLogOutcome.SUCCESS, "Doctor accessed patient medical card")
        verify(events).publishAfterCommit(AuditLogEvent.MedicalCardAccessed(patientId = patient.id!!, doctorId = doctor.id!!))
        verifyNoMoreInteractions(audit, events)
    }

    @Test
    fun `doctor without approved access is refused and audited`() {
        (AccessStatus.entries - AccessStatus.APPROVED).forEach { status ->
            val doctor = ExportFixtures.user(UserRole.DOCTOR, status.name)
            ExportFixtures.grant(card, doctor, status)

            assertFailsWith<PatientNotFoundException>(status.name) { openAs(doctor) }
            verifyAudit(
                doctor, AuditLogOutcome.DENIED,
                "Doctor attempted to access patient medical card without approved access (access status is $status)"
            )
        }

        val stranger = ExportFixtures.user(UserRole.DOCTOR, "stranger")
        assertFailsWith<PatientNotFoundException> { openAs(stranger) }
        verifyAudit(
            stranger, AuditLogOutcome.DENIED,
            "Doctor attempted to access patient medical card without approved access (no access request)"
        )
        verifyNoMoreInteractions(audit)
        verifyNoInteractions(events)
    }

    @Test
    fun `patients and admins can't open a card by patient ID`() {
        listOf(UserRole.PATIENT, UserRole.ADMIN).forEach { role ->
            val user = ExportFixtures.user(role, role.name)
            assertFailsWith<PatientNotFoundException> { openAs(user) }
            verifyAudit(user, AuditLogOutcome.DENIED, "User with role $role attempted to access patient medical card")
        }
        verifyNoInteractions(events)
    }

    @Test
    fun `an unknown patient is refused like a card without access`() {
        assertFailsWith<PatientNotFoundException> { openAs(ExportFixtures.user(UserRole.DOCTOR, "doctor"), UUID.randomUUID()) }
        verifyNoInteractions(audit, events)
    }
}
