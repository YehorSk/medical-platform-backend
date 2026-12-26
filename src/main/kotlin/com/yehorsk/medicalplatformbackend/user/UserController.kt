package com.yehorsk.medicalplatformbackend.user

import com.yehorsk.medicalplatformbackend.user.service.dto.request.UpdateLanguageRequestDto
import com.yehorsk.medicalplatformbackend.auth.service.dto.response.UserResponseDto
import com.yehorsk.medicalplatformbackend.common.api.config.AllowedWithoutTerms
import com.yehorsk.medicalplatformbackend.common.api.config.IpRateLimit
import com.yehorsk.medicalplatformbackend.common.service.dto.ApiResponse
import com.yehorsk.medicalplatformbackend.common.service.dto.ApiResponseWithData
import com.yehorsk.medicalplatformbackend.user.service.UserService
import com.yehorsk.medicalplatformbackend.user.service.dto.request.ChangePasswordRequestDto
import com.yehorsk.medicalplatformbackend.user.service.dto.request.UpdateUserRequestDto
import jakarta.validation.Valid
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import java.util.concurrent.TimeUnit

@RestController
@RequestMapping("/api/user")
class UserController(
    private val userService: UserService
) {

    @GetMapping("/me")
    @AllowedWithoutTerms
    fun me(): ApiResponseWithData<UserResponseDto> {
        return userService.me()
    }

    @PostMapping("/accept-terms")
    @AllowedWithoutTerms
    fun acceptTerms(): ApiResponseWithData<UserResponseDto> {
        return userService.acceptTerms()
    }

    @PostMapping("/update")
    fun updateUserData(@Valid @RequestBody request: UpdateUserRequestDto): ApiResponseWithData<UserResponseDto> {
        return userService.updateUserData(request)
    }

    @PostMapping("/language")
    @AllowedWithoutTerms
    fun updateLanguage(@Valid @RequestBody request: UpdateLanguageRequestDto): ApiResponseWithData<UserResponseDto> {
        return userService.updateLanguage(request)
    }

    @PostMapping("/change-password")
    @AllowedWithoutTerms
    @IpRateLimit(
        requests = 10,
        duration = 1L,
        unit = TimeUnit.HOURS
    )
    fun changePassword(@Valid @RequestBody request: ChangePasswordRequestDto): ApiResponse {
        return userService.changePassword(request)
    }

}