package com.yehorsk.medicalplatformbackend.appointments.service

import com.yehorsk.medicalplatformbackend.audit_logs.database.model.AuditSubject
import com.yehorsk.medicalplatformbackend.common.domain.type.UserId
import com.yehorsk.medicalplatformbackend.audit_logs.database.model.AuditLogAction
import com.yehorsk.medicalplatformbackend.audit_logs.database.model.AuditLogOutcome
import com.yehorsk.medicalplatformbackend.audit_logs.service.AuditLogService
import com.yehorsk.medicalplatformbackend.appointments.database.model.AppointmentEntity
import com.yehorsk.medicalplatformbackend.appointments.database.model.AppointmentStatus
import com.yehorsk.medicalplatformbackend.appointments.database.repository.AppointmentRepository
import com.yehorsk.medicalplatformbackend.appointments.exceptions.AppointmentNotFoundException
import com.yehorsk.medicalplatformbackend.appointments.database.repository.specification.AppointmentSpecification
import com.yehorsk.medicalplatformbackend.appointments.exceptions.InvalidAppointmentDateTimeException
import com.yehorsk.medicalplatformbackend.appointments.exceptions.InvalidAppointmentFilterException
import com.yehorsk.medicalplatformbackend.appointments.service.dto.request.GetAppointmentsWithFilterDto
import com.yehorsk.medicalplatformbackend.auth.service.dto.response.PagedResponseDto
import org.springframework.data.domain.Pageable
import org.springframework.data.domain.Sort
import com.yehorsk.medicalplatformbackend.appointments.exceptions.InvalidAppointmentStatusException
import com.yehorsk.medicalplatformbackend.appointments.exceptions.InvalidAppointmentStatusTransitionException
import com.yehorsk.medicalplatformbackend.appointments.exceptions.SlotAlreadyBookedException
import com.yehorsk.medicalplatformbackend.appointments.exceptions.SlotNotAvailableException
import com.yehorsk.medicalplatformbackend.appointments.exceptions.UnauthorizedException
import com.yehorsk.medicalplatformbackend.appointments.mappers.toAdminAppointmentResponseDto
import com.yehorsk.medicalplatformbackend.appointments.mappers.toDoctorAppointmentResponseDto
import com.yehorsk.medicalplatformbackend.appointments.mappers.toInstantAtTime
import com.yehorsk.medicalplatformbackend.appointments.mappers.toPatientAppointmentResponseDto
import com.yehorsk.medicalplatformbackend.appointments.service.dto.request.CreateAppointmentRequestDto
import com.yehorsk.medicalplatformbackend.appointments.service.dto.request.RescheduleAppointmentRequestDto
import com.yehorsk.medicalplatformbackend.appointments.exceptions.InvalidAppointmentRequestException
import com.yehorsk.medicalplatformbackend.appointments.service.dto.request.UpdateAppointmentStatusRequestDto
import com.yehorsk.medicalplatformbackend.appointments.service.dto.response.AppointmentResponseDto
import com.yehorsk.medicalplatformbackend.auth.database.entity.UserEntity
import com.yehorsk.medicalplatformbackend.auth.database.entity.UserRole
import com.yehorsk.medicalplatformbackend.common.domain.type.AppointmentId
import com.yehorsk.medicalplatformbackend.common.domain.type.DoctorId
import com.yehorsk.medicalplatformbackend.common.domain.events.appointment.AppointmentEvent
import com.yehorsk.medicalplatformbackend.common.infra.EventPublisher
import com.yehorsk.medicalplatformbackend.common.security.CurrentUserProvider
import com.yehorsk.medicalplatformbackend.doctor.database.entity.WeekDay
import com.yehorsk.medicalplatformbackend.doctor.database.repository.DoctorRepository
import com.yehorsk.medicalplatformbackend.medical_card.database.repository.MedicalCardRepository
import com.yehorsk.medicalplatformbackend.medical_records.database.repository.MedicalRecordRepository
import com.yehorsk.medicalplatformbackend.medical_records.service.canBeViewedBy
import com.yehorsk.medicalplatformbackend.patient_doctor_access.database.repository.PatientHasDoctorRepository
import com.yehorsk.medicalplatformbackend.patient_doctor_access.database.entity.AccessStatus
import com.yehorsk.medicalplatformbackend.doctor.database.repository.DoctorScheduleRepository
import com.yehorsk.medicalplatformbackend.patient_doctor_access.exceptions.types.DoctorNotFoundException
import jakarta.transaction.Transactional
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.security.access.prepost.PreAuthorize
import org.springframework.stereotype.Service
import org.slf4j.LoggerFactory
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime

