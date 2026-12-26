package com.yehorsk.medicalplatformbackend.audit_logs

import com.yehorsk.medicalplatformbackend.audit_logs.database.model.AuditSubject
import com.yehorsk.medicalplatformbackend.appointments.database.model.AppointmentEntity
import com.yehorsk.medicalplatformbackend.appointments.database.model.AppointmentStatus
import com.yehorsk.medicalplatformbackend.appointments.database.repository.AppointmentRepository
import com.yehorsk.medicalplatformbackend.appointments.exceptions.AppointmentNotFoundException
import com.yehorsk.medicalplatformbackend.appointments.exceptions.UnauthorizedException
import com.yehorsk.medicalplatformbackend.appointments.service.AppointmentService
import com.yehorsk.medicalplatformbackend.appointments.service.dto.request.CreateAppointmentRequestDto
import com.yehorsk.medicalplatformbackend.appointments.service.dto.request.RescheduleAppointmentRequestDto
import com.yehorsk.medicalplatformbackend.appointments.service.dto.request.UpdateAppointmentStatusRequestDto
import com.yehorsk.medicalplatformbackend.audit_logs.database.model.AuditLogAction
import com.yehorsk.medicalplatformbackend.audit_logs.database.model.AuditLogOutcome
import com.yehorsk.medicalplatformbackend.audit_logs.service.AuditLogService
import com.yehorsk.medicalplatformbackend.auth.database.entity.UserEntity
import com.yehorsk.medicalplatformbackend.auth.database.entity.UserRole
import com.yehorsk.medicalplatformbackend.common.infra.EventPublisher
import com.yehorsk.medicalplatformbackend.doctor.database.entity.DoctorEntity
import com.yehorsk.medicalplatformbackend.doctor.database.entity.DoctorScheduleEntity
import com.yehorsk.medicalplatformbackend.doctor.database.entity.WeekDay
import com.yehorsk.medicalplatformbackend.doctor.database.repository.DoctorRepository
import com.yehorsk.medicalplatformbackend.doctor.database.repository.DoctorScheduleRepository
import com.yehorsk.medicalplatformbackend.medical_card.database.repository.MedicalCardRepository
import com.yehorsk.medicalplatformbackend.medical_records.database.repository.MedicalRecordRepository
import com.yehorsk.medicalplatformbackend.patient_doctor_access.database.repository.PatientHasDoctorRepository
import org.mockito.ArgumentMatchers.any
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.Mockito.verifyNoInteractions
import org.mockito.Mockito.verifyNoMoreInteractions
import org.mockito.Mockito.`when`
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.util.Optional
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class AppointmentAuditTest {

    private val patient = auditUser(UserRole.PATIENT)
    private val doctorProfile = DoctorEntity(id = UUID.randomUUID(), licenseNumber = "L1", approved = true)
    private val doctor = auditUser(UserRole.DOCTOR).also { it.doctor = doctorProfile; doctorProfile.user = it }
    private val stranger = auditUser(UserRole.DOCTOR)
    private val id = UUID.randomUUID()
    private val date = LocalDate.now().plusDays(7)
    private val appointment = AppointmentEntity(
        id = id, doctor = doctor, patient = patient, note = "secret note", dateTime = Instant.now().plusSeconds(86_400)
    )

    private val audit = mock(AuditLogService::class.java)
    private val appointments = mock(AppointmentRepository::class.java).also { repo ->
        `when`(repo.findById(id)).thenReturn(Optional.of(appointment))
        `when`(repo.findByDoctorIdAndId(doctor.id!!, id)).thenReturn(appointment)
        `when`(repo.findByPatientIdAndId(patient.id!!, id)).thenReturn(appointment)
        `when`(repo.findPatientIdById(id)).thenReturn(patient.id)
        `when`(repo.saveAndFlush(any(AppointmentEntity::class.java))).thenAnswer { call ->
            call.getArgument<AppointmentEntity>(0).also { if (it.id == null) it.id = id }
        }
    }

    private fun service(user: UserEntity) = AppointmentService(
        appointments,
        mock(DoctorRepository::class.java).also {
            `when`(it.findDoctorEntityById(doctorProfile.id!!)).thenReturn(doctorProfile)
        },
        loggedInAs(user),
        mock(DoctorScheduleRepository::class.java).also {
            `when`(it.findByDoctorIdAndWeekDay(doctorProfile.id!!, WeekDay.valueOf(date.dayOfWeek.name))).thenReturn(
                DoctorScheduleEntity(
                    doctor = doctorProfile, weekDay = WeekDay.valueOf(date.dayOfWeek.name), isWorkingDay = true,
                    startTime = LocalTime.of(8, 0), endTime = LocalTime.of(16, 0), slotDurationMinutes = 30
                )
            )
        },
        mock(MedicalCardRepository::class.java), mock(PatientHasDoctorRepository::class.java),
        mock(EventPublisher::class.java), audit, mock(MedicalRecordRepository::class.java)
    )

    private fun verifyOnly(user: UserEntity, action: AuditLogAction, outcome: AuditLogOutcome, detail: String) {
        audit.verifyEntry(user, patient, action, AuditSubject.APPOINTMENT, outcome, detail)
        verifyNoMoreInteractions(audit)
    }

    @Test
    fun `booking is audited`() {
        service(patient).createAppointment(
            CreateAppointmentRequestDto(doctorId = doctorProfile.id!!, date = date, time = LocalTime.of(9, 0), note = "secret note")
        )
        verifyOnly(patient, AuditLogAction.CREATE, AuditLogOutcome.SUCCESS, "Booked appointment $id")
    }

    @Test
    fun `rescheduling is audited`() {
        service(patient).rescheduleAppointment(id, RescheduleAppointmentRequestDto(date = date, time = LocalTime.of(9, 0)))
        verifyOnly(patient, AuditLogAction.UPDATE, AuditLogOutcome.SUCCESS, "Rescheduled appointment $id")
    }

    @Test
    fun `cancelling is audited`() {
        service(patient).cancelAppointment(id)
        verifyOnly(patient, AuditLogAction.UPDATE, AuditLogOutcome.SUCCESS, "Cancelled appointment $id")
    }

    @Test
    fun `status change is audited`() {
        service(doctor).updateAppointmentStatus(UpdateAppointmentStatusRequestDto(id, AppointmentStatus.CONFIRMED, "secret note"))
        verifyOnly(doctor, AuditLogAction.UPDATE, AuditLogOutcome.SUCCESS, "Changed appointment $id to CONFIRMED")
    }

    @Test
    fun `opening is audited for the doctor but not for the patient`() {
        service(patient).getAppointmentById(id)
        verifyNoInteractions(audit)

        service(doctor).getAppointmentById(id)
        verifyOnly(doctor, AuditLogAction.READ, AuditLogOutcome.SUCCESS, "Opened appointment $id")
    }

    @Test
    fun `every refused attempt is audited and changes nothing`() {
        val service = service(stranger)
        assertFailsWith<UnauthorizedException> { service.getAppointmentById(id) }
        assertFailsWith<UnauthorizedException> { service.cancelAppointment(id) }
        assertFailsWith<AppointmentNotFoundException> {
            service.rescheduleAppointment(id, RescheduleAppointmentRequestDto(date = date, time = LocalTime.of(9, 0)))
        }
        assertFailsWith<AppointmentNotFoundException> {
            service.updateAppointmentStatus(UpdateAppointmentStatusRequestDto(id, AppointmentStatus.CONFIRMED))
        }

        audit.verifyEntry(stranger, patient, AuditLogAction.READ, AuditSubject.APPOINTMENT, AuditLogOutcome.DENIED, "Attempted to open appointment $id without access")
        listOf("cancel", "reschedule", "change the status of").forEach {
            audit.verifyEntry(stranger, patient, AuditLogAction.UPDATE, AuditSubject.APPOINTMENT, AuditLogOutcome.DENIED, "Attempted to $it appointment $id without access")
        }
        verifyNoMoreInteractions(audit)
        assertEquals(AppointmentStatus.PENDING, appointment.status)
        verify(appointments, never()).saveAndFlush(any(AppointmentEntity::class.java))
    }
}
