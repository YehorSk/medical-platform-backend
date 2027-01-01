package com.yehorsk.medicalplatformbackend.appointments.controller

import com.yehorsk.medicalplatformbackend.common.i18n.localized
import com.yehorsk.medicalplatformbackend.appointments.service.AppointmentService
import com.yehorsk.medicalplatformbackend.appointments.service.dto.request.CreateAppointmentRequestDto
import com.yehorsk.medicalplatformbackend.appointments.service.dto.request.RescheduleAppointmentRequestDto
import com.yehorsk.medicalplatformbackend.appointments.service.dto.request.UpdateAppointmentStatusRequestDto
import com.yehorsk.medicalplatformbackend.appointments.service.dto.request.GetAppointmentsWithFilterDto
import com.yehorsk.medicalplatformbackend.appointments.exceptions.InvalidAppointmentFilterException
import com.yehorsk.medicalplatformbackend.auth.service.dto.response.PagedResponseDto
import org.springframework.data.domain.PageRequest
import org.springframework.data.domain.Pageable
import org.springframework.data.domain.Sort
import org.springframework.web.bind.annotation.RequestParam
import com.yehorsk.medicalplatformbackend.appointments.service.dto.response.AppointmentResponseDto
import com.yehorsk.medicalplatformbackend.common.api.config.IpRateLimit
import com.yehorsk.medicalplatformbackend.common.domain.type.AppointmentId
import com.yehorsk.medicalplatformbackend.common.service.dto.ApiResponseWithData
import jakarta.validation.Valid
import org.springframework.data.web.PageableDefault
import org.springframework.security.access.prepost.PreAuthorize
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import java.util.concurrent.TimeUnit

@RestController
@RequestMapping("/api/appointments")
class AppointmentController(
    private val appointmentService: AppointmentService
) {

    @PostMapping
    @PreAuthorize("hasRole('ROLE_PATIENT')")
    @IpRateLimit(
        requests = 30,
        duration = 1L,
        unit = TimeUnit.MINUTES
    )
    fun createAppointment(
        @RequestBody @Valid request: CreateAppointmentRequestDto
    ): ApiResponseWithData<AppointmentResponseDto> {
        return ApiResponseWithData(
            data = appointmentService.createAppointment(request),
            message = localized("appointment.created")
        )
    }

    @PostMapping("/{appointmentId}/reschedule")
    @PreAuthorize("hasRole('ROLE_DOCTOR') or hasRole('ROLE_PATIENT')")
    @IpRateLimit(
        requests = 30,
        duration = 1L,
        unit = TimeUnit.MINUTES
    )
    fun rescheduleAppointment(
        @PathVariable appointmentId: AppointmentId,
        @RequestBody @Valid request: RescheduleAppointmentRequestDto
    ): ApiResponseWithData<AppointmentResponseDto> {
        return ApiResponseWithData(
            data = appointmentService.rescheduleAppointment(appointmentId, request),
            message = localized("appointment.rescheduled")
        )
    }

    @DeleteMapping("/{appointmentId}")
    @PreAuthorize("hasRole('ROLE_DOCTOR') or hasRole('ROLE_PATIENT')")
    fun cancelAppointment(
        @PathVariable appointmentId: AppointmentId
    ): ApiResponseWithData<AppointmentResponseDto> {
        val appointment = appointmentService.cancelAppointment(appointmentId)
        return ApiResponseWithData(
            data = appointment,
            message = localized("appointment.cancelled")
        )
    }

    @PostMapping("/{appointmentId}/status")
    @PreAuthorize("hasRole('ROLE_DOCTOR')")
    fun updateAppointmentStatus(
        @PathVariable appointmentId: AppointmentId,
        @RequestBody request: UpdateAppointmentStatusRequestDto
    ): ApiResponseWithData<AppointmentResponseDto> {
        return ApiResponseWithData(
            data = appointmentService.updateAppointmentStatus(request),
            message = localized("appointment.status-updated")
        )
    }

    @PostMapping("/search")
    @PreAuthorize("hasRole('ROLE_DOCTOR') or hasRole('ROLE_PATIENT')")
    @IpRateLimit(
        requests = 60,
        duration = 1L,
        unit = TimeUnit.MINUTES
    )
    fun getMyAppointments(
        @RequestBody request: GetAppointmentsWithFilterDto,
        @PageableDefault(size = 10) pageable: Pageable
    ): PagedResponseDto<AppointmentResponseDto> {
        val direction = pageable.sort.getOrderFor("dateTime")?.direction ?: request.sortDirection
        return appointmentService.getMyAppointments(
            request,
            PageRequest.of(pageable.pageNumber, pageable.pageSize, byDateTime(direction))
        )
    }

    // Without `size` all matching appointments are returned; sorting is always by dateTime
    @PostMapping("/my-appointments/search")
    @PreAuthorize("hasRole('ROLE_DOCTOR') or hasRole('ROLE_PATIENT')")
    @IpRateLimit(
        requests = 60,
        duration = 1L,
        unit = TimeUnit.MINUTES
    )
    fun searchMyAppointments(
        @RequestBody request: GetAppointmentsWithFilterDto,
        @RequestParam(required = false) page: Int?,
        @RequestParam(required = false) size: Int?
    ): PagedResponseDto<AppointmentResponseDto> {
        val sort = byDateTime(request.sortDirection)
        val pageable = if (size == null) {
            if (page != null) throw InvalidAppointmentFilterException()
            Pageable.unpaged(sort)
        } else {
            if (size !in 1..MAX_PAGE_SIZE || (page != null && page < 0)) {
                throw InvalidAppointmentFilterException()
            }
            PageRequest.of(page ?: 0, size, sort)
        }
        return appointmentService.getMyAppointments(request, pageable)
    }

    private fun byDateTime(direction: Sort.Direction) = Sort.by(direction, "dateTime", "id")

    private companion object {
        const val MAX_PAGE_SIZE = 100
    }

    @GetMapping("/upcoming")
    @PreAuthorize("hasRole('ROLE_DOCTOR') or hasRole('ROLE_PATIENT')")
    @IpRateLimit(
        requests = 60,
        duration = 1L,
        unit = TimeUnit.MINUTES
    )
    fun getUpcomingAppointments(): ApiResponseWithData<List<AppointmentResponseDto>> {
        return ApiResponseWithData(
            data = appointmentService.getUpcomingAppointments(),
            message = localized("appointment.upcoming-loaded")
        )
    }

    @GetMapping("/{appointmentId}")
    @PreAuthorize("hasRole('ROLE_DOCTOR') or hasRole('ROLE_PATIENT')")
    fun getAppointmentById(
        @PathVariable appointmentId: AppointmentId
    ): ApiResponseWithData<AppointmentResponseDto> {
        return ApiResponseWithData(
            data = appointmentService.getAppointmentById(appointmentId),
            message = localized("appointment.loaded")
        )
    }
}




