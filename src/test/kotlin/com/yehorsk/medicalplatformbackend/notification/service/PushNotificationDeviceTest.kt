package com.yehorsk.medicalplatformbackend.notification.service

import com.yehorsk.medicalplatformbackend.auth.callsTo
import com.yehorsk.medicalplatformbackend.auth.database.repository.UserRepository
import com.yehorsk.medicalplatformbackend.common.i18n.testMessageSource
import com.yehorsk.medicalplatformbackend.notification.infra.database.DeviceTokenRepository
import com.yehorsk.medicalplatformbackend.notification.infra.database.model.DeviceTokenEntity
import com.yehorsk.medicalplatformbackend.notification.infra.database.model.PlatformEntity
import com.yehorsk.medicalplatformbackend.notification.infra.notifications.model.PushNotification
import com.yehorsk.medicalplatformbackend.notification.infra.notifications.model.PushNotificationSendResult
import com.yehorsk.medicalplatformbackend.notification.infra.notifications.model.UserNotificationEvent
import org.mockito.ArgumentMatchers.any
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import org.springframework.context.ApplicationEventPublisher
import org.springframework.test.util.ReflectionTestUtils
import java.util.UUID
import java.util.concurrent.ConcurrentSkipListMap
import kotlin.test.Test
import kotlin.test.assertEquals

class PushNotificationDeviceTest {

    private val userId = UUID.randomUUID()
    private val sessionId = UUID.randomUUID()
    private val devices = mock(DeviceTokenRepository::class.java).also {
        `when`(it.save(any(DeviceTokenEntity::class.java))).thenAnswer { call -> call.getArgument(0) }
    }

    private val live = mutableListOf<UserNotificationEvent>()

    // Every push fails for now, so all of them are kept for another attempt
    private val firebase = mock(FirebaseNotificationService::class.java) { call ->
        val push = call.arguments.firstOrNull() as? PushNotification
        push?.let { PushNotificationSendResult(emptyList(), it.recipients, emptyList()) } ?: true
    }
    private val service = PushNotificationService(
        devices, firebase, ApplicationEventPublisher { live += it as UserNotificationEvent }, mock(NotificationHistoryService::class.java),
        mock(UserRepository::class.java), testMessageSource()
    )

    private fun device(token: String, owner: UUID = userId, session: UUID = sessionId) =
        DeviceTokenEntity(userId = owner, sessionId = session, token = token, platform = PlatformEntity.ANDROID)

    /** Makes every waiting push due now. */
    private fun retryNow() {
        @Suppress("UNCHECKED_CAST")
        val pending = ReflectionTestUtils.getField(service, "pendingRetries") as ConcurrentSkipListMap<Long, Any>
        val waiting = pending.values.toList()
        pending.clear()
        waiting.forEachIndexed { index, retry -> pending[index.toLong()] = retry }
        service.processRetries()
    }

    private fun attempts() = callsTo(firebase, "sendNotification")
        .map { (push) -> (push as PushNotification).recipients.map { it.token } }

    @Test
    fun `a retry skips devices that were signed out or taken over`() {
        `when`(devices.findByUserIdIn(listOf(userId))).thenReturn(listOf(device("kept"), device("signed-out")))
        service.sendNewMessageNotifications(listOf(userId), UUID.randomUUID(), "Jane", UUID.randomUUID())

        `when`(devices.findByUserIdIn(listOf(userId))).thenReturn(listOf(device("kept")))
        retryNow()
        `when`(devices.findByUserIdIn(listOf(userId))).thenReturn(emptyList())
        retryNow()

        assertEquals(listOf(listOf("kept", "signed-out"), listOf("kept")), attempts())
    }

    @Test
    fun `a new sign-in is pushed to the other devices only, also on a retry`() {
        val newSession = UUID.randomUUID()
        `when`(devices.findByUserIdIn(listOf(userId))).thenReturn(listOf(device("old"), device("new", session = newSession)))
        service.sendNewSignInNotification(userId, newSession)
        retryNow()

        assertEquals(listOf(listOf("old"), listOf("old")), attempts())
        assertEquals(newSession, live.single().exceptSessionId)
        assertEquals(mapOf("type" to "NEW_SIGN_IN", "sessionId" to newSession.toString()), live.single().data)
    }

    @Test
    fun `a device is registered for the current session and moves to a new one`() {
        service.registerDevice(userId, sessionId, "token", PlatformEntity.ANDROID)
        val saved = callsTo(devices, "save").single().single() as DeviceTokenEntity
        assertEquals(sessionId, saved.sessionId)

        `when`(devices.findByToken("token")).thenReturn(saved)
        val (nextUser, nextSession) = UUID.randomUUID() to UUID.randomUUID()
        service.registerDevice(nextUser, nextSession, "token", PlatformEntity.ANDROID)
        assertEquals(nextUser to nextSession, saved.userId to saved.sessionId)
    }
}
