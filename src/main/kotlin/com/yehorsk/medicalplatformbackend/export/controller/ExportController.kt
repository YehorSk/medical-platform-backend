package com.yehorsk.medicalplatformbackend.export.controller

import com.yehorsk.medicalplatformbackend.common.i18n.localized
import com.yehorsk.medicalplatformbackend.auth.service.dto.response.PagedResponseDto
import com.yehorsk.medicalplatformbackend.common.api.config.IpRateLimit
import com.yehorsk.medicalplatformbackend.common.domain.type.ExportJobId
import com.yehorsk.medicalplatformbackend.common.service.dto.ApiResponse
import com.yehorsk.medicalplatformbackend.common.service.dto.ApiResponseWithData
import com.yehorsk.medicalplatformbackend.export.service.ExportService
import com.yehorsk.medicalplatformbackend.export.service.dto.CreateExportRequestDto
import com.yehorsk.medicalplatformbackend.export.service.dto.ExportJobResponseDto
import jakarta.validation.Valid
import org.springframework.core.io.InputStreamResource
import org.springframework.http.ContentDisposition
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.security.access.prepost.PreAuthorize
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController
import java.nio.charset.StandardCharsets
import java.util.concurrent.TimeUnit

@RestController
@RequestMapping("/api/exports")
@PreAuthorize("hasRole('PATIENT')")
class ExportController(
    private val exportService: ExportService,
) {

    @PostMapping
    @ResponseStatus(HttpStatus.ACCEPTED)
    @IpRateLimit(requests = 10, duration = 1L, unit = TimeUnit.MINUTES)
    fun requestExport(
        @Valid @RequestBody request: CreateExportRequestDto
    ): ApiResponseWithData<ExportJobResponseDto> =
        ApiResponseWithData(exportService.requestExport(request).export)

    @GetMapping
    fun getMyExports(
        @RequestParam(defaultValue = "0") page: Int,
        @RequestParam(defaultValue = "20") size: Int
    ): ApiResponseWithData<PagedResponseDto<ExportJobResponseDto>> =
        ApiResponseWithData(exportService.getMyExports(page, size))

    @GetMapping("/{exportId}")
    fun getMyExport(@PathVariable exportId: ExportJobId): ApiResponseWithData<ExportJobResponseDto> =
        ApiResponseWithData(exportService.getMyExport(exportId))

    @GetMapping("/{exportId}/file")
    @IpRateLimit(requests = 30, duration = 1L, unit = TimeUnit.MINUTES)
    fun download(@PathVariable exportId: ExportJobId): ResponseEntity<InputStreamResource> {
        val download = exportService.download(exportId)
        val disposition = ContentDisposition.attachment()
            .filename(download.filename, StandardCharsets.UTF_8)
            .build()
        return ResponseEntity.ok()
            .header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString())
            .header("X-Content-Type-Options", "nosniff")
            .header(HttpHeaders.CACHE_CONTROL, "private, no-store")
            .contentType(MediaType.APPLICATION_PDF)
            .apply { download.sizeBytes?.let { contentLength(it) } }
            .body(InputStreamResource(download.content))
    }

    @DeleteMapping("/{exportId}")
    fun delete(@PathVariable exportId: ExportJobId): ApiResponse {
        exportService.delete(exportId)
        return ApiResponse(message = localized("export.deleted"))
    }
}
