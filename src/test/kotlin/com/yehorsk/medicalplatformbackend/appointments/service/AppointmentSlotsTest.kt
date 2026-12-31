package com.yehorsk.medicalplatformbackend.appointments.service

import com.yehorsk.medicalplatformbackend.appointments.database.model.AppointmentEntity
import com.yehorsk.medicalplatformbackend.appointments.database.model.AppointmentStatus
import com.yehorsk.medicalplatformbackend.appointments.database.repository.AppointmentRepository
import com.yehorsk.medicalplatformbackend.appointments.exceptions.SlotNotAvailableException
import com.yehorsk.medicalplatformbackend.appointments.mappers.toInstantAtTime
import com.yehorsk.medicalplatformbackend.appointments.service.dto.request.CreateAppointmentRequestDto
import com.yehorsk.medicalplatformbackend.appointments.service.dto.request.RescheduleAppointmentRequestDto
import com.yehorsk.medicalplatformbackend.audit_logs.auditUser
import com.yehorsk.medicalplatformbackend.audit_logs.database.model.AuditLogAction
import com.yehorsk.medicalplatformbackend.audit_logs.database.model.AuditLogOutcome
import com.yehorsk.medicalplatformbackend.audit_logs.database.model.AuditSubject
import com.yehorsk.medicalplatformbackend.audit_logs.loggedInAs
import com.yehorsk.medicalplatformbackend.audit_logs.service.AuditLogService
import com.yehorsk.medicalplatformbackend.audit_logs.verifyEntry
import com.yehorsk.medicalplatformbackend.auth.database.entity.UserEntity
import com.yehorsk.medicalplatformbackend.auth.database.entity.UserRole
import com.yehorsk.medicalplatformbackend.common.infra.EventPublisher
import com.yehorsk.medicalplatformbackend.doctor.database.entity.DoctorEntity
import com.yehorsk.medicalplatformbackend.doctor.database.entity.DoctorScheduleEntity
import com.yehorsk.medicalplatformbackend.doctor.database.entity.WeekDay
import com.yehorsk.medicalplatformbackend.doctor.database.repository.DoctorRepository
import com.yehorsk.medicalplatformbackend.doctor.database.repository.DoctorScheduleRepository
import com.yehorsk.medicalplatformbackend.doctor.service.DoctorScheduleService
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
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class AppointmentSlotsTest {

    private val patient = auditUser(UserRole.PATIENT)
    private val doctorProfile = DoctorEntity(id = UUID.randomUUID(), licenseNumber = "L1", approved = true)
    private val doctor = auditUser(UserRole.DOCTOR).also { it.doctor = doctorProfile; doctorProfile.user = it }
    private val date = LocalDate.now().plusDays(7)
    private val weekDay = WeekDay.valueOf(date.dayOfWeek.name)
    private val schedule = DoctorScheduleEntity(
        doctor = doctorProfile, weekDay = weekDay, isWorkingDay = true,
        startTime = LocalTime.of(8, 0), endTime = LocalTime.of(12, 0),
        lunchStart = LocalTime.of(10, 0), lunchEnd = LocalTime.of(10, 30),
        slotDurationMinutes = 30, breakBetweenMinutes = 10
    )

    private val appointments = mock(AppointmentRepository::class.java).also { repo ->
        `when`(repo.saveAndFlush(any(AppointmentEntity::class.java))).thenAnswer { call ->
            call.getArgument<AppointmentEntity>(0).also { if (it.id == null) it.id = UUID.randomUUID() }
        }
    }
    private val doctors = mock(DoctorRepository::class.java).also {
        `when`(it.findDoctorEntityById(doctorProfile.id!!)).thenReturn(doctorProfile)
    }
    private val schedules = mock(DoctorScheduleRepository::class.java).also {
        `when`(it.findByDoctorIdAndWeekDay(doctorProfile.id!!, weekDay)).thenReturn(schedule)
    }
    private val audit = mock(AuditLogService::class.java)
    private val events = mock(EventPublisher::class.java)

    private fun service(user: UserEntity) = AppointmentService(
        appointments, doctors, loggedInAs(user), schedules, mock(MedicalCardRepository::class.java),
        mock(PatientHasDoctorRepository::class.java), events, audit, mock(MedicalRecordRepository::class.java)
    )

    private fun appointment(status: AppointmentStatus, time: LocalTime = LocalTime.of(8, 40)) = AppointmentEntity(
        id = UUID.randomUUID(), doctor = doctor, patient = patient, status = status, note = "old note",
        dateTime = date.toInstantAtTime(time)
    ).also {
        `when`(appointments.findByDoctorIdAndId(doctor.id!!, it.id!!)).thenReturn(it)
        `when`(appointments.findByPatientIdAndId(patient.id!!, it.id!!)).thenReturn(it)
    }

    private fun offeredTimes(vararg existing: AppointmentEntity): List<String> {
        `when`(
            appointments.findAppointmentsByDoctorAndDateRange(
                any(UUID::class.java) ?: UUID.randomUUID(),
                any(Instant::class.java) ?: Instant.now(),
                any(Instant::class.java) ?: Instant.now()
            )
        ).thenReturn(existing.toList())
        return DoctorScheduleService(schedules, loggedInAs(patient), appointments, doctors)
            .getAvailableTimesForDay(doctorProfile.id!!, date).data!!
    }

    private fun book(time: LocalTime) = service(patient).createAppointment(
        CreateAppointmentRequestDto(doctorId = doctorProfile.id!!, date = date, time = time, note = "")
    )

    @Test
    fun `every offered time can be booked and no other time can`() {
        val offered = offeredTimes()
        assertEquals(listOf("08:00", "08:40", "09:20", "10:40", "11:20"), offered)

        val bookable = (0 until 24 * 60 step 5)
            .map { LocalTime.of(it / 60, it % 60) }
            .filter { time -> runCatching { book(time) }.onFailure { assertEquals(SlotNotAvailableException::class, it::class) }.isSuccess }
        assertEquals(offered, bookable.map { it.toString() })
    }

    @Test
    fun `nothing can be booked on a day off`() {
        schedule.isWorkingDay = false
        assertFailsWith<SlotNotAvailableException> { book(LocalTime.of(8, 0)) }
    }

    @Test
    fun `the time of a cancelled or rejected appointment is offered again`() {
        val free = setOf(AppointmentStatus.CANCELLED, AppointmentStatus.REJECTED)
        AppointmentStatus.entries.forEach { status ->
            assertEquals(status in free, "08:40" in offeredTimes(appointment(status)), "$status")
        }
        assertEquals(
            false,
            "08:40" in offeredTimes(appointment(AppointmentStatus.CANCELLED), appointment(AppointmentStatus.PENDING))
        )
    }

    @Test
    fun `changing only the note saves and audits it without a new status or notification`() {
        listOf(patient, doctor).forEach { user ->
            val appointment = appointment(AppointmentStatus.CONFIRMED)
            service(user).rescheduleAppointment(
                appointment.id!!, RescheduleAppointmentRequestDto(date, LocalTime.of(8, 40), "new note ${user.role}")
            )

            assertEquals("new note ${user.role}", appointment.note)
            assertEquals(AppointmentStatus.CONFIRMED, appointment.status)
            verify(appointments).saveAndFlush(appointment)
            audit.verifyEntry(
                user, patient, AuditLogAction.UPDATE, AuditSubject.APPOINTMENT, AuditLogOutcome.SUCCESS,
                "Changed the note of appointment ${appointment.id}"
            )
        }
        verifyNoMoreInteractions(audit)
        verifyNoInteractions(events)
    }

    @Test
    fun `the note can change after the doctor changed the schedule`() {
        val appointment = appointment(AppointmentStatus.CONFIRMED, LocalTime.of(9, 0))
        service(patient).rescheduleAppointment(
            appointment.id!!, RescheduleAppointmentRequestDto(date, LocalTime.of(9, 0), "new note")
        )
        assertEquals("new note", appointment.note)
    }

    @Test
    fun `the same time with the same note or without one changes nothing`() {
        val appointment = appointment(AppointmentStatus.CONFIRMED)
        listOf("old note", null).forEach {
            service(patient).rescheduleAppointment(
                appointment.id!!, RescheduleAppointmentRequestDto(date, LocalTime.of(8, 40), it)
            )
        }
        assertEquals("old note", appointment.note)
        verify(appointments, never()).saveAndFlush(any(AppointmentEntity::class.java))
        verifyNoInteractions(audit, events)
    }
}
