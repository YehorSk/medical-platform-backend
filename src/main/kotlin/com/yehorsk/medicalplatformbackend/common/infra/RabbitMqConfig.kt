package com.yehorsk.medicalplatformbackend.common.infra

import com.yehorsk.medicalplatformbackend.common.domain.events.medical_record.MedicalRecordEventConstants
import com.yehorsk.medicalplatformbackend.common.domain.events.MedConnectEvent
import com.yehorsk.medicalplatformbackend.common.domain.events.appointment.AppointmentEventConstants
import com.yehorsk.medicalplatformbackend.common.domain.events.attachment.AttachmentEventConstants
import com.yehorsk.medicalplatformbackend.common.domain.events.export.ExportEventConstants
import com.yehorsk.medicalplatformbackend.common.domain.events.audit.AuditLogEventConstants
import com.yehorsk.medicalplatformbackend.common.domain.events.conversation.ConversationEventConstants
import com.yehorsk.medicalplatformbackend.common.domain.events.user.UserEventConstants
import org.springframework.amqp.core.Binding
import org.springframework.amqp.core.BindingBuilder
import org.springframework.amqp.core.Queue
import org.springframework.amqp.core.TopicExchange
import org.springframework.amqp.rabbit.connection.ConnectionFactory
import org.springframework.amqp.rabbit.core.RabbitTemplate
import org.springframework.amqp.support.converter.JacksonJavaTypeMapper
import org.springframework.amqp.support.converter.JacksonJsonMessageConverter
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.transaction.annotation.EnableTransactionManagement
import tools.jackson.databind.DefaultTyping
import tools.jackson.databind.json.JsonMapper
import tools.jackson.databind.jsontype.BasicPolymorphicTypeValidator
import tools.jackson.module.kotlin.kotlinModule

@Configuration
@EnableTransactionManagement
class RabbitMqConfig {

    @Bean
    fun messageConverter(): JacksonJsonMessageConverter {
        val polymorphicTypeValidator = BasicPolymorphicTypeValidator.builder()
            .allowIfBaseType(MedConnectEvent::class.java)
            .allowIfSubType("java.util.")
            .allowIfSubType("kotlin.collections.")
            .build()

        val objectMapper = JsonMapper.builder()
            .addModule(kotlinModule())
            .polymorphicTypeValidator(polymorphicTypeValidator)
            .activateDefaultTyping(polymorphicTypeValidator, DefaultTyping.NON_FINAL)
            .build()

        return JacksonJsonMessageConverter(objectMapper).apply {
            typePrecedence = JacksonJavaTypeMapper.TypePrecedence.TYPE_ID
        }
    }

    @Bean
    fun rabbitTemplate(
        connectionFactory: ConnectionFactory,
        messageConverter: JacksonJsonMessageConverter,
    ): RabbitTemplate {
        return RabbitTemplate(connectionFactory).apply {
            this.messageConverter = messageConverter
        }
    }

    @Bean
    fun userExchange() = TopicExchange(
        UserEventConstants.USER_EXCHANGE,
        true,
        false
    )

    @Bean
    fun auditLogExchange() = TopicExchange(
        AuditLogEventConstants.AUDIT_LOG_EXCHANGE,
        true,
        false
    )

    @Bean
    fun conversationExchange() = TopicExchange(
        ConversationEventConstants.CONVERSATION_EXCHANGE,
        true,
        false
    )

    @Bean
    fun notificationUserEventsQueue() = Queue(
        MessageQueues.NOTIFICATION_USER_EVENTS,
        true
    )

    @Bean
    fun notificationAuditLogEventsQueue() = Queue(
        MessageQueues.NOTIFICATION_AUDIT_LOG_EVENTS,
        true
    )

    @Bean
    fun notificationConversationEventsQueue() = Queue(
        MessageQueues.NOTIFICATION_CONVERSATION_EVENTS,
        true
    )

    @Bean
    fun notificationConversationEventsBinding(
        notificationConversationEventsQueue: Queue,
        conversationExchange: TopicExchange,
    ): Binding {
        return BindingBuilder
            .bind(notificationConversationEventsQueue)
            .to(conversationExchange)
            .with(ConversationEventConstants.CONVERSATION_NEW_MESSAGE)
    }

    @Bean
    fun notificationUserEventsBinding(
        notificationUserEventsQueue: Queue,
        userExchange: TopicExchange,
    ): Binding {
        return BindingBuilder
            .bind(notificationUserEventsQueue)
            .to(userExchange)
            .with("user.*")
    }

