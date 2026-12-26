package com.yehorsk.medicalplatformbackend.appointments.exceptions

import com.yehorsk.medicalplatformbackend.common.i18n.localized
import com.yehorsk.medicalplatformbackend.common.domain.exceptions.AppException
import org.springframework.http.HttpStatus

class AppointmentNotFoundException : AppException("APPOINTMENT_NOT_FOUND", HttpStatus.NOT_FOUND, localized("error.appointment.not-found"))

class AppointmentAlreadyExistsException : AppException("APPOINTMENT_ALREADY_EXISTS", HttpStatus.CONFLICT, localized("error.appointment.already-exists"))

class AppointmentAlreadyCancelledException : AppException("APPOINTMENT_ALREADY_CANCELLED", HttpStatus.BAD_REQUEST, localized("error.appointment.already-cancelled"))

class CannotCancelCompletedAppointmentException : AppException("CANNOT_CANCEL_COMPLETED_APPOINTMENT", HttpStatus.BAD_REQUEST, localized("error.appointment.completed"))

class InvalidAppointmentStatusException : AppException("INVALID_APPOINTMENT_STATUS", HttpStatus.BAD_REQUEST, localized("error.appointment.invalid-status"))

class InvalidAppointmentDateTimeException : AppException("INVALID_APPOINTMENT_DATE_TIME", HttpStatus.BAD_REQUEST, localized("error.appointment.not-in-future"))

class UnauthorizedException : AppException("UNAUTHORIZED", HttpStatus.FORBIDDEN, localized("error.access-denied"))

class InvalidAppointmentStatusTransitionException :
    AppException("INVALID_STATUS_TRANSITION", HttpStatus.BAD_REQUEST, localized("error.appointment.invalid-transition"))

class SlotAlreadyBookedException: AppException("SLOT_ALREADY_BOOKED", HttpStatus.CONFLICT, localized("error.appointment.slot-booked"))

class SlotNotAvailableException: AppException("SLOT_NOT_AVAILABLE", HttpStatus.BAD_REQUEST, localized("error.appointment.slot-unavailable"))

class InvalidAppointmentFilterException: AppException("INVALID_APPOINTMENT_FILTER", HttpStatus.BAD_REQUEST, localized("error.appointment.invalid-filter"))

class InvalidAppointmentRequestException: AppException("INVALID_APPOINTMENT_REQUEST", HttpStatus.BAD_REQUEST, localized("error.appointment.invalid-request"))
