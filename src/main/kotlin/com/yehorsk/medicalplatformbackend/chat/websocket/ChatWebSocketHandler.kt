package com.yehorsk.medicalplatformbackend.chat.websocket

import java.util.Locale
import org.springframework.context.MessageSource
import com.yehorsk.medicalplatformbackend.common.i18n.resolve
import com.yehorsk.medicalplatformbackend.common.i18n.LocalizedText
import com.yehorsk.medicalplatformbackend.auth.database.entity.UserLang
import com.yehorsk.medicalplatformbackend.common.i18n.localized
import com.yehorsk.medicalplatformbackend.audit_logs.service.AuditClient
import tools.jackson.core.JacksonException
import com.yehorsk.medicalplatformbackend.chat.service.ConversationService
import com.yehorsk.medicalplatformbackend.chat.service.MessageService
import com.yehorsk.medicalplatformbackend.chat.service.dto.request.SendMessageRequestDto
import com.yehorsk.medicalplatformbackend.chat.service.dto.ws.ErrorDto
import com.yehorsk.medicalplatformbackend.chat.service.dto.ws.IncomingWebSocketMessage
import com.yehorsk.medicalplatformbackend.chat.service.dto.ws.NotificationDto
import com.yehorsk.medicalplatformbackend.chat.service.dto.ws.IncomingWebSocketMessageType
import com.yehorsk.medicalplatformbackend.chat.service.dto.ws.OutgoingWebSocketMessage
import com.yehorsk.medicalplatformbackend.chat.service.dto.ws.OutgoingWebSocketMessageType
import com.yehorsk.medicalplatformbackend.auth.exceptions.types.InvalidTokenException
import com.yehorsk.medicalplatformbackend.auth.service.SessionService
import com.yehorsk.medicalplatformbackend.auth.service.SessionsEndedEvent
import com.yehorsk.medicalplatformbackend.auth.service.TermsService
import com.yehorsk.medicalplatformbackend.chat.service.exceptions.types.ConversationNotActiveException
import com.yehorsk.medicalplatformbackend.chat.service.exceptions.types.ConversationNotFoundException
import com.yehorsk.medicalplatformbackend.common.domain.type.ConversationId
import com.yehorsk.medicalplatformbackend.common.domain.type.SessionId
import com.yehorsk.medicalplatformbackend.common.domain.type.UserId
import com.yehorsk.medicalplatformbackend.common.util.JwtService
import com.yehorsk.medicalplatformbackend.notification.infra.notifications.model.UserNotificationEvent
import org.slf4j.LoggerFactory
import org.springframework.context.event.EventListener
import org.springframework.http.HttpHeaders
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component
import org.springframework.transaction.event.TransactionalEventListener
import org.springframework.web.socket.CloseStatus
import org.springframework.web.socket.PingMessage
import org.springframework.web.socket.PongMessage
import org.springframework.web.socket.TextMessage
import org.springframework.web.socket.WebSocketSession
import org.springframework.web.socket.handler.ConcurrentWebSocketSessionDecorator
import org.springframework.web.socket.handler.TextWebSocketHandler
import tools.jackson.databind.ObjectMapper
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap

