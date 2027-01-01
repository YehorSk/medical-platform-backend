package com.yehorsk.medicalplatformbackend.doctor.service

import com.yehorsk.medicalplatformbackend.common.i18n.localized
import com.yehorsk.medicalplatformbackend.common.domain.type.DoctorId
import com.yehorsk.medicalplatformbackend.common.domain.type.UserId
import com.yehorsk.medicalplatformbackend.appointments.database.model.AppointmentStatus
import com.yehorsk.medicalplatformbackend.common.security.CurrentUserProvider
import com.yehorsk.medicalplatformbackend.doctor.database.entity.DoctorEntity
import com.yehorsk.medicalplatformbackend.doctor.database.entity.DoctorScheduleEntity
import com.yehorsk.medicalplatformbackend.appointments.database.repository.AppointmentRepository
import com.yehorsk.medicalplatformbackend.appointments.exceptions.SlotNotAvailableException
import com.yehorsk.medicalplatformbackend.appointments.service.AppointmentService
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import com.yehorsk.medicalplatformbackend.doctor.database.repository.DoctorScheduleRepository
import com.yehorsk.medicalplatformbackend.common.service.dto.ApiResponse
import com.yehorsk.medicalplatformbackend.common.service.dto.ApiResponseWithData
import com.yehorsk.medicalplatformbackend.doctor.database.entity.WeekDay
import com.yehorsk.medicalplatformbackend.doctor.database.repository.DoctorRepository
import com.yehorsk.medicalplatformbackend.doctor.service.dto.DayScheduleDto
import com.yehorsk.medicalplatformbackend.doctor.exceptions.types.DoctorDoesNotExistException
import com.yehorsk.medicalplatformbackend.doctor.exceptions.types.InvalidScheduleException
import com.yehorsk.medicalplatformbackend.doctor.exceptions.types.ScheduleConflictsWithAppointmentsException
import com.yehorsk.medicalplatformbackend.doctor.mappers.toDoctorResponseDto
import com.yehorsk.medicalplatformbackend.doctor.service.dto.request.UpdateScheduleRequestDto
import com.yehorsk.medicalplatformbackend.doctor.service.dto.response.DayScheduleResponseDto
import com.yehorsk.medicalplatformbackend.doctor.service.dto.response.DoctorScheduleResponseDto
import com.yehorsk.medicalplatformbackend.doctor.service.mappers.toDayScheduleResponseDto
import org.springframework.security.access.prepost.PreAuthorize
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Instant

