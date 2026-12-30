package com.yehorsk.medicalplatformbackend.auth.service

import com.yehorsk.medicalplatformbackend.audit_logs.database.model.AuditLogAction
import com.yehorsk.medicalplatformbackend.audit_logs.database.model.AuditLogOutcome
import com.yehorsk.medicalplatformbackend.audit_logs.service.AuthEventService
import com.yehorsk.medicalplatformbackend.auth.FakeSessions
import com.yehorsk.medicalplatformbackend.auth.TEST_JWT_SECRET
import com.yehorsk.medicalplatformbackend.auth.callsTo
import com.yehorsk.medicalplatformbackend.auth.database.entity.SessionEndReason
import com.yehorsk.medicalplatformbackend.auth.database.entity.UserEntity
import com.yehorsk.medicalplatformbackend.auth.database.entity.UserRole
import com.yehorsk.medicalplatformbackend.auth.database.entity.UserSessionEntity
import com.yehorsk.medicalplatformbackend.auth.exceptions.types.SessionNotFoundException
import com.yehorsk.medicalplatformbackend.auth.service.dto.response.SessionResponseDto
import com.yehorsk.medicalplatformbackend.auth.sha256
import com.yehorsk.medicalplatformbackend.auth.testUser
import com.yehorsk.medicalplatformbackend.common.domain.events.user.UserEvent
import com.yehorsk.medicalplatformbackend.common.infra.EventPublisher
import com.yehorsk.medicalplatformbackend.common.util.JwtService
import com.yehorsk.medicalplatformbackend.notification.service.PushNotificationService
import org.mockito.Mockito.mock
import org.mockito.Mockito.verify
import org.springframework.context.ApplicationEventPublisher
import java.time.Duration
import java.time.Instant
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SessionServiceTest {

    private val store = FakeSessions()
    private val jwt = JwtService(TEST_JWT_SECRET, 15)
    private val push = mock(PushNotificationService::class.java)
    private val audit = mock(AuthEventService::class.java)
    private val events = mock(EventPublisher::class.java)
    private val ended = mutableListOf<UUID>()
    private val service = SessionService(
        store.repository, jwt, push, audit, events,
        ApplicationEventPublisher { ended += (it as SessionsEndedEvent).sessionIds }
    )

    private val patient = testUser()
    private val doctor = testUser(UserRole.DOCTOR)

    private fun session(tokens: SessionTokens): UserSessionEntity =
        store.rows.getValue(jwt.getSessionIdFromToken(tokens.accessToken))

    private fun start(user: UserEntity, deviceId: UUID? = null) = session(service.start(user, deviceId))

    private fun assertEnded(session: UserSessionEntity, reason: SessionEndReason) {
        assertEquals(reason, session.endReason)
        assertFalse(service.isActive(session.id, session.userId))
        assertTrue(session.id in ended, "sockets must be closed")
        verify(push).unregisterSessionDevices(session.id)
    }

    private fun revocations() = callsTo(audit, "recordInTransaction").filter { AuditLogAction.SESSION_REVOKED in it }

    @Test
    fun `a new session lasts 30 days and stores only the refresh token's hash`() {
        val tokens = service.start(patient, null)
        val session = session(tokens)

        assertTrue(service.isActive(session.id, patient.id!!))
        assertFalse(service.isActive(session.id, doctor.id!!), "a session belongs to one user")
        assertEquals(session.id, jwt.getSessionIdFromToken(tokens.refreshToken))
        assertEquals(sha256(tokens.refreshToken), session.refreshTokenHash)
        assertEquals(Duration.ofDays(30), Duration.between(session.createdAt, session.expiresAt))
        verify(store.repository).lockUser(patient.id!!)
    }

    private fun emails() = callsTo(events, "publishAfterCommit").map { (it.single() as UserEvent.SignedInOnNewDevice).userId }

    @Test
    fun `every role can have many sessions at once`() {
        listOf(patient, doctor, testUser(UserRole.ADMIN)).forEach { user ->
            val all = List(20) { start(user, UUID.randomUUID()) }
            assertEquals(all.map { it.id }, store.active.filter { it.userId == user.id }.map { it.id })
        }
        assertEquals(emptyList(), ended)
    }

    @Test
    fun `the same device replaces only its own session`() {
        val phone = UUID.randomUUID()
        val desktop = start(patient, UUID.randomUUID())
        val otherUser = start(doctor, phone)
        val first = start(patient, phone)
        val second = start(patient, phone)

        assertEnded(first, SessionEndReason.SAME_DEVICE_LOGIN)
        assertEquals(setOf(desktop.id, otherUser.id, second.id), store.active.map { it.id }.toSet())
        assertEquals(
            listOf<Any?>(patient.id, AuditLogAction.SESSION_REVOKED, AuditLogOutcome.SUCCESS, "session=${first.id}, reason=SAME_DEVICE_LOGIN"),
            revocations().single()
        )
    }

    @Test
    fun `a new device is emailed once, also when it signs in again after logging out`() {
        val phone = UUID.randomUUID()
        val session = start(patient, phone)
        assertEquals(listOf(patient.id), emails())

        start(patient, phone).also { service.logout(it.id, patient.id!!) }
        start(patient, phone)
        assertEquals(1, emails().size)

        start(patient, UUID.randomUUID())
        assertEquals(2, emails().size)
        start(doctor, session.deviceId)
        assertEquals(doctor.id, emails().last(), "another user's device is new for this account")
    }

    @Test
    fun `the sign-in event names the new session and whether another device is signed in`() {
        val first = start(patient, UUID.randomUUID())
        val second = start(patient, UUID.randomUUID())
        assertEquals(
            listOf(first.id to false, second.id to true),
            callsTo(events, "publishAfterCommit").map { (it.single() as UserEvent.SignedInOnNewDevice).run { sessionId to otherDevicesSignedIn } }
        )
    }

    @Test
    fun `a login without a device ID is always emailed`() {
        repeat(2) { start(patient) }
        assertEquals(listOf(patient.id, patient.id), emails())
    }

    @Test
    fun `the list shows the user's active sessions, the last used first`() {
        val phone = session(service.start(patient, UUID.randomUUID(), "  Pixel\u0000 8\n"))
        val desktop = session(service.start(patient, null, " "))
        start(doctor)
        start(patient).also { service.logout(it.id, patient.id!!) }
        start(patient).expiresAt = Instant.now().minusSeconds(1)
        phone.refreshedAt = Instant.now().plusSeconds(60)

        assertEquals(
            listOf(
                SessionResponseDto(phone.id, "Pixel 8", phone.createdAt, phone.refreshedAt, current = false),
                SessionResponseDto(desktop.id, null, desktop.createdAt, desktop.refreshedAt, current = true),
            ),
            service.list(patient.id!!, desktop.id)
        )
    }

    @Test
    fun `a user ends the session they picked`() {
        val (phone, desktop) = start(patient) to start(patient)
        service.endOne(phone.id, patient.id!!)

        assertEnded(phone, SessionEndReason.LOGOUT)
        assertEquals(listOf(desktop.id), store.active.map { it.id })
        assertEquals("session=${phone.id}, reason=LOGOUT", revocations().single().last())
    }

    @Test
    fun `other users' sessions, ended and unknown ones can't be ended`() {
        val foreign = start(doctor)
        val gone = start(patient).also { service.logout(it.id, patient.id!!) }

        listOf(foreign.id, gone.id, UUID.randomUUID()).forEach {
            assertFailsWith<SessionNotFoundException> { service.endOne(it, patient.id!!) }
        }
        assertTrue(service.isActive(foreign.id, doctor.id!!))
        assertEquals(emptyList(), revocations())
    }

    @Test
    fun `ending the other sessions keeps the current one and other users'`() {
        val old = List(3) { start(patient) }
        val current = start(patient)
        val foreign = start(doctor)
        service.endOthers(patient.id!!, current.id)

        old.forEach { assertEnded(it, SessionEndReason.LOGOUT) }
        assertEquals(listOf(current.id, foreign.id), store.active.map { it.id })
        assertEquals(3, revocations().size)
    }

    @Test
    fun `refresh keeps the session and replaces the token`() {
        val tokens = service.start(patient, null)
        val session = session(tokens)
        session.expiresAt = Instant.now().plusSeconds(60)
        val renewed = assertNotNull(service.refresh(patient, tokens.refreshToken))

        assertNotEquals(tokens.refreshToken, renewed.refreshToken)
        assertEquals(session.id, jwt.getSessionIdFromToken(renewed.accessToken))
        assertEquals(sha256(renewed.refreshToken), session.refreshTokenHash)
        assertTrue(session.expiresAt > Instant.now().plus(Duration.ofDays(29)))
        assertNotNull(service.refresh(patient, renewed.refreshToken))
    }

    @Test
    fun `repeating a refresh right away is refused but keeps the session`() {
        val tokens = service.start(patient, null)
        val renewed = service.refresh(patient, tokens.refreshToken)!!

        assertNull(service.refresh(patient, tokens.refreshToken))
        verify(audit).recordInTransaction(
            patient.id!!, AuditLogAction.SESSION_REFRESH, AuditLogOutcome.DENIED, "Refresh token already used or revoked"
        )
        assertNotNull(service.refresh(patient, renewed.refreshToken))
    }

    @Test
    fun `a replaced token used later ends the session`() {
        val tokens = service.start(patient, null)
        val renewed = service.refresh(patient, tokens.refreshToken)!!
        session(tokens).refreshedAt = Instant.now().minusSeconds(31)

        assertNull(service.refresh(patient, tokens.refreshToken))
        assertEnded(session(tokens), SessionEndReason.TOKEN_REUSED)
        assertNull(service.refresh(patient, renewed.refreshToken))
        assertTrue(revocations().single().none { tokens.refreshToken in it.toString() })
    }

    @Test
    fun `a token replaced twice ends the session even right away`() {
        val tokens = service.start(patient, null)
        service.refresh(patient, service.refresh(patient, tokens.refreshToken)!!.refreshToken)

        assertNull(service.refresh(patient, tokens.refreshToken))
        assertEnded(session(tokens), SessionEndReason.TOKEN_REUSED)
    }

    @Test
    fun `expired sessions can't be used or refreshed`() {
        val tokens = service.start(patient, null)
        session(tokens).expiresAt = Instant.now().minusSeconds(1)

        assertFalse(service.isActive(session(tokens).id, patient.id!!))
        assertNull(service.refresh(patient, tokens.refreshToken))
        start(patient)
        assertEquals(emptyList(), ended)
    }

    @Test
    fun `logout ends one session, and only the user's own`() {
        val (phone, desktop) = start(doctor) to start(doctor)
        service.logout(phone.id, patient.id!!)
        assertEquals(2, store.active.size)

        service.logout(phone.id, doctor.id!!)
        assertEnded(phone, SessionEndReason.LOGOUT)
        assertEquals(listOf(desktop.id), store.active.map { it.id })
    }

    @Test
    fun `ending all sessions leaves other users signed in`() {
        val mine = listOf(start(doctor), start(doctor))
        val other = start(patient)
        service.endAll(doctor.id!!, SessionEndReason.PASSWORD_CHANGED)

        mine.forEach { assertEnded(it, SessionEndReason.PASSWORD_CHANGED) }
        assertEquals(listOf(other.id), store.active.map { it.id })
    }
}
