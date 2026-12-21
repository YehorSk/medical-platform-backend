package com.yehorsk.medicalplatformbackend.export.exceptions.types

import com.yehorsk.medicalplatformbackend.common.domain.exceptions.AppException
import org.springframework.http.HttpStatus

// Handled by GlobalExceptionHandler (AppException). Messages never say whether someone else's data exists.

class ExportNotFoundException :
    AppException("EXPORT_NOT_FOUND", HttpStatus.NOT_FOUND, "Export not found")

class ExportTargetNotFoundException :
    AppException("EXPORT_TARGET_NOT_FOUND", HttpStatus.NOT_FOUND, "Medical record or medical card not found")

class ExportNotReadyException(status: String) :
    AppException("EXPORT_NOT_READY", HttpStatus.CONFLICT, "Export is not available for download (status: $status)")

class InvalidExportRequestException(message: String) :
    AppException("INVALID_EXPORT_REQUEST", HttpStatus.BAD_REQUEST, message)

class TooManyPendingExportsException(limit: Int) :
    AppException(
        "TOO_MANY_PENDING_EXPORTS", HttpStatus.TOO_MANY_REQUESTS,
        "You already have $limit exports in progress. Please wait until they are ready."
    )
