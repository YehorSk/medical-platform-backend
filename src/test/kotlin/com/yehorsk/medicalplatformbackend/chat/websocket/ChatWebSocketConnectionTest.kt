package com.yehorsk.medicalplatformbackend.chat.websocket

import com.yehorsk.medicalplatformbackend.common.i18n.testMessageSource
import com.yehorsk.medicalplatformbackend.auth.callsTo
import com.yehorsk.medicalplatformbackend.auth.database.entity.UserRole
import com.yehorsk.medicalplatformbackend.auth.service.SessionService
import com.yehorsk.medicalplatformbackend.auth.service.SessionsEndedEvent
import com.yehorsk.medicalplatformbackend.auth.service.TermsService
import com.yehorsk.medicalplatformbackend.chat.service.MessageService
import com.yehorsk.medicalplatformbackend.common.util.JwtService
import com.yehorsk.medicalplatformbackend.notification.infra.notifications.model.UserNotificationEvent
import org.mockito.ArgumentMatchers.any
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.Mockito.verifyNoInteractions
import org.mockito.Mockito.`when`
import org.springframework.http.HttpHeaders
import org.springframework.web.socket.CloseStatus
import org.springframework.web.socket.TextMessage
import org.springframework.web.socket.WebSocketSession
import tools.jackson.databind.json.JsonMapper
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals

class ChatWebSocketConnectionTest {

    private val userId = UUID.randomUUID()
    private val sessionId = UUID.randomUUID()
    private val ended = CloseStatus.POLICY_VIOLATION.withReason("Session ended")
    private val jwt = JwtService("dGVzdC1vbmx5LXNlY3JldC10ZXN0LW9ubHktc2VjcmV0LTEyMzQ1Ng==", 15)
    private val terms = mock(TermsService::class.java)
    private val sessions = mock(SessionService::class.java)
    private val messages = mock(MessageService::class.java)
    private val handler = ChatWebSocketHandler(
        messageService = messages,
        objectMapper = JsonMapper.builder().build(),
        jwtService = jwt,
        termsService = terms,
        sessionService = sessions,
        messageSource = testMessageSource()
    )

    private fun connect(accepted: Boolean = true, active: Boolean = true, sid: UUID = sessionId): WebSocketSession {
        `when`(terms.isAccepted(userId)).thenReturn(accepted)
        `when`(sessions.isActive(sid, userId)).thenReturn(active)
        val headers = HttpHeaders()
        headers.add(HttpHeaders.AUTHORIZATION, "Bearer ${jwt.generateAccessToken(userId, UserRole.PATIENT, sid)}")
        val session = mock(WebSocketSession::class.java)
        `when`(session.id).thenReturn("ws-$sid")
        `when`(session.handshakeHeaders).thenReturn(headers)
        handler.afterConnectionEstablished(session)
        return session
    }

    @Test
    fun `connection is closed when terms are not accepted`() {
        verify(connect(accepted = false)).close(CloseStatus.POLICY_VIOLATION.withReason("Terms not accepted"))
    }

    @Test
    fun `connection stays open when terms are accepted`() {
        verify(connect(), never()).close(any(CloseStatus::class.java))
    }

    @Test
    fun `connection with an ended session is closed`() {
        verify(connect(active = false)).close(ended)
    }

    @Test
    fun `a notification can leave out one session`() {
        val newSession = UUID.randomUUID()
        val old = connect()
        val new = connect(sid = newSession)
        listOf(old, new).forEach { `when`(it.isOpen).thenReturn(true) }

        handler.onUserNotification(UserNotificationEvent(listOf(userId), "t", "b", emptyMap(), exceptSessionId = newSession))
        assertEquals(listOf(1, 0), listOf(old, new).map { callsTo(it, "sendMessage").size })
        handler.onUserNotification(UserNotificationEvent(listOf(userId), "t", "b", emptyMap()))
        assertEquals(listOf(2, 1), listOf(old, new).map { callsTo(it, "sendMessage").size })
    }

    @Test
    fun `ending a session closes only its own socket, which can't send any more`() {
        val socket = connect()
        val other = connect(sid = UUID.randomUUID())
        handler.onSessionsEnded(SessionsEndedEvent(setOf(sessionId)))

        verify(socket).close(ended)
        verify(other, never()).close(any(CloseStatus::class.java))
        handler.handleMessage(socket, TextMessage("""{"type":"NEW_MESSAGE","payload":"{}"}"""))
        verifyNoInteractions(messages)
    }
}
