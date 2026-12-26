package com.yehorsk.medicalplatformbackend.doctor.controller

import com.yehorsk.medicalplatformbackend.common.i18n.localized
import com.yehorsk.medicalplatformbackend.auth.service.dto.response.PagedResponseDto
import com.yehorsk.medicalplatformbackend.common.api.config.AllowedWithoutTerms
import com.yehorsk.medicalplatformbackend.common.api.config.IpRateLimit
import com.yehorsk.medicalplatformbackend.common.domain.type.DoctorId
import com.yehorsk.medicalplatformbackend.common.domain.type.SpecializationId
import com.yehorsk.medicalplatformbackend.common.service.dto.ApiResponse
import com.yehorsk.medicalplatformbackend.common.service.dto.ApiResponseWithData
import com.yehorsk.medicalplatformbackend.doctor.service.DoctorService
import com.yehorsk.medicalplatformbackend.doctor.service.dto.request.ChangeDoctorApprovalStatusDto
import com.yehorsk.medicalplatformbackend.doctor.service.dto.request.GetDoctorsWithFilterDto
import com.yehorsk.medicalplatformbackend.doctor.service.dto.response.DoctorDetailsResponseDto
import com.yehorsk.medicalplatformbackend.doctor.service.dto.response.DoctorSummaryDto
import org.springframework.data.domain.Pageable
import org.springframework.data.web.PageableDefault
import org.springframework.security.access.prepost.PreAuthorize
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import java.util.concurrent.TimeUnit

@RestController
@RequestMapping("/api/doctors")
class DoctorController(
    private val doctorService: DoctorService
) {

    @GetMapping("/get-doctor")
    @AllowedWithoutTerms
    @PreAuthorize("hasRole('ROLE_PATIENT')")
    fun getDoctor(
        @RequestParam(name = "doctorId") doctorId: DoctorId
    ): ApiResponseWithData<DoctorDetailsResponseDto> {
        return ApiResponseWithData(
            data = doctorService.getDoctor(doctorId)
        )
    }

    @PostMapping("/search")
    @AllowedWithoutTerms
    @PreAuthorize("isAuthenticated()")
    @IpRateLimit(
        requests = 60,
        duration = 1L,
        unit = TimeUnit.MINUTES
    )
    fun getAllDoctors(
        @RequestBody request: GetDoctorsWithFilterDto,
        @PageableDefault(size = 10) pageable: Pageable
    ): PagedResponseDto<DoctorSummaryDto> {
        return doctorService.getAllDoctors(request, pageable)
    }

    @PostMapping("/specializations/{specializationId}")
    @PreAuthorize("hasRole('ROLE_DOCTOR')")
    fun setSpecialization(
        @PathVariable specializationId: SpecializationId
    ): ApiResponse {
        doctorService.setSpecialization(specializationId)
        return ApiResponse(message = localized("doctor.specialization-set"))
    }

    @DeleteMapping("/specializations/{specializationId}")
    @PreAuthorize("hasRole('ROLE_DOCTOR')")
    fun removeSpecialization(
        @PathVariable specializationId: SpecializationId
    ): ApiResponse {
//        doctorService.removeSpecialization(specializationId)
        return ApiResponse()
    }

    @PostMapping("/approval")
    @PreAuthorize("isAuthenticated()")
    fun changeApprovalStatus(
        @RequestBody request: ChangeDoctorApprovalStatusDto
    ){
        doctorService.changeDoctorApprovalStatus(request)
    }
}
