package com.yehorsk.medicalplatformbackend.notification.service

import com.yehorsk.medicalplatformbackend.audit_logs.database.model.AuditLogAction
import com.yehorsk.medicalplatformbackend.audit_logs.database.model.AuditLogOutcome
import com.yehorsk.medicalplatformbackend.audit_logs.loggedInAs
import com.yehorsk.medicalplatformbackend.audit_logs.service.AuthEventService
import com.yehorsk.medicalplatformbackend.auth.database.entity.UserRole
import com.yehorsk.medicalplatformbackend.export.service.ExportFixtures
import com.yehorsk.medicalplatformbackend.notification.exceptions.types.NotificationNotFoundException
import com.yehorsk.medicalplatformbackend.notification.infra.database.NotificationRepository
import com.yehorsk.medicalplatformbackend.notification.infra.database.model.NotificationEntity
import com.yehorsk.medicalplatformbackend.notification.infra.database.model.NotificationType
import org.mockito.ArgumentMatchers.any
import org.mockito.Mockito.mock
import org.mockito.Mockito.verify
import org.mockito.Mockito.verifyNoMoreInteractions
import org.mockito.Mockito.`when`
import org.springframework.data.domain.PageImpl
import org.springframework.data.domain.PageRequest
import java.time.Duration
import java.time.Instant
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertSame
import kotlin.test.assertTrue

class NotificationHistoryServiceTest {

    private val user = ExportFixtures.user(UserRole.PATIENT, "patient")
    private val userId = user.id!!
    private val id = UUID.randomUUID()

    private val saved = mutableListOf<NotificationEntity>()
    private val audit = mock(AuthEventService::class.java)
    private val notifications = mock(NotificationRepository::class.java).also { repo ->
        `when`(repo.save(any(NotificationEntity::class.java))).thenAnswer { call ->
            call.getArgument<NotificationEntity>(0).also { it.id = it.id ?: UUID.randomUUID(); saved += it }
        }
    }
    private val service = NotificationHistoryService(
        notifications, loggedInAs(user), audit, Duration.ofDays(30), Duration.ofDays(90)
    )

    @Test
    fun `someone else's notification looks like a missing one and stays unread`() {
        assertFailsWith<NotificationNotFoundException> { service.markRead(id) }

        verify(notifications).existsByIdAndUserId(id, userId)
        verify(audit).record(userId, AuditLogAction.NOTIFICATION_READ, AuditLogOutcome.DENIED)
        verifyNoMoreInteractions(audit)
    }

    @Test
    fun `an own notification that is already read can be marked again`() {
        `when`(notifications.existsByIdAndUserId(id, userId)).thenReturn(true)
        service.markRead(id)
        verify(audit).record(userId, AuditLogAction.NOTIFICATION_READ)
    }

    @Test
    fun `the list holds only the user's own notifications, at most 50 on a page`() {
        val own = NotificationEntity(userId, NotificationType.NEW_MESSAGE, UUID.randomUUID()).also { it.id = id }
        val page = PageRequest.of(0, 50)
        `when`(notifications.findAllByUserIdOrderByCreatedAtDesc(userId, page)).thenReturn(PageImpl(listOf(own), page, 1))
        `when`(notifications.findAllByUserIdAndReadAtIsNullOrderByCreatedAtDesc(userId, page)).thenReturn(PageImpl(emptyList(), page, 0))

        assertEquals(id, service.getMyNotifications(unreadOnly = false, page = -1, size = 1_000).content.single().id)
        assertTrue(service.getMyNotifications(unreadOnly = true, page = 0, size = 1_000).content.isEmpty())
    }

    @Test
    fun `each recipient gets one row with the type and the ID`() {
        val other = UUID.randomUUID()
        val recordId = UUID.randomUUID()

        val ids = service.record(listOf(userId, other, userId), NotificationType.MEDICAL_RECORD_CORRECTED, recordId)

        assertEquals(setOf(userId, other), ids.keys)
        assertEquals(listOf(userId, other), saved.map { it.userId })
        assertTrue(saved.all { it.type == NotificationType.MEDICAL_RECORD_CORRECTED && it.referenceId == recordId })
    }

    @Test
    fun `a repeated unread notification moves up instead of adding a row`() {
        val conversationId = UUID.randomUUID()
        val old = Instant.now().minusSeconds(3_600)
        val unread = NotificationEntity(userId, NotificationType.NEW_MESSAGE, conversationId, old).also { it.id = id }
        `when`(
            notifications.findFirstByUserIdAndTypeAndReferenceIdAndReadAtIsNull(userId, NotificationType.NEW_MESSAGE, conversationId)
        ).thenReturn(unread)

        assertEquals(mapOf(userId to id), service.record(listOf(userId), NotificationType.NEW_MESSAGE, conversationId))
        assertSame(unread, saved.single())
        assertTrue(unread.createdAt > old)
    }
}
