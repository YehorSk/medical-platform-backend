package com.yehorsk.medicalplatformbackend.chat.websocket

import com.yehorsk.medicalplatformbackend.common.i18n.testMessageSource
import com.yehorsk.medicalplatformbackend.auth.database.entity.UserRole
import com.yehorsk.medicalplatformbackend.auth.service.TermsService
import com.yehorsk.medicalplatformbackend.chat.service.MessageService
import com.yehorsk.medicalplatformbackend.common.util.JwtService
import org.mockito.ArgumentMatchers.any
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.springframework.http.HttpHeaders
import org.springframework.web.socket.CloseStatus
import org.springframework.web.socket.WebSocketSession
import tools.jackson.databind.json.JsonMapper
import java.util.UUID
import kotlin.test.Test

class ChatWebSocketTermsTest {

    private val userId = UUID.randomUUID()
    private val jwt = JwtService("dGVzdC1vbmx5LXNlY3JldC10ZXN0LW9ubHktc2VjcmV0LTEyMzQ1Ng==", 15)
    private val terms = mock(TermsService::class.java)
    private val handler = ChatWebSocketHandler(
        messageService = mock(MessageService::class.java),
        objectMapper = JsonMapper.builder().build(),
        jwtService = jwt,
        termsService = terms,
        messageSource = testMessageSource()
    )

    private fun connect(accepted: Boolean): WebSocketSession {
        `when`(terms.isAccepted(userId)).thenReturn(accepted)
        val headers = HttpHeaders()
        headers.add(HttpHeaders.AUTHORIZATION, "Bearer ${jwt.generateAccessToken(userId, UserRole.PATIENT)}")
        val session = mock(WebSocketSession::class.java)
        `when`(session.id).thenReturn("s1")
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
        verify(connect(accepted = true), never()).close(any(CloseStatus::class.java))
    }
}
