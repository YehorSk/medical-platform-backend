package com.yehorsk.medicalplatformbackend.doctor.exceptions.types

import com.yehorsk.medicalplatformbackend.common.i18n.LocalizedText
import com.yehorsk.medicalplatformbackend.common.i18n.localized
import com.yehorsk.medicalplatformbackend.common.domain.exceptions.AppException
import org.springframework.http.HttpStatus

class InvalidScheduleException(text: LocalizedText): AppException("INVALID_SCHEDULE", HttpStatus.BAD_REQUEST, text)

class ScheduleConflictsWithAppointmentsException(count: Int): AppException(
    "SCHEDULE_CONFLICTS_WITH_APPOINTMENTS",
    HttpStatus.CONFLICT,
    localized("error.schedule.conflicts", count)
)
