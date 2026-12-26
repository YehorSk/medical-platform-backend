package com.yehorsk.medicalplatformbackend.doctor.exceptions.types

import com.yehorsk.medicalplatformbackend.common.i18n.localized
import com.yehorsk.medicalplatformbackend.common.domain.exceptions.AppException
import org.springframework.http.HttpStatus

class DoctorAlreadyExistException : AppException("DOCTOR_EXISTS", HttpStatus.CONFLICT, localized("error.doctor.exists"))
class DoctorNotApprovedException : AppException("DOCTOR_NOT_APPROVED", HttpStatus.FORBIDDEN, localized("error.doctor.not-approved"))
class DoctorDoesNotExistException : AppException("DOCTOR_NOT_EXIST", HttpStatus.NOT_FOUND, localized("error.doctor.not-found"))