@Component
class ChatWebSocketHandler(
    private val messageService: MessageService,
    private val objectMapper: ObjectMapper,
    private val jwtService: JwtService,
    private val termsService: TermsService,
    private val sessionService: SessionService,
    private val messageSource: MessageSource
) : TextWebSocketHandler() {

    companion object {
        private val SESSION_ENDED = CloseStatus.POLICY_VIOLATION.withReason("Session ended")
        private const val PING_INTERVAL_MS = 30_000L
        private const val PONG_TIMEOUT_MS = 60_000L
        private const val MAX_CONTENT_LENGTH = 2000
        private const val SEND_TIME_LIMIT_MS = 5_000
        private const val SEND_BUFFER_LIMIT = 64 * 1024
    }

    private val logger = LoggerFactory.getLogger(javaClass)

    private val sessions = ConcurrentHashMap<String, UserSession>()
    private val userToSessions = ConcurrentHashMap<UserId, MutableSet<String>>()

    override fun afterConnectionEstablished(session: WebSocketSession) {
        val authHeader = session.handshakeHeaders.getFirst(HttpHeaders.AUTHORIZATION)
        if (authHeader == null) {
            logger.warn("Session {} closed: missing Authorization header", session.id)
            session.close(CloseStatus.POLICY_VIOLATION.withReason("Authentication failed"))
            return
        }

        val (userId, sessionId, tokenExpiresAt) = try {
            if (!jwtService.validateAccessToken(authHeader)) throw InvalidTokenException()
            Triple(
                jwtService.getUserIdFromToken(authHeader),
                jwtService.getSessionIdFromToken(authHeader),
                jwtService.getExpirationFromToken(authHeader)
            )
        } catch (e: Exception) {
            logger.warn("Session {} closed: invalid token", session.id)
            session.close(CloseStatus.POLICY_VIOLATION.withReason("Authentication failed"))
            return
        }

        // MVC interceptors don't run on the handshake, so the Terms gate is repeated here
        if (!termsService.isAccepted(userId)) {
            logger.info("Session {} closed: terms not accepted by user {}", session.id, userId)
            session.close(CloseStatus.POLICY_VIOLATION.withReason("Terms not accepted"))
            return
        }

        val safeSession = ConcurrentWebSocketSessionDecorator(
            session, SEND_TIME_LIMIT_MS, SEND_BUFFER_LIMIT
        )

        sessions[session.id] = UserSession(
            userId = userId,
            sessionId = sessionId,
            session = safeSession,
            tokenExpiresAt = tokenExpiresAt,
            locale = (UserLang.fromAcceptLanguage(session.handshakeHeaders.getFirst(HttpHeaders.ACCEPT_LANGUAGE))
                ?: UserLang.EN).locale
        )
        userToSessions.computeIfAbsent(userId) { ConcurrentHashMap.newKeySet() }.add(session.id)

        // Checked only once the socket is listed, so a session ending at this moment can't be missed
        if (!sessionService.isActive(sessionId, userId)) {
            closeEnded(session)
            return
        }

        logger.info("WebSocket connected: user={}", userId)
    }

    override fun afterConnectionClosed(session: WebSocketSession, status: CloseStatus) {
        val userSession = sessions.remove(session.id) ?: return
        userToSessions.computeIfPresent(userSession.userId) { _, ids ->
            ids.remove(session.id)
            ids.takeIf { it.isNotEmpty() }
        }
        logger.info("WebSocket closed: user={}", userSession.userId)
    }

    override fun handleTransportError(session: WebSocketSession, exception: Throwable) {
        logger.warn("Transport error for session {}: {}", session.id, exception.message)
        runCatching { session.close(CloseStatus.SERVER_ERROR.withReason("Transport error")) }
    }

    override fun handleTextMessage(session: WebSocketSession, message: TextMessage) {
        val userSession = sessions[session.id] ?: return

        if (closeIfTokenExpired(userSession)) return

        try {
            val incoming = objectMapper.readValue(message.payload, IncomingWebSocketMessage::class.java)
            when (incoming.type) {
                IncomingWebSocketMessageType.NEW_MESSAGE -> {
                    val request = objectMapper.readValue(incoming.payload, SendMessageRequestDto::class.java)
                    handleSendMessage(userSession, request)
                }
            }
        } catch (e: JacksonException) {
            logger.warn("Invalid JSON from user={}", userSession.userId)
            sendError(userSession, "INVALID_JSON", localized("error.chat.invalid-json"))
        } catch (e: ConversationNotFoundException) {
            logger.warn("Forbidden chat access attempt: user={}", userSession.userId)
            sendError(userSession, "FORBIDDEN", localized("error.chat.unavailable"))
        } catch (e: ConversationNotActiveException) {
            sendError(userSession, "CONVERSATION_NOT_ACTIVE", localized("error.conversation.not-active"))
        } catch (e: Exception) {
            logger.error("Failed to handle message from user={}", userSession.userId, e)
            sendError(userSession, "INTERNAL_ERROR", localized("error.chat.internal"))
        }
    }

    private fun handleSendMessage(userSession: UserSession, request: SendMessageRequestDto) {
        val content = request.content.trim()
        if (content.isEmpty() || content.length > MAX_CONTENT_LENGTH) {
            sendError(userSession, "INVALID_CONTENT", localized("error.chat.invalid-content"))
            return
        }

        val sent = messageService.sendMessage(
            senderId = userSession.userId,
            request = request.copy(content = content),
            client = AuditClient(
                ipAddress = userSession.session.remoteAddress?.address?.hostAddress,
                userAgent = userSession.session.handshakeHeaders.getFirst(HttpHeaders.USER_AGENT)
            )
        )

        val json = objectMapper.writeValueAsString(
            OutgoingWebSocketMessage(
                type = OutgoingWebSocketMessageType.NEW_MESSAGE,
                payload = objectMapper.writeValueAsString(sent.message)
            )
        )

        sendToUsers(sent.participantIds, json)
    }

    override fun handlePongMessage(session: WebSocketSession, message: PongMessage) {
        sessions.computeIfPresent(session.id) { _, us ->
            us.copy(lastPongTimestamp = System.currentTimeMillis())
        }
    }

    @Scheduled(fixedDelay = PING_INTERVAL_MS)
    fun pingClients() {
        val now = System.currentTimeMillis()

        sessions.toMap().forEach { (sessionId, userSession) ->
            try {
                if (!userSession.session.isOpen) return@forEach
                if (closeIfTokenExpired(userSession)) return@forEach

                if (now - userSession.lastPongTimestamp > PONG_TIMEOUT_MS) {
                    logger.warn("Session {} timed out", sessionId)
                    userSession.session.close(CloseStatus.GOING_AWAY.withReason("Ping timeout"))
                } else {
                    userSession.session.sendMessage(PingMessage())
                }
            } catch (e: Exception) {
                logger.warn("Ping failed for session {}: {}", sessionId, e.message)
                runCatching { userSession.session.close(CloseStatus.SERVER_ERROR) }
            }
        }
    }

    @TransactionalEventListener(fallbackExecution = true)
    fun onConversationAccessRevoked(event: ConversationAccessRevokedEvent) {
        val json = objectMapper.writeValueAsString(
            OutgoingWebSocketMessage(
                type = OutgoingWebSocketMessageType.ACCESS_REVOKED,
                payload = objectMapper.writeValueAsString(mapOf("conversationId" to event.conversationId))
            )
        )

        sendToUsers(event.participantIds, json)
    }

    @TransactionalEventListener(fallbackExecution = true)
    fun onSessionsEnded(event: SessionsEndedEvent) {
        sessions.values.filter { it.sessionId in event.sessionIds }.forEach { closeEnded(it.session) }
    }

    @EventListener
    fun onUserNotification(event: UserNotificationEvent) {
        val json = objectMapper.writeValueAsString(
            OutgoingWebSocketMessage(
                type = OutgoingWebSocketMessageType.NOTIFICATION,
                payload = objectMapper.writeValueAsString(
                    NotificationDto(title = event.title, body = event.body, data = event.data)
                )
            )
        )

        sendToUsers(event.userIds, json, event.exceptSessionId)
    }

    private fun sendToUsers(userIds: Collection<UserId>, json: String, exceptSessionId: SessionId? = null) {
        userIds.distinct().forEach { userId ->
            userToSessions[userId]?.forEach { socketId ->
                sessions[socketId]
                    ?.takeIf { exceptSessionId == null || it.sessionId != exceptSessionId }
                    ?.let { sendSafely(it.session, json) }
            }
        }
    }

    private fun closeIfTokenExpired(userSession: UserSession): Boolean {
        if (Instant.now().isBefore(userSession.tokenExpiresAt)) return false

        logger.info("Session {} closed: access token expired", userSession.session.id)
        runCatching { userSession.session.close(CloseStatus.POLICY_VIOLATION.withReason("Token expired")) }
        return true
    }

    private fun closeEnded(session: WebSocketSession) {
        afterConnectionClosed(session, SESSION_ENDED)
        runCatching { session.close(SESSION_ENDED) }
    }

    private fun sendError(userSession: UserSession, code: String, text: LocalizedText) {
        val json = objectMapper.writeValueAsString(
            OutgoingWebSocketMessage(
                type = OutgoingWebSocketMessageType.ERROR,
                payload = objectMapper.writeValueAsString(ErrorDto(code, messageSource.resolve(text, userSession.locale)))
            )
        )
        sendSafely(userSession.session, json)
    }

    private fun sendSafely(session: WebSocketSession, json: String) {
        try {
            if (session.isOpen) session.sendMessage(TextMessage(json))
        } catch (e: Exception) {
            logger.warn("Could not send to session {}: {}", session.id, e.message)
        }
    }

    private data class UserSession(
        val userId: UserId,
        val sessionId: SessionId,
        val session: WebSocketSession,
        val tokenExpiresAt: Instant,
        val locale: Locale,
        val lastPongTimestamp: Long = System.currentTimeMillis()
    )
}