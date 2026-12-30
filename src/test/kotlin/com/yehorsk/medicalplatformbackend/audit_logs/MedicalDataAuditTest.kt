package com.yehorsk.medicalplatformbackend.audit_logs

import com.yehorsk.medicalplatformbackend.audit_logs.database.model.AuditSubject
import com.yehorsk.medicalplatformbackend.appointments.database.model.AppointmentEntity
import com.yehorsk.medicalplatformbackend.appointments.database.repository.AppointmentRepository
import com.yehorsk.medicalplatformbackend.appointments.exceptions.AppointmentNotFoundException
import com.yehorsk.medicalplatformbackend.audit_logs.database.model.AuditLogAction
import com.yehorsk.medicalplatformbackend.audit_logs.database.model.AuditLogOutcome
import com.yehorsk.medicalplatformbackend.audit_logs.service.AuditLogService
import com.yehorsk.medicalplatformbackend.auth.database.entity.UserEntity
import com.yehorsk.medicalplatformbackend.auth.database.entity.UserRole
import com.yehorsk.medicalplatformbackend.common.infra.EventPublisher
import com.yehorsk.medicalplatformbackend.medical_card.database.entity.BloodType
import com.yehorsk.medicalplatformbackend.medical_card.database.entity.Gender
import com.yehorsk.medicalplatformbackend.medical_card.database.entity.MedicalCardEntity
import com.yehorsk.medicalplatformbackend.medical_card.database.repository.MedicalCardRepository
import com.yehorsk.medicalplatformbackend.medical_card.service.MedicalCardService
import com.yehorsk.medicalplatformbackend.medical_card.service.dto.request.UpdateMedicalCardRequestDto
import com.yehorsk.medicalplatformbackend.medical_records.database.entity.MedicalRecordEntity
import com.yehorsk.medicalplatformbackend.medical_records.database.entity.MedicalRecordType
import com.yehorsk.medicalplatformbackend.medical_records.database.repository.MedicalRecordRepository
import com.yehorsk.medicalplatformbackend.medical_records.service.MedicalRecordAttachmentService
import com.yehorsk.medicalplatformbackend.medical_records.service.MedicalRecordListAccess
import com.yehorsk.medicalplatformbackend.medical_records.service.MedicalRecordService
import com.yehorsk.medicalplatformbackend.medical_records.service.dto.request.CreateMedicalRecordRequestDto
import com.yehorsk.medicalplatformbackend.patient_doctor_access.database.entity.AccessStatus
import com.yehorsk.medicalplatformbackend.patient_doctor_access.database.entity.PatientHasDoctorEntity
import org.mockito.ArgumentMatchers.any
import com.yehorsk.medicalplatformbackend.medical_records.database.repository.MedicalRecordVersionRepository
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.Mockito.verifyNoInteractions
import org.mockito.Mockito.verifyNoMoreInteractions
import org.mockito.Mockito.`when`
import java.time.Instant
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertFailsWith

class MedicalDataAuditTest {

    private val patient = auditUser(UserRole.PATIENT)
    private val doctor = auditUser(UserRole.DOCTOR)
    private val card = MedicalCardEntity(id = UUID.randomUUID(), patient = patient, gender = Gender.FEMALE)
    private val appointment = AppointmentEntity(id = UUID.randomUUID(), doctor = doctor, patient = patient, dateTime = Instant.now())
    private val recordId = UUID.randomUUID()

    private val audit = mock(AuditLogService::class.java)
    private val cards = mock(MedicalCardRepository::class.java).also {
        `when`(it.findMedicalCardEntityByPatientId(patient.id!!)).thenReturn(card)
        `when`(it.saveAndFlush(card)).thenReturn(card)
    }
    private val appointments = mock(AppointmentRepository::class.java).also {
        `when`(it.findByDoctorIdAndId(doctor.id!!, appointment.id!!)).thenReturn(appointment)
    }
    private val records = mock(MedicalRecordRepository::class.java).also {
        `when`(it.save(any(MedicalRecordEntity::class.java))).thenAnswer { call ->
            call.getArgument<MedicalRecordEntity>(0).also { record -> record.id = recordId }
        }
    }

    private val ownCard = MedicalCardService(cards, loggedInAs(patient), audit, mock(EventPublisher::class.java))

    private fun create(user: UserEntity, patientId: UUID) = MedicalRecordService(
        cards, records, appointments, loggedInAs(user),
        mock(MedicalRecordAttachmentService::class.java), audit, mock(MedicalRecordListAccess::class.java),
        mock(MedicalRecordVersionRepository::class.java)
    ).createMedicalRecord(
        CreateMedicalRecordRequestDto(appointment.id!!, patientId, "secret title", "secret diagnosis", type = MedicalRecordType.VISIT)
    )

    @Test
    fun `viewing own card is audited`() {
        ownCard.getMyMedicalCard()
        verify(audit).record(patient, card, AuditLogAction.READ, AuditSubject.MEDICAL_CARD, AuditLogOutcome.SUCCESS, "Viewed own medical card")
    }

    @Test
    fun `editing own card stores only the names of changed fields`() {
        ownCard.updateMyMedicalCard(
            UpdateMedicalCardRequestDto(bloodType = BloodType.A_POSITIVE, gender = Gender.FEMALE, insuranceNumber = "1234567890")
        )
        verify(audit).record(
            patient, card, AuditLogAction.UPDATE, AuditSubject.MEDICAL_CARD, AuditLogOutcome.SUCCESS,
            "Updated own medical card: bloodType, insuranceNumber"
        )
        verifyNoMoreInteractions(audit)
    }

    @Test
    fun `edit without changes is not logged as an update`() {
        ownCard.updateMyMedicalCard(UpdateMedicalCardRequestDto(gender = Gender.FEMALE))
        verifyNoInteractions(audit)
    }

    @Test
    fun `creating a record is audited without its content`() {
        card.doctors.add(
            PatientHasDoctorEntity(
                id = UUID.randomUUID(), medicalCard = card, doctor = doctor,
                status = AccessStatus.APPROVED, initiatedBy = UserRole.PATIENT
            )
        )
        create(doctor, patient.id!!)

        verify(audit).record(
            doctor, card, AuditLogAction.CREATE, AuditSubject.MEDICAL_RECORD, AuditLogOutcome.SUCCESS,
            "Created medical record $recordId with 0 attachment(s) and completed appointment ${appointment.id}"
        )
        verifyNoMoreInteractions(audit)
    }

    @Test
    fun `refused creation is audited for another doctor's appointment and for a wrong patient`() {
        val stranger = auditUser(UserRole.DOCTOR)
        val otherPatient = auditUser(UserRole.PATIENT)
        val detail = "Attempted to create a medical record for appointment ${appointment.id} without access"

        assertFailsWith<AppointmentNotFoundException> { create(stranger, patient.id!!) }
        assertFailsWith<AppointmentNotFoundException> { create(doctor, otherPatient.id!!) }

        audit.verifyEntry(stranger, patient, AuditLogAction.CREATE, AuditSubject.MEDICAL_RECORD, AuditLogOutcome.DENIED, detail)
        audit.verifyEntry(doctor, otherPatient, AuditLogAction.CREATE, AuditSubject.MEDICAL_RECORD, AuditLogOutcome.DENIED, detail)
        verify(records, never()).save(any(MedicalRecordEntity::class.java))
    }
}
