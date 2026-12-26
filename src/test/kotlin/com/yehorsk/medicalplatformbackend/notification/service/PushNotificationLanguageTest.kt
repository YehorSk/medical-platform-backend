package com.yehorsk.medicalplatformbackend.notification.service

import com.yehorsk.medicalplatformbackend.auth.database.entity.UserLang
import com.yehorsk.medicalplatformbackend.auth.database.repository.UserLanguage
import com.yehorsk.medicalplatformbackend.auth.database.repository.UserRepository
import com.yehorsk.medicalplatformbackend.common.domain.type.UserId
import com.yehorsk.medicalplatformbackend.common.i18n.testMessageSource
import com.yehorsk.medicalplatformbackend.notification.infra.database.DeviceTokenRepository
import com.yehorsk.medicalplatformbackend.notification.infra.notifications.model.UserNotificationEvent
import org.junit.jupiter.api.Test
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import org.springframework.context.ApplicationEventPublisher
import java.util.UUID
import kotlin.test.assertEquals

class PushNotificationLanguageTest {

    private val slovak = UUID.randomUUID()
    private val english = UUID.randomUUID()
    private val sent = mutableListOf<UserNotificationEvent>()
    private val users = mock(UserRepository::class.java)

    private val service = PushNotificationService(
        tokenRepository = mock(DeviceTokenRepository::class.java),
        firebaseService = mock(FirebaseNotificationService::class.java),
        eventPublisher = ApplicationEventPublisher { sent += it as UserNotificationEvent },
        notificationHistoryService = mock(NotificationHistoryService::class.java),
        userRepository = users,
        messageSource = testMessageSource()
    )

    private fun language(userId: UserId, language: UserLang) = object : UserLanguage {
        override val id = userId
        override val lang = language
    }

    private fun titles(): Map<UserId, String> {
        service.sendNewMessageNotifications(listOf(slovak, english), UUID.randomUUID(), "Jane Doe", UUID.randomUUID())
        return sent.associate { it.userIds.single() to it.title }
    }

    @Test
    fun `each recipient gets their own language`() {
        `when`(users.findLanguages(listOf(slovak, english)))
            .thenReturn(listOf(language(slovak, UserLang.SK), language(english, UserLang.EN)))

        assertEquals(mapOf(slovak to "Nová správa – Jane Doe", english to "New message from Jane Doe"), titles())
    }

    @Test
    fun `a failed language lookup still sends the push in English`() {
        `when`(users.findLanguages(listOf(slovak, english))).thenThrow(IllegalStateException("db down"))

        assertEquals(setOf("New message from Jane Doe"), titles().values.toSet())
        assertEquals(2, sent.size)
    }
}
