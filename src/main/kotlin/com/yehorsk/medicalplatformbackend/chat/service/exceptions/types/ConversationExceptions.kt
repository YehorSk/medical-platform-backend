package com.yehorsk.medicalplatformbackend.chat.service.exceptions.types

import com.yehorsk.medicalplatformbackend.common.i18n.localized
import com.yehorsk.medicalplatformbackend.common.domain.exceptions.AppException

import org.springframework.http.HttpStatus

class ConversationNotFoundException: AppException("CONVERSATION_NOT_FOUND", HttpStatus.NOT_FOUND, localized("error.conversation.not-found"))

class MessageNotFoundException: AppException("MESSAGE_NOT_FOUND", HttpStatus.NOT_FOUND, localized("error.message.not-found"))

class ConversationNotActiveException: AppException("CONVERSATION_NOT_ACTIVE", HttpStatus.FORBIDDEN, localized("error.conversation.not-active"))