    @Bean
    fun attachmentExchange() = TopicExchange(
        AttachmentEventConstants.ATTACHMENT_EXCHANGE,
        true,
        false
    )

    @Bean
    fun attachmentScanQueue() = Queue(
        MessageQueues.ATTACHMENT_SCAN,
        true
    )

    @Bean
    fun attachmentScanBinding(
        attachmentScanQueue: Queue,
        attachmentExchange: TopicExchange,
    ): Binding {
        return BindingBuilder
            .bind(attachmentScanQueue)
            .to(attachmentExchange)
            .with(AttachmentEventConstants.ATTACHMENT_UPLOADED)
    }

    @Bean
    fun notificationAttachmentEventsQueue() = Queue(
        MessageQueues.NOTIFICATION_ATTACHMENT_EVENTS,
        true
    )

    @Bean
    fun notificationAttachmentEventsBinding(
        notificationAttachmentEventsQueue: Queue,
        attachmentExchange: TopicExchange,
    ): Binding {
        return BindingBuilder
            .bind(notificationAttachmentEventsQueue)
            .to(attachmentExchange)
            .with(AttachmentEventConstants.ATTACHMENT_SCAN_FAILED)
    }

    @Bean
    fun medicalRecordExchange() = TopicExchange(
        MedicalRecordEventConstants.MEDICAL_RECORD_EXCHANGE,
        true,
        false
    )

    @Bean
    fun notificationMedicalRecordEventsQueue() = Queue(
        MessageQueues.NOTIFICATION_MEDICAL_RECORD_EVENTS,
        true
    )

    @Bean
    fun notificationMedicalRecordEventsBinding(
        notificationMedicalRecordEventsQueue: Queue,
        medicalRecordExchange: TopicExchange,
    ): Binding {
        return BindingBuilder
            .bind(notificationMedicalRecordEventsQueue)
            .to(medicalRecordExchange)
            .with("medical_record.*")
    }

    @Bean
    fun exportExchange() = TopicExchange(
        ExportEventConstants.EXPORT_EXCHANGE,
        true,
        false
    )

    // Consumed by the PDF worker (export module); its listener concurrency caps parallel renders
    @Bean
    fun exportGenerateQueue() = Queue(
        MessageQueues.EXPORT_GENERATE,
        true
    )

    @Bean
    fun exportGenerateBinding(
        exportGenerateQueue: Queue,
        exportExchange: TopicExchange,
    ): Binding {
        return BindingBuilder
            .bind(exportGenerateQueue)
            .to(exportExchange)
            .with(ExportEventConstants.EXPORT_REQUESTED)
    }

    @Bean
    fun notificationExportEventsQueue() = Queue(
        MessageQueues.NOTIFICATION_EXPORT_EVENTS,
        true
    )

    // Explicit keys: "export.*" would also match export.requested, which only the worker handles
    @Bean
    fun notificationExportReadyBinding(
        notificationExportEventsQueue: Queue,
        exportExchange: TopicExchange,
    ): Binding = BindingBuilder
        .bind(notificationExportEventsQueue)
        .to(exportExchange)
        .with(ExportEventConstants.EXPORT_READY)

    @Bean
    fun notificationExportFailedBinding(
        notificationExportEventsQueue: Queue,
        exportExchange: TopicExchange,
    ): Binding = BindingBuilder
        .bind(notificationExportEventsQueue)
        .to(exportExchange)
        .with(ExportEventConstants.EXPORT_FAILED)

    @Bean
    fun notificationAuditLogEventsBinding(
        notificationAuditLogEventsQueue: Queue,
        auditLogExchange: TopicExchange,
    ): Binding {
        return BindingBuilder
            .bind(notificationAuditLogEventsQueue)
            .to(auditLogExchange)
            .with("audit.*")
    }

    @Bean
    fun appointmentExchange() = TopicExchange(
        AppointmentEventConstants.APPOINTMENT_EXCHANGE,
        true,
        false
    )

    @Bean
    fun notificationAppointmentEventsQueue() = Queue(
        MessageQueues.NOTIFICATION_APPOINTMENT_EVENTS,
        true
    )

    @Bean
    fun notificationAppointmentEventsBinding(
        notificationAppointmentEventsQueue: Queue,
        appointmentExchange: TopicExchange,
    ): Binding {
        return BindingBuilder
            .bind(notificationAppointmentEventsQueue)
            .to(appointmentExchange)
            .with("appointment.*")
    }
}
