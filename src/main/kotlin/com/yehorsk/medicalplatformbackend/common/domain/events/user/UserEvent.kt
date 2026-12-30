package com.yehorsk.medicalplatformbackend.common.domain.events.user

import com.yehorsk.medicalplatformbackend.auth.database.entity.UserLang
import com.yehorsk.medicalplatformbackend.common.domain.events.MedConnectEvent
import com.yehorsk.medicalplatformbackend.common.domain.type.SessionId
import com.yehorsk.medicalplatformbackend.common.domain.type.UserId
import java.time.Instant
import java.util.UUID

sealed class UserEvent(
    override val eventId: String = UUID.randomUUID().toString(),
    override val exchange: String = UserEventConstants.USER_EXCHANGE,
    override val occurredAt: Instant = Instant.now(),
): MedConnectEvent {

    data class Created(
        val userId: UserId,
        val email: String,
        val username: String,
        val verificationToken: String,
        val lang: UserLang = UserLang.EN,
        override val eventKey: String = UserEventConstants.USER_CREATED_KEY
    ): UserEvent(), MedConnectEvent

    data class Verified(
        val userId: UserId,
        val email: String,
        val username: String,
        override val eventKey: String = UserEventConstants.USER_VERIFIED
    ): UserEvent(), MedConnectEvent

    data class RequestResendVerification(
        val userId: UserId,
        val email: String,
        val username: String,
        val verificationToken: String,
        val lang: UserLang = UserLang.EN,
        override val eventKey: String = UserEventConstants.USER_REQUEST_RESEND_VERIFICATION
    ): UserEvent(), MedConnectEvent

    data class RequestResetPassword(
        val userId: UserId,
        val email: String,
        val username: String,
        val passwordResetToken: String,
        val expiresInMinutes: Long,
        val lang: UserLang = UserLang.EN,
        override val eventKey: String = UserEventConstants.USER_REQUEST_RESET_PASSWORD
    ): UserEvent(), MedConnectEvent

    // No personal data; the listener loads the email address itself
    data class PasswordChanged(
        val userId: UserId,
        // The language used on the reset screen; null means the one saved in the account
        val lang: UserLang? = null,
        override val eventKey: String = UserEventConstants.USER_PASSWORD_CHANGED
    ): UserEvent(), MedConnectEvent

    // A login on a device the account has no stored session for. No personal data; the listener loads the email address itself
    data class SignedInOnNewDevice(
        val userId: UserId,
        val sessionId: SessionId,
        // False if there is no other device a push could reach
        val otherDevicesSignedIn: Boolean,
        override val eventKey: String = UserEventConstants.USER_SIGNED_IN_ON_NEW_DEVICE
    ): UserEvent(), MedConnectEvent
}
