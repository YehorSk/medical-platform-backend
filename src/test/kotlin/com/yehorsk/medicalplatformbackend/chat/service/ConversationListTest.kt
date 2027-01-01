package com.yehorsk.medicalplatformbackend.chat.service

import com.yehorsk.medicalplatformbackend.audit_logs.loggedInAs
import com.yehorsk.medicalplatformbackend.audit_logs.service.AuditLogService
import com.yehorsk.medicalplatformbackend.auth.database.entity.UserEntity
import com.yehorsk.medicalplatformbackend.auth.database.entity.UserRole
import com.yehorsk.medicalplatformbackend.chat.database.entity.ConversationEntity
import com.yehorsk.medicalplatformbackend.chat.database.entity.MessageEntity
import com.yehorsk.medicalplatformbackend.chat.database.repository.ConversationRepository
import com.yehorsk.medicalplatformbackend.chat.database.repository.MessageRepository
import com.yehorsk.medicalplatformbackend.export.service.ExportFixtures
import com.yehorsk.medicalplatformbackend.patient_doctor_access.database.repository.PatientHasDoctorRepository
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import java.util.UUID
import tools.jackson.databind.json.JsonMapper
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ConversationListTest {

    private val patient = ExportFixtures.user(UserRole.PATIENT, "patient")
    private val doctor = ExportFixtures.user(UserRole.DOCTOR, "doctor")
    private val conversation = ConversationEntity(id = UUID.randomUUID(), doctor = doctor, patient = patient)
    private val message = MessageEntity(
        id = UUID.randomUUID(), conversationId = conversation.id!!, sender = patient, content = "secret symptoms"
    )

    private fun listAs(user: UserEntity, approved: Boolean) = ConversationService(
        mock(ConversationRepository::class.java).also {
            `when`(it.findAllByParticipantId(user.id!!)).thenReturn(listOf(conversation))
        },
        mock(MessageRepository::class.java).also {
            `when`(it.findLatestMessagesByConversationIds(setOf(conversation.id!!))).thenReturn(listOf(message))
        },
        mock(PatientHasDoctorRepository::class.java).also {
            if (approved) {
                `when`(it.findApprovedPatientIds(doctor.id!!)).thenReturn(listOf(patient.id!!))
                `when`(it.findApprovedDoctorIds(patient.id!!)).thenReturn(listOf(doctor.id!!))
            }
        },
        loggedInAs(user), mock(AuditLogService::class.java)
    ).findConversationByUser().single()

    @Test
    fun `both sides see the last message while the doctor has access`() {
        listOf(patient, doctor).forEach { user ->
            val listed = listAs(user, approved = true)
            assertTrue(listed.active)
            assertEquals("secret symptoms", listed.lastMessage?.content)
        }
    }

    @Test
    fun `a doctor without access sees no message text, the patient keeps the history`() {
        val forDoctor = listAs(doctor, approved = false)
        assertFalse(forDoctor.active)
        assertNull(forDoctor.lastMessage)

        val forPatient = listAs(patient, approved = false)
        assertFalse(forPatient.active)
        assertEquals("secret symptoms", forPatient.lastMessage?.content)
    }

    @Test
    fun `nobody gets the other person's email address`() {
        listOf(patient to true, patient to false, doctor to true, doctor to false).forEach { (user, approved) ->
            val json = JsonMapper.builder().findAndAddModules().build().writeValueAsString(listAs(user, approved))
            assertTrue(json.contains(patient.lastName), "the names are still needed: $json")
            assertFalse(json.contains("@") || json.contains("email"), json)
        }
    }
}
