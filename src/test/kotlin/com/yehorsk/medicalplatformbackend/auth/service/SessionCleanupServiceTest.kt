package com.yehorsk.medicalplatformbackend.auth.service

import com.yehorsk.medicalplatformbackend.auth.callsTo
import com.yehorsk.medicalplatformbackend.auth.database.repository.UserSessionRepository
import com.yehorsk.medicalplatformbackend.notification.service.PushNotificationService
import org.mockito.Mockito.mock
import java.time.Duration
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SessionCleanupServiceTest {

    @Test
    fun `devices without a session go at once, finished sessions after 30 days`() {
        val sessions = mock(UserSessionRepository::class.java)
        val push = mock(PushNotificationService::class.java)
        val before = Instant.now()

        SessionCleanupService(sessions, push).cleanUpExpiredSessions()

        val now = callsTo(push, "unregisterDevicesWithoutActiveSession").single().single() as Instant
        assertTrue(now in before..Instant.now())
        assertEquals(listOf<Any?>(now - Duration.ofDays(30)), callsTo(sessions, "deleteFinished").single())
    }
}
