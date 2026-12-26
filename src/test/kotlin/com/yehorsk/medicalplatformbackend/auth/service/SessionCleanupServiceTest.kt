package com.yehorsk.medicalplatformbackend.auth.service

import com.yehorsk.medicalplatformbackend.auth.callsTo
import com.yehorsk.medicalplatformbackend.auth.database.repository.RefreshTokenRepository
import com.yehorsk.medicalplatformbackend.notification.service.PushNotificationService
import org.mockito.Mockito.mock
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SessionCleanupServiceTest {

    @Test
    fun `expired sessions and their devices are removed as of the same moment`() {
        val tokens = mock(RefreshTokenRepository::class.java)
        val push = mock(PushNotificationService::class.java)
        val before = Instant.now()

        SessionCleanupService(tokens, push).cleanUpExpiredSessions()

        val expiredAt = callsTo(tokens, "deleteExpired").single().single() as Instant
        assertTrue(expiredAt in before..Instant.now())
        assertEquals(listOf<Any?>(expiredAt), callsTo(push, "unregisterDevicesWithoutActiveSession").single())
    }
}
