package com.yehorsk.medicalplatformbackend.medical_records.controller

import com.yehorsk.medicalplatformbackend.common.i18n.localized
import com.yehorsk.medicalplatformbackend.common.service.dto.ApiResponseWithData
import com.yehorsk.medicalplatformbackend.medical_records.service.MedicalRecordCorrectionService
import com.yehorsk.medicalplatformbackend.medical_records.service.dto.request.CorrectMedicalRecordRequestDto
import com.yehorsk.medicalplatformbackend.medical_records.service.dto.request.MarkEnteredInErrorRequestDto
import com.yehorsk.medicalplatformbackend.medical_records.service.dto.response.MedicalRecordStateDto
import com.yehorsk.medicalplatformbackend.medical_records.service.dto.response.MedicalRecordVersionDetailsDto
import com.yehorsk.medicalplatformbackend.medical_records.service.dto.response.MedicalRecordVersionSummaryDto
import org.springframework.web.bind.annotation.PutMapping
import com.yehorsk.medicalplatformbackend.common.domain.type.MedicalRecordAttachmentId
import com.yehorsk.medicalplatformbackend.auth.service.dto.response.PagedResponseDto
import com.yehorsk.medicalplatformbackend.common.domain.type.MedicalRecordId
import com.yehorsk.medicalplatformbackend.medical_records.service.dto.response.MedicalRecordSummaryDto
import com.yehorsk.medicalplatformbackend.medical_records.service.MedicalRecordAttachmentService
import com.yehorsk.medicalplatformbackend.medical_records.service.MedicalRecordService
import com.yehorsk.medicalplatformbackend.common.api.config.IpRateLimit
import com.yehorsk.medicalplatformbackend.medical_records.service.dto.request.CreateMedicalRecordRequestDto
import com.yehorsk.medicalplatformbackend.medical_records.service.dto.request.GetAttachmentsWithFilterDto
import com.yehorsk.medicalplatformbackend.medical_records.service.dto.request.GetMedicalRecordsWithFilterDto
import com.yehorsk.medicalplatformbackend.medical_records.service.dto.response.PatientAttachmentDto
import com.yehorsk.medicalplatformbackend.medical_records.service.dto.response.AttachmentResponseDto
import com.yehorsk.medicalplatformbackend.medical_records.service.dto.response.MedicalRecordCreatedResponseDto
import com.yehorsk.medicalplatformbackend.medical_records.service.dto.response.MedicalRecordDetailsResponseDto
import jakarta.validation.Valid
import org.springframework.core.io.InputStreamResource
import org.springframework.http.ContentDisposition
import org.springframework.http.HttpHeaders
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.security.access.prepost.PreAuthorize
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RequestPart
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.multipart.MultipartFile
import java.nio.charset.StandardCharsets
import java.util.concurrent.TimeUnit