@Service
class DoctorScheduleService(
    private val doctorScheduleRepository: DoctorScheduleRepository,
    private val currentUserProvider: CurrentUserProvider,
    private val appointmentRepository: AppointmentRepository,
    private val doctorRepository: DoctorRepository
) {

    @Transactional
    @PreAuthorize("hasRole('ROLE_DOCTOR')")
    fun updateSchedule(request: UpdateScheduleRequestDto): ApiResponse {

        val user = currentUserProvider.getCurrentUserEntity()
        val doctor = user.doctor
            ?: throw DoctorDoesNotExistException()

        ScheduleRules.validate(request.schedules)
        ensureNoConflictsWithUpcomingAppointments(user.id!!, request.schedules)

        doctorScheduleRepository.deleteAllByDoctorId(doctor.id!!)

        val newSchedules = request.schedules
            .filter { it.isWorkingDay }
            .map { dto ->
                DoctorScheduleEntity(
                    weekDay = dto.weekday,
                    startTime = dto.startTime!!,
                    endTime = dto.endTime!!,
                    lunchStart = dto.lunchStart,
                    lunchEnd = dto.lunchEnd,
                    slotDurationMinutes = dto.slotDurationMinutes ?: ScheduleRules.DEFAULT_SLOT_DURATION_MINUTES,
                    breakBetweenMinutes = dto.breakBetweenMinutes ?: ScheduleRules.DEFAULT_BREAK_BETWEEN_MINUTES,
                    isWorkingDay = true,
                    doctor = doctor
                )
            }

        doctorScheduleRepository.saveAll(newSchedules)

        return ApiResponse(message = localized("doctor.schedule-updated"))
    }

    @Transactional
    fun getSchedule(doctorId: DoctorId): ApiResponseWithData<DoctorScheduleResponseDto> {
        val doctor = doctorRepository.findDoctorEntityById(doctorId)?.takeIf { it.approved }
            ?: throw DoctorDoesNotExistException()
        return scheduleOf(doctor)
    }

    @Transactional
    @PreAuthorize("hasRole('ROLE_DOCTOR')")
    fun getMySchedule(): ApiResponseWithData<DoctorScheduleResponseDto> {
        val doctor = currentUserProvider.getCurrentUserEntity().doctor
            ?: throw DoctorDoesNotExistException()
        // Also before approval, so the schedule can be prepared
        return scheduleOf(doctor)
    }

    private fun scheduleOf(doctor: DoctorEntity): ApiResponseWithData<DoctorScheduleResponseDto> {
        val schedules = doctorScheduleRepository.findAllByDoctorId(doctor.id!!)

        return ApiResponseWithData(
            data = DoctorScheduleResponseDto(doctor.toDoctorResponseDto(), schedules.map { it.toDayScheduleResponseDto() })
        )
    }

    private fun ensureNoConflictsWithUpcomingAppointments(doctorUserId: UserId, schedules: List<DayScheduleDto>) {
        val upcomingTimes = appointmentRepository
            .findUpcomingAppointmentsByDoctorId(doctorUserId, Instant.now())
            .filter { it.status == AppointmentStatus.PENDING || it.status == AppointmentStatus.CONFIRMED }
            .map { it.dateTime.atZone(ZoneId.systemDefault()).toLocalDateTime() }

        val conflicts = ScheduleRules.findConflicts(schedules, upcomingTimes)
        if (conflicts.isNotEmpty()) {
            throw ScheduleConflictsWithAppointmentsException(conflicts.size)
        }
    }

    @Transactional
    fun getAvailableWorkingDaysForMonth(doctorId: DoctorId, month: Int): ApiResponseWithData<List<DayScheduleResponseDto>> {
        doctorRepository.findDoctorEntityById(doctorId) ?: throw DoctorDoesNotExistException()

        if (month !in 1..12) {
            throw InvalidScheduleException(localized("error.schedule.invalid-month"))
        }

        val schedules = doctorScheduleRepository.findAllByDoctorId(doctorId)
        val working = schedules.filter { it.isWorkingDay }

        return ApiResponseWithData(
            data = working.map { it.toDayScheduleResponseDto() }
        )
    }

    @Transactional
    fun getAvailableTimesForDay(doctorId: DoctorId, date: LocalDate): ApiResponseWithData<List<String>> {
        val doctor = doctorRepository.findDoctorEntityById(doctorId)
            ?: throw DoctorDoesNotExistException()

        val weekDay = date.dayOfWeek.name.let { WeekDay.valueOf(it) }

        val schedule = doctorScheduleRepository.findByDoctorIdAndWeekDay(doctor.id!!, weekDay)
            ?: throw SlotNotAvailableException()

        if (!schedule.isWorkingDay) {
            throw SlotNotAvailableException()
        }

        val slots = ScheduleRules.slotsFor(schedule)

        val startOfDay = date.atStartOfDay(ZoneId.systemDefault()).toInstant()
        val endOfDay = date.atTime(LocalTime.MAX).atZone(ZoneId.systemDefault()).toInstant()

        val appointments = appointmentRepository.findAppointmentsByDoctorAndDateRange(doctor.id!!, startOfDay, endOfDay)
        val takenTimes = appointments
            .filterNot { it.status == AppointmentStatus.CANCELLED || it.status == AppointmentStatus.REJECTED }
            .map { it.dateTime.atZone(ZoneId.systemDefault()).toLocalTime() }
            .toSet()

        val cutoffInstant = Instant.now().plus(AppointmentService.AppointmentConstants.BOOKING_BUFFER)

        val formatter = DateTimeFormatter.ofPattern("HH:mm")
        val available = slots
            .filter { it !in takenTimes }
            .filter { slot ->
                val slotInstant = date.atTime(slot).atZone(ZoneId.systemDefault()).toInstant()
                slotInstant > cutoffInstant
            }
            .map { it.format(formatter) }

        return ApiResponseWithData(data = available)
    }

}