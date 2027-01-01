package com.yehorsk.medicalplatformbackend.medical_records.service

import com.yehorsk.medicalplatformbackend.audit_logs.database.model.AuditLogAction
import com.yehorsk.medicalplatformbackend.audit_logs.database.model.AuditLogOutcome
import com.yehorsk.medicalplatformbackend.audit_logs.database.model.AuditSubject
import com.yehorsk.medicalplatformbackend.audit_logs.loggedInAs
import com.yehorsk.medicalplatformbackend.audit_logs.service.AuditLogService
import com.yehorsk.medicalplatformbackend.auth.database.entity.UserEntity
import com.yehorsk.medicalplatformbackend.auth.database.entity.UserRole
import com.yehorsk.medicalplatformbackend.export.service.ExportFixtures
import com.yehorsk.medicalplatformbackend.medical_card.database.repository.MedicalCardRepository
import com.yehorsk.medicalplatformbackend.medical_records.exceptions.types.InvalidMedicalRecordFilterException
import com.yehorsk.medicalplatformbackend.patient_doctor_access.database.entity.AccessStatus
import com.yehorsk.medicalplatformbackend.patient_doctor_access.exceptions.types.PatientNotFoundException
import org.mockito.Mockito.mock
import org.mockito.Mockito.verify
import org.mockito.Mockito.verifyNoInteractions
import org.mockito.Mockito.verifyNoMoreInteractions
import org.mockito.Mockito.`when`
import org.springframework.data.domain.Sort
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertSame

/** Decides whose records and files the search endpoints may list. */
class MedicalRecordListAccessTest {

    private val patient = ExportFixtures.user(UserRole.PATIENT, "patient")
    private val otherPatient = ExportFixtures.user(UserRole.PATIENT, "other-patient")
    private val card = ExportFixtures.card(patient)
    private val otherCard = ExportFixtures.card(otherPatient)

    private val audit = mock(AuditLogService::class.java)
    private val cards = mock(MedicalCardRepository::class.java).also {
        `when`(it.findMedicalCardEntityByPatientId(patient.id!!)).thenReturn(card)
        `when`(it.findMedicalCardEntityByPatientId(otherPatient.id!!)).thenReturn(otherCard)
    }

    private fun listAs(user: UserEntity, patientId: UUID?) =
        MedicalRecordListAccess(loggedInAs(user), cards, audit).forCurrentUser(patientId, AuditSubject.MEDICAL_RECORD, "medical records")

    private fun verifyDenied(user: UserEntity, detail: String) = verify(audit).record(
        user, if (user === patient) otherCard else card,
        AuditLogAction.READ, AuditSubject.MEDICAL_RECORD, AuditLogOutcome.DENIED, detail
    )

    @Test
    fun `patient always gets their own card`() {
        assertSame(card, listAs(patient, null).medicalCard)
        assertSame(card, listAs(patient, patient.id).medicalCard)
        verifyNoInteractions(audit)
    }

    @Test
    fun `another patient's list looks like an unknown patient, and the attempt is audited`() {
        assertFailsWith<PatientNotFoundException> { listAs(patient, otherPatient.id) }
        assertFailsWith<PatientNotFoundException> { listAs(patient, UUID.randomUUID()) }

        verifyDenied(patient, "Patient attempted to list another patient's medical records")
        verifyNoMoreInteractions(audit)
    }

    @Test
    fun `only a doctor with approved access gets the patient's card`() {
        AccessStatus.entries.forEach { status ->
            val doctor = ExportFixtures.user(UserRole.DOCTOR, status.name)
            ExportFixtures.grant(card, doctor, status)

            if (status == AccessStatus.APPROVED) {
                assertSame(card, listAs(doctor, patient.id).medicalCard)
            } else {
                assertFailsWith<PatientNotFoundException>(status.name) { listAs(doctor, patient.id) }
                verifyDenied(doctor, "Attempted to list patient medical records without approved access")
            }
        }
        verifyNoMoreInteractions(audit)
    }

    @Test
    fun `access to one patient does not open another patient's card`() {
        val doctor = ExportFixtures.user(UserRole.DOCTOR, "doctor")
        ExportFixtures.grant(otherCard, doctor, AccessStatus.APPROVED)

        assertFailsWith<PatientNotFoundException> { listAs(doctor, patient.id) }
        verifyDenied(doctor, "Attempted to list patient medical records without approved access")
    }

    @Test
    fun `doctor must name the patient, and an admin gets no records`() {
        assertFailsWith<InvalidMedicalRecordFilterException> { listAs(ExportFixtures.user(UserRole.DOCTOR, "doctor"), null) }
        assertFailsWith<PatientNotFoundException> { listAs(ExportFixtures.user(UserRole.ADMIN, "admin"), patient.id) }
    }

    @Test
    fun `a page is never larger than 50 records`() {
        val page = MedicalRecordListAccess.pageRequest(-1, 1_000_000, Sort.Direction.DESC)
        assertEquals(0 to 50, page.pageNumber to page.pageSize)
    }
}
