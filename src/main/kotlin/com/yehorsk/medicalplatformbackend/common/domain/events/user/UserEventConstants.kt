package com.yehorsk.medicalplatformbackend.common.domain.events.user

object UserEventConstants {

    const val USER_EXCHANGE = "user.events"

    const val USER_CREATED_KEY = "user.created"
    const val USER_VERIFIED = "user.verified"
    const val USER_REQUEST_RESEND_VERIFICATION = "user.request_resend_verification"
    const val USER_REQUEST_RESET_PASSWORD = "user.request_reset_password"
    const val USER_PASSWORD_CHANGED = "user.password_changed"
    const val USER_SIGNED_IN_ON_NEW_DEVICE = "user.signed_in_on_new_device"
}