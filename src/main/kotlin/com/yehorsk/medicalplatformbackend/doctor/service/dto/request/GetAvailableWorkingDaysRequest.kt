package com.yehorsk.medicalplatformbackend.doctor.service.dto.request

import com.yehorsk.medicalplatformbackend.common.domain.type.DoctorId
import jakarta.validation.constraints.Max
import jakarta.validation.constraints.Min
import jakarta.validation.constraints.NotNull

data class GetAvailableWorkingDaysRequest(
    @field:NotNull(message = "{validation.required}")
    val doctorId: DoctorId,

    @field:NotNull(message = "{validation.required}")
    @field:Min(1, message = "{validation.month.invalid}")
    @field:Max(12, message = "{validation.month.invalid}")
    val month: Int
)

