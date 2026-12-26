package com.yehorsk.medicalplatformbackend.export.exceptions.types

import com.yehorsk.medicalplatformbackend.common.i18n.LocalizedText
import com.yehorsk.medicalplatformbackend.common.i18n.localized
import com.yehorsk.medicalplatformbackend.common.domain.exceptions.AppException
import org.springframework.http.HttpStatus


class ExportNotFoundException :
    AppException("EXPORT_NOT_FOUND", HttpStatus.NOT_FOUND, localized("error.export.not-found"))

class ExportTargetNotFoundException :
    AppException("EXPORT_TARGET_NOT_FOUND", HttpStatus.NOT_FOUND, localized("error.export.target-not-found"))

class ExportNotReadyException(status: String) :
    AppException("EXPORT_NOT_READY", HttpStatus.CONFLICT, localized("error.export.not-ready"), reason = status)

class InvalidExportRequestException(text: LocalizedText) :
    AppException("INVALID_EXPORT_REQUEST", HttpStatus.BAD_REQUEST, text)

class TooManyPendingExportsException(limit: Int) :
    AppException(
        "TOO_MANY_PENDING_EXPORTS", HttpStatus.TOO_MANY_REQUESTS,
        localized("error.export.too-many-pending", limit)
    )
