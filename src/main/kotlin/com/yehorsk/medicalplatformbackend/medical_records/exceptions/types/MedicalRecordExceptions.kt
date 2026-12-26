package com.yehorsk.medicalplatformbackend.medical_records.exceptions.types

import com.yehorsk.medicalplatformbackend.common.i18n.LocalizedText
import com.yehorsk.medicalplatformbackend.common.i18n.localized
import com.yehorsk.medicalplatformbackend.common.domain.exceptions.AppException
import org.springframework.http.HttpStatus

class MedicalRecordNotFoundException :
    AppException("MEDICAL_RECORD_NOT_FOUND", HttpStatus.NOT_FOUND, localized("error.medical-record.not-found"))

class MedicalRecordAlreadyExistsException :
    AppException("MEDICAL_RECORD_ALREADY_EXISTS", HttpStatus.CONFLICT, localized("error.medical-record.already-exists"))

class InvalidMedicalRecordFilterException(text: LocalizedText) :
    AppException("INVALID_MEDICAL_RECORD_FILTER", HttpStatus.BAD_REQUEST, text)

class MedicalRecordAccessDeniedException :
    AppException("MEDICAL_RECORD_ACCESS_DENIED", HttpStatus.FORBIDDEN, localized("error.medical-record.access-denied"))

class AttachmentNotFoundException :
    AppException("ATTACHMENT_NOT_FOUND", HttpStatus.NOT_FOUND, localized("error.attachment.not-found"))

class AttachmentNotAvailableException(status: String) :
    AppException("ATTACHMENT_NOT_AVAILABLE", HttpStatus.CONFLICT, localized("error.attachment.not-available"), reason = status)

class InvalidAttachmentException(text: LocalizedText) :
    AppException("INVALID_ATTACHMENT", HttpStatus.BAD_REQUEST, text)

class UnsupportedAttachmentTypeException(detectedType: String) :
    AppException("UNSUPPORTED_ATTACHMENT_TYPE", HttpStatus.UNSUPPORTED_MEDIA_TYPE, localized("error.attachment.unsupported-type", detectedType))