@RestController
@RequestMapping("/api/medical-records")
class MedicalRecordController(
    private val medicalRecordService: MedicalRecordService,
    private val attachmentService: MedicalRecordAttachmentService,
    private val correctionService: MedicalRecordCorrectionService,
) {

    @PostMapping(consumes = [MediaType.APPLICATION_JSON_VALUE])
    @PreAuthorize("hasRole('DOCTOR')")
    fun createMedicalRecord(
        @Valid @RequestBody request: CreateMedicalRecordRequestDto
    ): MedicalRecordCreatedResponseDto {
        return medicalRecordService.createMedicalRecord(request)
    }

    @PostMapping(consumes = [MediaType.MULTIPART_FORM_DATA_VALUE])
    @PreAuthorize("hasRole('DOCTOR')")
    fun createMedicalRecordWithAttachments(
        @Valid @RequestPart("data") request: CreateMedicalRecordRequestDto,
        @RequestPart("files", required = false) files: List<MultipartFile>?
    ): MedicalRecordCreatedResponseDto {
        return medicalRecordService.createMedicalRecord(request, files.orEmpty())
    }

    @PostMapping("/search")
    @PreAuthorize("hasAnyRole('PATIENT', 'DOCTOR')")
    @IpRateLimit(
        requests = 60,
        duration = 1L,
        unit = TimeUnit.MINUTES
    )
    fun searchMedicalRecords(
        @RequestBody(required = false) request: GetMedicalRecordsWithFilterDto?,
        @RequestParam(defaultValue = "0") page: Int,
        @RequestParam(defaultValue = "10") size: Int
    ): PagedResponseDto<MedicalRecordSummaryDto> {
        return medicalRecordService.searchMedicalRecords(request ?: GetMedicalRecordsWithFilterDto(), page, size)
    }

    @PostMapping("/attachments/search")
    @PreAuthorize("hasAnyRole('PATIENT', 'DOCTOR')")
    @IpRateLimit(
        requests = 60,
        duration = 1L,
        unit = TimeUnit.MINUTES
    )
    fun searchAttachments(
        @RequestBody(required = false) request: GetAttachmentsWithFilterDto?,
        @RequestParam(defaultValue = "0") page: Int,
        @RequestParam(defaultValue = "20") size: Int
    ): PagedResponseDto<PatientAttachmentDto> {
        return attachmentService.searchAttachments(request ?: GetAttachmentsWithFilterDto(), page, size)
    }

    @GetMapping("/{recordId}")
    fun getMedicalRecord(
        @PathVariable recordId: MedicalRecordId
    ): MedicalRecordDetailsResponseDto {
        return medicalRecordService.getMedicalRecord(recordId)
    }

    // Keeps the old version, see MedicalRecordCorrectionService
    @PutMapping("/{recordId}")
    @PreAuthorize("hasRole('DOCTOR')")
    fun correctMedicalRecord(
        @PathVariable recordId: MedicalRecordId,
        @Valid @RequestBody request: CorrectMedicalRecordRequestDto
    ): ApiResponseWithData<MedicalRecordStateDto> =
        ApiResponseWithData(correctionService.correct(recordId, request), localized("medical-record.corrected"))

    @PostMapping("/{recordId}/entered-in-error")
    @PreAuthorize("hasRole('DOCTOR')")
    fun markEnteredInError(
        @PathVariable recordId: MedicalRecordId,
        @Valid @RequestBody request: MarkEnteredInErrorRequestDto
    ): ApiResponseWithData<MedicalRecordStateDto> =
        ApiResponseWithData(
            correctionService.markEnteredInError(recordId, request), localized("medical-record.entered-in-error")
        )

    @GetMapping("/{recordId}/versions")
    @PreAuthorize("hasAnyRole('PATIENT', 'DOCTOR')")
    fun getVersions(
        @PathVariable recordId: MedicalRecordId
    ): ApiResponseWithData<List<MedicalRecordVersionSummaryDto>> =
        ApiResponseWithData(correctionService.getVersions(recordId))

    @GetMapping("/{recordId}/versions/{number}")
    @PreAuthorize("hasAnyRole('PATIENT', 'DOCTOR')")
    fun getVersion(
        @PathVariable recordId: MedicalRecordId,
        @PathVariable number: Int
    ): ApiResponseWithData<MedicalRecordVersionDetailsDto> =
        ApiResponseWithData(correctionService.getVersion(recordId, number))

    @PostMapping("/{recordId}/attachments", consumes = [MediaType.MULTIPART_FORM_DATA_VALUE])
    @PreAuthorize("hasRole('DOCTOR')")
    fun addAttachments(
        @PathVariable recordId: MedicalRecordId,
        @RequestPart("files") files: List<MultipartFile>
    ): List<AttachmentResponseDto> {
        return attachmentService.addAttachments(recordId, files)
    }

    @GetMapping("/{recordId}/attachments")
    fun getAttachments(
        @PathVariable recordId: MedicalRecordId
    ): List<AttachmentResponseDto> {
        return attachmentService.getAttachments(recordId)
    }

    @GetMapping("/{recordId}/attachments/{attachmentId}")
    fun downloadAttachment(
        @PathVariable recordId: MedicalRecordId,
        @PathVariable attachmentId: MedicalRecordAttachmentId
    ): ResponseEntity<InputStreamResource> {
        val download = attachmentService.downloadAttachment(recordId, attachmentId)
        val disposition = ContentDisposition.attachment()
            .filename(download.filename, StandardCharsets.UTF_8)
            .build()

        return ResponseEntity.ok()
            .header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString())
            .header("X-Content-Type-Options", "nosniff")
            .header(HttpHeaders.CACHE_CONTROL, "private, no-store")
            .contentType(MediaType.parseMediaType(download.contentType))
            .contentLength(download.sizeBytes)
            .body(InputStreamResource(download.content))
    }
}
