package com.yehorsk.medicalplatformbackend.appointments.service

import com.yehorsk.medicalplatformbackend.appointments.database.model.AppointmentEntity
import com.yehorsk.medicalplatformbackend.appointments.database.repository.AppointmentRepository
import com.yehorsk.medicalplatformbackend.appointments.service.dto.response.DoctorAppointmentResponseDto
import com.yehorsk.medicalplatformbackend.appointments.service.dto.response.PatientAppointmentResponseDto
import com.yehorsk.medicalplatformbackend.audit_logs.auditUser
import com.yehorsk.medicalplatformbackend.audit_logs.loggedInAs
import com.yehorsk.medicalplatformbackend.audit_logs.service.AuditLogService
import com.yehorsk.medicalplatformbackend.auth.database.entity.UserEntity
import com.yehorsk.medicalplatformbackend.auth.database.entity.UserRole
import com.yehorsk.medicalplatformbackend.common.infra.EventPublisher
import com.yehorsk.medicalplatformbackend.doctor.database.entity.DoctorEntity
import com.yehorsk.medicalplatformbackend.doctor.database.repository.DoctorRepository
import com.yehorsk.medicalplatformbackend.doctor.database.repository.DoctorScheduleRepository
import com.yehorsk.medicalplatformbackend.export.service.ExportFixtures
import com.yehorsk.medicalplatformbackend.medical_card.database.repository.MedicalCardRepository
import com.yehorsk.medicalplatformbackend.medical_records.database.repository.MedicalRecordRepository
import com.yehorsk.medicalplatformbackend.patient_doctor_access.database.entity.AccessStatus
import com.yehorsk.medicalplatformbackend.patient_doctor_access.database.repository.PatientHasDoctorRepository
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import java.time.Instant
import java.util.Optional
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class AppointmentDetailsRecordIdTest {

    private val id = UUID.randomUUID()
    private val patient = auditUser(UserRole.PATIENT)
    private val doctor = auditUser(UserRole.DOCTOR).also {
        it.doctor = DoctorEntity(id = UUID.randomUUID(), licenseNumber = "L1", approved = true, user = it)
    }
    private val card = ExportFixtures.card(patient)
    private val record = ExportFixtures.record(card, doctor)

    private val appointments = mock(AppointmentRepository::class.java).also {
        `when`(it.findById(id)).thenReturn(
            Optional.of(AppointmentEntity(id = id, doctor = doctor, patient = patient, note = "", dateTime = Instant.now()))
        )
    }
    private val records = mock(MedicalRecordRepository::class.java)

    private fun service(user: UserEntity) = AppointmentService(
        appointments, mock(DoctorRepository::class.java), loggedInAs(user), mock(DoctorScheduleRepository::class.java),
        mock(MedicalCardRepository::class.java), mock(PatientHasDoctorRepository::class.java),
        mock(EventPublisher::class.java), mock(AuditLogService::class.java), records
    )

    private fun recordIdForPatient() =
        (service(patient).getAppointmentById(id) as PatientAppointmentResponseDto).medicalRecordId

    private fun recordIdForDoctor() =
        (service(doctor).getAppointmentById(id) as DoctorAppointmentResponseDto).medicalRecordId

    private fun linkRecord() {
        `when`(records.findByAppointmentId(id)).thenReturn(record)
    }

    @Test
    fun `patient gets the linked record id`() {
        linkRecord()
        assertEquals(record.id, recordIdForPatient())
    }

    @Test
    fun `record id is null when no record is linked`() {
        ExportFixtures.grant(card, doctor, AccessStatus.APPROVED)
        assertNull(recordIdForPatient())
        assertNull(recordIdForDoctor())
    }

    @Test
    fun `doctor with approved access gets the linked record id`() {
        linkRecord()
        ExportFixtures.grant(card, doctor, AccessStatus.APPROVED)
        assertEquals(record.id, recordIdForDoctor())
    }

    @Test
    fun `doctor with revoked access does not get the record id`() {
        linkRecord()
        ExportFixtures.grant(card, doctor, AccessStatus.REVOKED)
        assertNull(recordIdForDoctor())
    }

    @Test
    fun `doctor who never had access does not get the record id`() {
        linkRecord()
        assertNull(recordIdForDoctor())
    }
}
