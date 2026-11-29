package com.yehorsk.medicalplatformbackend.notification.controller

import com.yehorsk.medicalplatformbackend.auth.service.dto.response.PagedResponseDto
import com.yehorsk.medicalplatformbackend.common.domain.type.NotificationId
import com.yehorsk.medicalplatformbackend.common.service.dto.ApiResponse
import com.yehorsk.medicalplatformbackend.common.service.dto.ApiResponseWithData
import com.yehorsk.medicalplatformbackend.notification.controller.dto.NotificationDto
import com.yehorsk.medicalplatformbackend.notification.service.NotificationHistoryService
import org.springframework.security.access.prepost.PreAuthorize
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

@RestController
@RequestMapping("/api/notifications")
@PreAuthorize("isAuthenticated()")
class NotificationController(
    private val notificationHistoryService: NotificationHistoryService
) {

    @GetMapping
    fun getMyNotifications(
        @RequestParam(defaultValue = "false") unreadOnly: Boolean,
        @RequestParam(defaultValue = "0") page: Int,
        @RequestParam(defaultValue = "20") size: Int
    ): ApiResponseWithData<PagedResponseDto<NotificationDto>> =
        ApiResponseWithData(notificationHistoryService.getMyNotifications(unreadOnly, page, size))

    @PostMapping("/{id}/read")
    fun markRead(@PathVariable("id") id: NotificationId):  ApiResponse {
        notificationHistoryService.markRead(id)
        return ApiResponse()
    }

    @PostMapping("/read-all")
    fun markAllRead(): ApiResponse {
        notificationHistoryService.markAllRead()
        return ApiResponse()
    }
}
