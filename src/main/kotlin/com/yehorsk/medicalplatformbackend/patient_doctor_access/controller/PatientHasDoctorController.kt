package com.yehorsk.medicalplatformbackend.patient_doctor_access.controller

import com.yehorsk.medicalplatformbackend.common.i18n.localized
import com.yehorsk.medicalplatformbackend.common.service.dto.ApiResponseWithData
import com.yehorsk.medicalplatformbackend.doctor.service.dto.response.PatientHasDoctorResponseDto
import com.yehorsk.medicalplatformbackend.patient_doctor_access.service.PatientHasDoctorService
import org.springframework.security.access.prepost.PreAuthorize
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import com.yehorsk.medicalplatformbackend.patient_doctor_access.service.dto.request.UserOrResIdRequest
import com.yehorsk.medicalplatformbackend.auth.service.dto.response.PagedResponseDto
import com.yehorsk.medicalplatformbackend.common.api.config.IpRateLimit
import com.yehorsk.medicalplatformbackend.patient_doctor_access.service.dto.request.GetMyPatientsWithFilterDto
import com.yehorsk.medicalplatformbackend.patient_doctor_access.service.dto.response.MyPatientSummaryDto
import org.springframework.web.bind.annotation.RequestParam
import java.util.concurrent.TimeUnit

@RestController
@RequestMapping("/api/patient-doctor-access")
class PatientHasDoctorController(
    private val service: PatientHasDoctorService
) {

    @PostMapping("/give-access")
    @PreAuthorize("hasRole('ROLE_PATIENT')")
    fun patientGiveAccessToDoctor(
        @RequestBody request: UserOrResIdRequest
    ): ApiResponseWithData<PatientHasDoctorResponseDto> {
        val response = service.patientGiveAccessToDoctor(request.id)
        return ApiResponseWithData(data = response, message = localized("doctor-access.given"))
    }

    @PostMapping("/revoke")
    @PreAuthorize("hasRole('ROLE_PATIENT')")
    fun revokeAccess(
        @RequestBody request: UserOrResIdRequest
    ): ApiResponseWithData<PatientHasDoctorResponseDto> {
        val response = service.revokeAccess(request.id)
        return ApiResponseWithData(data = response, message = localized("doctor-access.revoked"))
    }

    @PostMapping("/my-patients/search")
    @PreAuthorize("hasRole('ROLE_DOCTOR')")
    @IpRateLimit(
        requests = 60,
        duration = 1L,
        unit = TimeUnit.MINUTES
    )
    fun searchMyPatients(
        @RequestBody(required = false) request: GetMyPatientsWithFilterDto?,
        @RequestParam(defaultValue = "0") page: Int,
        @RequestParam(defaultValue = "10") size: Int
    ): PagedResponseDto<MyPatientSummaryDto> {
        return service.searchMyPatients(request ?: GetMyPatientsWithFilterDto(), page, size)
    }

}
