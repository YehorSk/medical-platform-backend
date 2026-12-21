package com.yehorsk.medicalplatformbackend.common.domain.events.export

import com.yehorsk.medicalplatformbackend.common.domain.events.MedConnectEvent
import com.yehorsk.medicalplatformbackend.common.domain.type.ExportJobId
import com.yehorsk.medicalplatformbackend.common.domain.type.UserId
import java.time.Instant
import java.util.UUID

/** PDF export events. Payloads carry IDs only, never medical content. */
sealed class ExportEvent(
    override val eventId: String = UUID.randomUUID().toString(),
    override val exchange: String = ExportEventConstants.EXPORT_EXCHANGE,
    override val occurredAt: Instant = Instant.now(),
) : MedConnectEvent {

    data class Requested(
        val exportId: ExportJobId,
        override val eventKey: String = ExportEventConstants.EXPORT_REQUESTED
    ) : ExportEvent(), MedConnectEvent

    data class Ready(
        val exportId: ExportJobId,
        val requesterId: UserId,
        override val eventKey: String = ExportEventConstants.EXPORT_READY
    ) : ExportEvent(), MedConnectEvent

    data class Failed(
        val exportId: ExportJobId,
        val requesterId: UserId,
        override val eventKey: String = ExportEventConstants.EXPORT_FAILED
    ) : ExportEvent(), MedConnectEvent

}
