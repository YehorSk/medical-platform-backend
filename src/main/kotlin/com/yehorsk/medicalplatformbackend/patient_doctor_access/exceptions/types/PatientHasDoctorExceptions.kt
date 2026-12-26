package com.yehorsk.medicalplatformbackend.patient_doctor_access.exceptions.types

import com.yehorsk.medicalplatformbackend.common.i18n.LocalizedText
import com.yehorsk.medicalplatformbackend.common.i18n.localized
import com.yehorsk.medicalplatformbackend.common.domain.exceptions.AppException
import org.springframework.http.HttpStatus

class AccessAlreadyApprovedException : AppException("RELATION_ALREADY_APPROVED", HttpStatus.CONFLICT, localized("error.doctor-access.already-given"))
class AccessNotApprovedException : AppException("RELATION_NOT_APPROVED", HttpStatus.CONFLICT, localized("error.doctor-access.not-given"))
class RelationDoesNotExistException : AppException("RELATION_NOT_EXIST", HttpStatus.NOT_FOUND, localized("error.doctor-access.not-found"))
class PatientNotFoundException : AppException("PATIENT_NOT_FOUND", HttpStatus.NOT_FOUND, localized("error.patient.not-found"))
class DoctorNotFoundException : AppException("DOCTOR_NOT_FOUND", HttpStatus.NOT_FOUND, localized("error.doctor.not-found"))
class InvalidPatientFilterException(text: LocalizedText) :
    AppException("INVALID_PATIENT_FILTER", HttpStatus.BAD_REQUEST, text)
