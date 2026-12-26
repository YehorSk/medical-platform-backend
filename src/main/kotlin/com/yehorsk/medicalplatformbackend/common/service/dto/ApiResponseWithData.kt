package com.yehorsk.medicalplatformbackend.common.service.dto

import com.yehorsk.medicalplatformbackend.common.i18n.LocalizedText
import io.swagger.v3.oas.annotations.media.Schema

data class ApiResponseWithData<T>(
    val data: T,
    @field:Schema(implementation = String::class)
    val message: LocalizedText = LocalizedText.EMPTY
)
