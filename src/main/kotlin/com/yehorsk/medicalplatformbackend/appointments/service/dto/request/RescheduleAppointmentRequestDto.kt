package com.yehorsk.medicalplatformbackend.appointments.service.dto.request

import com.fasterxml.jackson.annotation.JsonFormat
import jakarta.validation.constraints.NotNull
import jakarta.validation.constraints.Size
import java.time.LocalDate
import java.time.LocalTime

data class RescheduleAppointmentRequestDto(
    @field:NotNull
    @field:JsonFormat(pattern = "yyyy-MM-dd")
    var date: LocalDate,

    @field:NotNull
    @field:JsonFormat(pattern = "HH:mm")
    var time: LocalTime,

    @field:Size(max = 1000)
    val note: String? = null
)
