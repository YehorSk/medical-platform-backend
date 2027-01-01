package com.yehorsk.medicalplatformbackend.chat

import com.yehorsk.medicalplatformbackend.audit_logs.auditUser
import com.yehorsk.medicalplatformbackend.audit_logs.loggedInAs
import com.yehorsk.medicalplatformbackend.audit_logs.service.AuditLogService
import com.yehorsk.medicalplatformbackend.auth.database.entity.UserRole
import com.yehorsk.medicalplatformbackend.chat.database.entity.ConversationEntity
import com.yehorsk.medicalplatformbackend.chat.database.repository.ConversationRepository
import com.yehorsk.medicalplatformbackend.chat.database.repository.MessageRepository
import com.yehorsk.medicalplatformbackend.chat.service.ConversationService
import com.yehorsk.medicalplatformbackend.doctor.database.entity.DoctorEntity
import com.yehorsk.medicalplatformbackend.patient_doctor_access.database.repository.PatientHasDoctorRepository
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals

class ConversationDoctorIdTest {

    private val patient = auditUser(UserRole.PATIENT)
    private val doctor = auditUser(UserRole.DOCTOR)
    private val doctorId = UUID.randomUUID()
    private val conversation = ConversationEntity(id = UUID.randomUUID(), doctor = doctor, patient = patient)
    private val conversations = mock(ConversationRepository::class.java)
    private val service = ConversationService(
        conversations, mock(MessageRepository::class.java), mock(PatientHasDoctorRepository::class.java),
        loggedInAs(patient), mock(AuditLogService::class.java)
    )

    init {
        doctor.doctor = DoctorEntity(id = doctorId, licenseNumber = "1", user = doctor)
        `when`(conversations.findConversationEntityByParticipantId(conversation.id!!, patient.id!!)).thenReturn(conversation)
        `when`(conversations.findAllByParticipantId(patient.id!!)).thenReturn(listOf(conversation))
    }

    @Test
    fun `conversations contain the doctor id used by the doctor details`() {
        val opened = service.getConversationById(conversation.id!!)
        assertEquals(doctorId, opened.doctorId)
        assertEquals(doctor.id, opened.doctor.userId)
        assertEquals(listOf(doctorId), service.findConversationByUser().map { it.doctorId })
    }
}
