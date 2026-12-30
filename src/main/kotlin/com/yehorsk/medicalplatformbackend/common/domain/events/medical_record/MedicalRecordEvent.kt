package com.yehorsk.medicalplatformbackend.common.domain.events.medical_record

import com.yehorsk.medicalplatformbackend.common.domain.events.MedConnectEvent
import com.yehorsk.medicalplatformbackend.common.domain.type.MedicalRecordId
import com.yehorsk.medicalplatformbackend.common.domain.type.UserId
import java.time.Instant
import java.util.UUID

/** Changes to a medical record the patient should know about. Payloads carry IDs only, never medical content. */
sealed class MedicalRecordEvent(
    override val eventId: String = UUID.randomUUID().toString(),
    override val exchange: String = MedicalRecordEventConstants.MEDICAL_RECORD_EXCHANGE,
    override val occurredAt: Instant = Instant.now(),
) : MedConnectEvent {

    data class Corrected(
        val medicalRecordId: MedicalRecordId,
        val patientId: UserId,
        override val eventKey: String = MedicalRecordEventConstants.MEDICAL_RECORD_CORRECTED
    ) : MedicalRecordEvent(), MedConnectEvent

    data class EnteredInError(
        val medicalRecordId: MedicalRecordId,
        val patientId: UserId,
        override val eventKey: String = MedicalRecordEventConstants.MEDICAL_RECORD_ENTERED_IN_ERROR
    ) : MedicalRecordEvent(), MedConnectEvent
}