@Service
class AppointmentService(
    private val appointmentRepository: AppointmentRepository,
    private val doctorRepository: DoctorRepository,
    private val currentUserProvider: CurrentUserProvider,
    private val doctorScheduleRepository: DoctorScheduleRepository,
    private val medicalCardRepository: MedicalCardRepository,
    private val patientHasDoctorRepository: PatientHasDoctorRepository,
    private val eventPublisher: EventPublisher,
    private val auditLogService: AuditLogService,
    private val medicalRecordRepository: MedicalRecordRepository
) {

    object AppointmentConstants {
        val BOOKING_BUFFER: Duration = Duration.ofMinutes(5)
    }

    private val logger = LoggerFactory.getLogger(AppointmentService::class.java)

    @Transactional
    @PreAuthorize("hasRole('ROLE_PATIENT')")
    fun createAppointment(request: CreateAppointmentRequestDto): AppointmentResponseDto {
        // Rescheduling moved to rescheduleAppointment; reject old clients instead of creating a second booking
        if (request.appointmentId != null) {
            throw InvalidAppointmentRequestException()
        }

        val currentUser = currentUserProvider.getCurrentUserEntity()
        val doctor = doctorRepository.findDoctorEntityById(request.doctorId)
            ?: throw DoctorNotFoundException()

        val dateTime = request.date.toInstantAtTime(request.time)
        validateFutureDateTime(dateTime)
        validateSlotIsWithinSchedule(request.doctorId, request.date, request.time)

        val newAppointment = AppointmentEntity(
            doctor = doctor.user!!,
            patient = currentUser,
            status = AppointmentStatus.PENDING,
            note = request.note,
            dateTime = dateTime
        )

        try {
            appointmentRepository.saveAndFlush(newAppointment)
        } catch (_: DataIntegrityViolationException) {
            logger.warn("Slot already booked for doctorId={}, dateTime={}", request.doctorId, dateTime)
            throw SlotAlreadyBookedException()
        }
        audit(currentUser, newAppointment, AuditLogAction.CREATE, "Booked appointment ${newAppointment.id}")

        eventPublisher.publishAfterCommit(
            AppointmentEvent.Requested(
                appointmentId = newAppointment.id!!,
                dateTime = newAppointment.dateTime,
                doctorId = newAppointment.doctor.id!!,
                patientName = newAppointment.patient.fullName()
            )
        )

        return newAppointment.toPatientAppointmentResponseDto()
    }

    @Transactional
    @PreAuthorize("hasRole('ROLE_DOCTOR') or hasRole('ROLE_PATIENT')")
    fun rescheduleAppointment(
        appointmentId: AppointmentId,
        request: RescheduleAppointmentRequestDto
    ): AppointmentResponseDto {
        val currentUser = currentUserProvider.getCurrentUserEntity()
        val currentUserId = currentUser.id!!

        val appointment = when (currentUser.role) {
            UserRole.DOCTOR -> appointmentRepository.findByDoctorIdAndId(currentUserId, appointmentId)
            UserRole.PATIENT -> appointmentRepository.findByPatientIdAndId(currentUserId, appointmentId)
            UserRole.ADMIN -> null
        } ?: run {
            appointmentRepository.findPatientIdById(appointmentId)
                ?.let { auditDenied(currentUser, it, AuditLogAction.UPDATE, "reschedule", appointmentId) }
            throw AppointmentNotFoundException()
        }

        if (appointment.status != AppointmentStatus.PENDING && appointment.status != AppointmentStatus.CONFIRMED) {
            throw InvalidAppointmentStatusException()
        }

        val dateTime = request.date.toInstantAtTime(request.time)
        validateFutureDateTime(dateTime)

        val doctorId = appointment.doctor.doctor?.id ?: throw DoctorNotFoundException()
        validateSlotIsWithinSchedule(doctorId, request.date, request.time)

        if (dateTime == appointment.dateTime) {
            return appointment.toResponseFor(currentUser)
        }

        appointment.dateTime = dateTime
        appointment.reminderSentAt = null
        request.note?.let { appointment.note = it }
        appointment.status = if (currentUser.role == UserRole.DOCTOR) {
            AppointmentStatus.CONFIRMED
        } else {
            AppointmentStatus.PENDING
        }

        val saved = try {
            appointmentRepository.saveAndFlush(appointment)
        } catch (_: DataIntegrityViolationException) {
            logger.warn("Slot already booked for doctorId={}, dateTime={}", doctorId, dateTime)
            throw SlotAlreadyBookedException()
        }

        audit(currentUser, saved, AuditLogAction.UPDATE, "Rescheduled appointment ${saved.id}")

        val event = if (currentUser.role == UserRole.DOCTOR) {
            AppointmentEvent.RescheduledByDoctor(
                appointmentId = saved.id!!,
                dateTime = saved.dateTime,
                patientId = saved.patient.id!!,
                doctorName = saved.doctor.fullName()
            )
        } else {
            AppointmentEvent.Rescheduled(
                appointmentId = saved.id!!,
                dateTime = saved.dateTime,
                doctorId = saved.doctor.id!!,
                patientName = saved.patient.fullName()
            )
        }
        eventPublisher.publishAfterCommit(event)

        logger.info("Appointment {} rescheduled by user {}", saved.id, currentUserId)
        return saved.toResponseFor(currentUser)
    }

    @Transactional
    @PreAuthorize("hasRole('ROLE_DOCTOR') or hasRole('ROLE_PATIENT')")
    fun cancelAppointment(appointmentId: AppointmentId): AppointmentResponseDto {
        val currentUser = currentUserProvider.getCurrentUserEntity()

        val appointment = appointmentRepository.findById(appointmentId)
            .orElseThrow { AppointmentNotFoundException() }

        val isDoctor = appointment.doctor.id == currentUser.id
        val isPatient = appointment.patient.id == currentUser.id

        if (!isDoctor && !isPatient) {
            auditDenied(currentUser, appointment.patient.id!!, AuditLogAction.UPDATE, "cancel", appointmentId)
            throw UnauthorizedException()
        }

        try {
            appointment.cancel()
        } catch (_: IllegalStateException) {
            throw InvalidAppointmentStatusException()
        }

        appointmentRepository.saveAndFlush(appointment)
        audit(currentUser, appointment, AuditLogAction.UPDATE, "Cancelled appointment $appointmentId")

        eventPublisher.publishAfterCommit(
            AppointmentEvent.Cancelled(
                appointmentId = appointment.id!!,
                dateTime = appointment.dateTime,
                recipientId = if (isDoctor) appointment.patient.id!! else appointment.doctor.id!!,
                cancelledByName = currentUser.fullName()
            )
        )

        return when (currentUser.role) {

            UserRole.DOCTOR -> {
                val med = getMedicalCardForDoctorView(appointment.patient.id!!, currentUser.id!!)
                appointment.toDoctorAppointmentResponseDto(med)
            }

            UserRole.PATIENT -> appointment.toPatientAppointmentResponseDto()

            UserRole.ADMIN -> appointment.toAdminAppointmentResponseDto()
        }
    }

    @Transactional
    @PreAuthorize("hasRole('ROLE_DOCTOR')")
    fun updateAppointmentStatus(request: UpdateAppointmentStatusRequestDto): AppointmentResponseDto {
        val currentUser = currentUserProvider.getCurrentUserEntity()

        val appointment = appointmentRepository.findByDoctorIdAndId(currentUser.id!!, request.appointmentId)
            ?: run {
                appointmentRepository.findPatientIdById(request.appointmentId)?.let {
                    auditDenied(currentUser, it, AuditLogAction.UPDATE, "change the status of", request.appointmentId)
                }
                throw AppointmentNotFoundException()
            }

        validateStatusTransition(appointment.status, request.status)

        appointment.status = request.status
        if (request.note.isNotEmpty()) {
            appointment.note = request.note
        }

        val saved = appointmentRepository.saveAndFlush(appointment)
        audit(currentUser, saved, AuditLogAction.UPDATE, "Changed appointment ${saved.id} to ${saved.status}")
        publishStatusChangedEvent(saved)

        val med = getMedicalCardForDoctorView(saved.patient.id!!, currentUser.id!!)
        return saved.toDoctorAppointmentResponseDto(med)
    }

    @Transactional
    @PreAuthorize("isAuthenticated()")
    fun getMyAppointments(
        request: GetAppointmentsWithFilterDto = GetAppointmentsWithFilterDto(),
        pageable: Pageable = Pageable.unpaged(Sort.by(request.sortDirection, "dateTime"))
    ): PagedResponseDto<AppointmentResponseDto> {
        if (request.from != null && request.to != null && request.from.isAfter(request.to)) {
            throw InvalidAppointmentFilterException()
        }

        val currentUser = currentUserProvider.getCurrentUserEntity()
        val spec = AppointmentSpecification.buildDynamicSpecification(request, currentUser)
        val result = appointmentRepository.findAll(spec, pageable)

        val content = result.content.map { ap ->
            when (currentUser.role) {
                UserRole.DOCTOR -> {
                    val med = getMedicalCardForDoctorView(ap.patient.id!!, currentUser.id!!)
                    ap.toDoctorAppointmentResponseDto(med)
                }
                UserRole.PATIENT -> ap.toPatientAppointmentResponseDto()
                UserRole.ADMIN -> ap.toAdminAppointmentResponseDto()
            }
        }

        return if (pageable.isPaged) {
            PagedResponseDto(
                content = content,
                page = result.number,
                size = result.size,
                hasNext = result.hasNext(),
                totalElements = result.totalElements,
                totalPages = result.totalPages
            )
        } else {
            PagedResponseDto(
                content = content,
                page = 0,
                size = content.size,
                hasNext = false,
                totalElements = content.size.toLong(),
                totalPages = 1
            )
        }
    }

    @Transactional
    @PreAuthorize("isAuthenticated()")
    fun getAppointmentById(appointmentId: AppointmentId): AppointmentResponseDto {
        val appointment = appointmentRepository.findById(appointmentId)
            .orElseThrow { AppointmentNotFoundException() }

        val currentUser = currentUserProvider.getCurrentUserEntity()
        val isDoctor = appointment.doctor.id == currentUser.id
        val isPatient = appointment.patient.id == currentUser.id

        if (!isDoctor && !isPatient) {
            auditDenied(currentUser, appointment.patient.id!!, AuditLogAction.READ, "open", appointmentId)
            throw UnauthorizedException()
        }
        // Patients opening their own appointment are not audited
        if (isDoctor) audit(currentUser, appointment, AuditLogAction.READ, "Opened appointment $appointmentId")

        // Hidden when the user could not open the record, e.g. a doctor whose access was revoked
        val medicalRecordId = medicalRecordRepository.findByAppointmentId(appointmentId)
            ?.takeIf { it.canBeViewedBy(currentUser.id!!) }
            ?.id

        return when (currentUser.role) {

            UserRole.DOCTOR -> {
                val med = getMedicalCardForDoctorView(appointment.patient.id!!, currentUser.id!!)
                appointment.toDoctorAppointmentResponseDto(med, medicalRecordId)
            }

            UserRole.PATIENT -> appointment.toPatientAppointmentResponseDto(medicalRecordId)

            UserRole.ADMIN -> appointment.toAdminAppointmentResponseDto()
        }
    }

    @Transactional
    @PreAuthorize("isAuthenticated()")
    fun getUpcomingAppointments(): List<AppointmentResponseDto> {
        val currentUser = currentUserProvider.getCurrentUserEntity()
        return appointmentRepository
            .findUpcomingAppointmentsByPatientId(currentUser.id!!, Instant.now())
            .map { ap ->
                val med = getMedicalCardForDoctorView(ap.patient.id!!, currentUser.id!!)
                ap.toDoctorAppointmentResponseDto(med)
            }
    }

    private fun audit(user: UserEntity, appointment: AppointmentEntity, action: AuditLogAction, detail: String) =
        auditLogService.recordForPatient(
            user.id!!, appointment.patient.id!!, action, AuditSubject.APPOINTMENT, AuditLogOutcome.SUCCESS, detail
        )

    private fun auditDenied(
        user: UserEntity,
        patientId: UserId,
        action: AuditLogAction,
        attempt: String,
        appointmentId: AppointmentId
    ) = auditLogService.recordForPatient(
        user.id!!, patientId, action, AuditSubject.APPOINTMENT, AuditLogOutcome.DENIED,
        "Attempted to $attempt appointment $appointmentId without access"
    )

    private fun publishStatusChangedEvent(appointment: AppointmentEntity) {
        val appointmentId = appointment.id!!
        val patientId = appointment.patient.id!!
        val doctorName = appointment.doctor.fullName()

        val event = when (appointment.status) {
            AppointmentStatus.CONFIRMED ->
                AppointmentEvent.Confirmed(appointmentId, appointment.dateTime, patientId, doctorName)
            AppointmentStatus.REJECTED ->
                AppointmentEvent.Rejected(appointmentId, appointment.dateTime, patientId, doctorName)
            AppointmentStatus.CANCELLED ->
                AppointmentEvent.Cancelled(appointmentId, appointment.dateTime, patientId, doctorName)
            AppointmentStatus.PENDING,
            AppointmentStatus.COMPLETED -> return
        }

        eventPublisher.publishAfterCommit(event)
    }

    private fun UserEntity.fullName() = "$firstName $lastName"

    private fun AppointmentEntity.toResponseFor(currentUser: UserEntity): AppointmentResponseDto =
        when (currentUser.role) {
            UserRole.DOCTOR -> {
                val med = getMedicalCardForDoctorView(patient.id!!, currentUser.id!!)
                toDoctorAppointmentResponseDto(med)
            }
            UserRole.PATIENT -> toPatientAppointmentResponseDto()
            UserRole.ADMIN -> toAdminAppointmentResponseDto()
        }

    private fun validateFutureDateTime(dateTime: Instant) {
        if (dateTime <= Instant.now().plus(AppointmentConstants.BOOKING_BUFFER)) {
            throw InvalidAppointmentDateTimeException()
        }
    }

    private fun getMedicalCardForDoctorView(patientId: com.yehorsk.medicalplatformbackend.common.domain.type.UserId, doctorId: com.yehorsk.medicalplatformbackend.common.domain.type.UserId): com.yehorsk.medicalplatformbackend.medical_card.database.entity.MedicalCardEntity? {
        val medicalCard = medicalCardRepository.findMedicalCardEntityByPatientId(patientId) ?: return null

        val relation = patientHasDoctorRepository.getRelation(patientId, doctorId) ?: return null
        if (relation.status != AccessStatus.APPROVED) return null

        return medicalCard
    }

    private fun validateStatusTransition(currentStatus: AppointmentStatus, newStatus: AppointmentStatus) {
        val validTransitions = mapOf(
            AppointmentStatus.PENDING to listOf(
                AppointmentStatus.CONFIRMED,
                AppointmentStatus.REJECTED,
                AppointmentStatus.CANCELLED
            ),
            AppointmentStatus.CONFIRMED to listOf(AppointmentStatus.CANCELLED, AppointmentStatus.COMPLETED),
            AppointmentStatus.REJECTED to listOf(),
            AppointmentStatus.CANCELLED to listOf()
        )

        val allowedTransitions = validTransitions[currentStatus] ?: emptyList()
        if (newStatus !in allowedTransitions) {
            throw InvalidAppointmentStatusTransitionException()
        }
    }

    private fun validateSlotIsWithinSchedule(doctorId: DoctorId, date: LocalDate, time: LocalTime) {
        logger.debug("Validating slot for doctorId={}, date={}, time={}", doctorId, date, time)

        val weekDay = WeekDay.valueOf(date.dayOfWeek.name)

        val schedule = doctorScheduleRepository.findByDoctorIdAndWeekDay(doctorId, weekDay)
            ?: run {
                logger.warn("No schedule found for doctorId={} on weekDay={}", doctorId, weekDay)
                throw SlotNotAvailableException()
            }

        logger.debug("Schedule for doctorId={}, weekDay={} -> isWorkingDay={}, startTime={}, endTime={}, slotDurationMinutes={}, lunchStart={}, lunchEnd={}",
            doctorId, weekDay, schedule.isWorkingDay, schedule.startTime, schedule.endTime, schedule.slotDurationMinutes, schedule.lunchStart, schedule.lunchEnd)

        if (!schedule.isWorkingDay) {
            logger.warn("Requested day is not a working day for doctorId={}, weekDay={}", doctorId, weekDay)
            throw SlotNotAvailableException()
        }

        val slotEnd = time.plusMinutes(schedule.slotDurationMinutes.toLong())

        val startTime = schedule.startTime
        val endTime = schedule.endTime
        if (startTime == null || endTime == null) {
            logger.error("Schedule for doctorId={} weekDay={} is missing start or end time (startTime={}, endTime={})", doctorId, weekDay, startTime, endTime)
            throw SlotNotAvailableException()
        }

        if (time.isBefore(startTime) || slotEnd.isAfter(endTime)) {
            logger.warn("Requested slot out of working hours for doctorId={}, date={}, time={}, slotEnd={}, startTime={}, endTime={}",
                doctorId, date, time, slotEnd, startTime, endTime)
            throw SlotNotAvailableException()
        }

        val overlapsLunch = schedule.lunchStart != null && schedule.lunchEnd != null &&
                time.isBefore(schedule.lunchEnd) && slotEnd.isAfter(schedule.lunchStart)

        if (overlapsLunch) {
            logger.warn("Requested slot overlaps lunch for doctorId={}, date={}, time={}, lunchStart={}, lunchEnd={}",
                doctorId, date, time, schedule.lunchStart, schedule.lunchEnd)
            throw SlotNotAvailableException()
        }

        val minutesFromStart = Duration.between(startTime, time).toMinutes()
        if (minutesFromStart % schedule.slotDurationMinutes != 0L) {
            logger.warn("Requested slot is misaligned with schedule for doctorId={}, date={}, time={}, minutesFromStart={}, slotDurationMinutes={}",
                doctorId, date, time, minutesFromStart, schedule.slotDurationMinutes)
            throw SlotNotAvailableException()
        }

        logger.debug("Slot validated successfully for doctorId={}, date={}, time={}", doctorId, date, time)
    }
}












