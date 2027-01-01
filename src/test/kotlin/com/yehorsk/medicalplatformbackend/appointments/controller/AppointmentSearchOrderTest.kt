package com.yehorsk.medicalplatformbackend.appointments.controller

import com.yehorsk.medicalplatformbackend.appointments.service.AppointmentService
import com.yehorsk.medicalplatformbackend.appointments.service.dto.request.GetAppointmentsWithFilterDto
import com.yehorsk.medicalplatformbackend.appointments.service.dto.response.AppointmentResponseDto
import com.yehorsk.medicalplatformbackend.auth.service.dto.response.PagedResponseDto
import org.mockito.ArgumentMatchers.any
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import org.springframework.data.domain.PageRequest
import org.springframework.data.domain.Pageable
import org.springframework.data.domain.Sort
import kotlin.test.Test
import kotlin.test.assertEquals

class AppointmentSearchOrderTest {

    private val pageables = mutableListOf<Pageable>()
    private val service = mock(AppointmentService::class.java).also {
        `when`(
            it.getMyAppointments(
                any(GetAppointmentsWithFilterDto::class.java) ?: GetAppointmentsWithFilterDto(),
                any(Pageable::class.java) ?: Pageable.unpaged()
            )
        ).thenAnswer { call ->
            pageables += call.getArgument<Pageable>(1)
            PagedResponseDto<AppointmentResponseDto>(emptyList(), 0, 20, false, 0, 0)
        }
    }
    private val controller = AppointmentController(service)
    private val ascending = Sort.by(Sort.Direction.ASC, "dateTime", "id")
    private val descending = Sort.by(Sort.Direction.DESC, "dateTime", "id")

    @Test
    fun `appointments at the same time keep one order on every page`() {
        controller.getMyAppointments(
            GetAppointmentsWithFilterDto(),
            PageRequest.of(3, 20, Sort.by(Sort.Direction.DESC, "dateTime"))
        )
        controller.searchMyAppointments(GetAppointmentsWithFilterDto(), page = 3, size = 20)
        assertEquals(
            listOf<Pageable>(PageRequest.of(3, 20, descending), PageRequest.of(3, 20, ascending)),
            pageables
        )
    }

    @Test
    fun `only the time can be used for sorting`() {
        controller.getMyAppointments(
            GetAppointmentsWithFilterDto(sortDirection = Sort.Direction.DESC),
            PageRequest.of(0, 20, Sort.by("patient.email"))
        )
        assertEquals(descending, pageables.single().sort)
    }
}
