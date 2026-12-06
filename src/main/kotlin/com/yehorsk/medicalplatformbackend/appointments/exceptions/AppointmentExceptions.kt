package com.yehorsk.medicalplatformbackend.appointments.exceptions

import com.yehorsk.medicalplatformbackend.common.domain.exceptions.AppException
import org.springframework.http.HttpStatus

class AppointmentNotFoundException : AppException("APPOINTMENT_NOT_FOUND", HttpStatus.NOT_FOUND, "Appointment not found")

class AppointmentAlreadyExistsException : AppException("APPOINTMENT_ALREADY_EXISTS", HttpStatus.CONFLICT, "Appointment at this time already exists")

class AppointmentAlreadyCancelledException : AppException("APPOINTMENT_ALREADY_CANCELLED", HttpStatus.BAD_REQUEST, "Appointment is already cancelled")

class CannotCancelCompletedAppointmentException : AppException("CANNOT_CANCEL_COMPLETED_APPOINTMENT", HttpStatus.BAD_REQUEST, "Cannot cancel a completed appointment")

class InvalidAppointmentStatusException : AppException("INVALID_APPOINTMENT_STATUS", HttpStatus.BAD_REQUEST, "Invalid appointment status")

class InvalidAppointmentDateTimeException : AppException("INVALID_APPOINTMENT_DATE_TIME", HttpStatus.BAD_REQUEST, "Appointment date and time must be in the future")

class UnauthorizedException : AppException("UNAUTHORIZED", HttpStatus.FORBIDDEN, "You are not authorized to perform this action")

class InvalidAppointmentStatusTransitionException(from: String, to: String) :
    AppException("INVALID_STATUS_TRANSITION", HttpStatus.BAD_REQUEST, "Cannot transition appointment status from $from to $to")

class SlotAlreadyBookedException: AppException("SLOT_ALREADY_BOOKED", HttpStatus.CONFLICT, "This time slot is already booked")

class SlotNotAvailableException: AppException("SLOT_NOT_AVAILABLE", HttpStatus.BAD_REQUEST, "This time slot is not available")

class InvalidAppointmentFilterException: AppException("INVALID_APPOINTMENT_FILTER", HttpStatus.BAD_REQUEST, "Invalid appointment filter")

class InvalidAppointmentRequestException: AppException("INVALID_APPOINTMENT_REQUEST", HttpStatus.BAD_REQUEST, "Invalid appointment request")
