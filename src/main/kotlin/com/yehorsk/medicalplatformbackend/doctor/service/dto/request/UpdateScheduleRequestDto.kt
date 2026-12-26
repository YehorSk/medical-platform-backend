package com.yehorsk.medicalplatformbackend.doctor.service.dto.request

import com.yehorsk.medicalplatformbackend.doctor.service.dto.DayScheduleDto
import jakarta.validation.Valid
import jakarta.validation.constraints.NotEmpty

data class UpdateScheduleRequestDto(
    @field:NotEmpty(message = "{validation.schedule.required}")
    @field:Valid
    val schedules: List<DayScheduleDto>
)