package com.yehorsk.medicalplatformbackend.audit_logs

import com.yehorsk.medicalplatformbackend.audit_logs.database.model.AuditLogAction
import com.yehorsk.medicalplatformbackend.audit_logs.database.model.AuditLogEntity
import com.yehorsk.medicalplatformbackend.audit_logs.database.model.AuditSubject
import com.yehorsk.medicalplatformbackend.audit_logs.database.repository.AuditLogRepository
import com.yehorsk.medicalplatformbackend.audit_logs.service.PatientAuditLogService
import com.yehorsk.medicalplatformbackend.auth.database.entity.UserRole
import com.yehorsk.medicalplatformbackend.medical_card.database.entity.MedicalCardEntity
import com.yehorsk.medicalplatformbackend.medical_card.database.repository.MedicalCardRepository
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import org.springframework.data.domain.PageImpl
import org.springframework.data.domain.PageRequest
import tools.jackson.databind.json.JsonMapper
import tools.jackson.module.kotlin.kotlinModule
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class PatientAuditLogServiceTest {

    private val patient = auditUser(UserRole.PATIENT)
    private val doctor = auditUser(UserRole.DOCTOR)
    private val card = MedicalCardEntity(id = UUID.randomUUID(), patient = patient)

    private fun entry(subject: AuditSubject?) = AuditLogEntity(
        id = UUID.randomUUID(), accessedById = doctor.id!!, accessedBy = doctor, medicalCardId = card.id,
        action = AuditLogAction.READ, subject = subject, detail = "internal detail", ipAddress = "10.1.2.3"
    )

    @Test
    fun `patient gets the subject but no internal detail or IP address`() {
        val page = PageRequest.of(0, 20)
        val service = PatientAuditLogService(
            mock(AuditLogRepository::class.java).also {
                `when`(it.findAllByMedicalCardIdAndAccessedByIdNotOrderByCreatedAtDesc(card.id!!, patient.id!!, page))
                    .thenReturn(PageImpl(listOf(entry(AuditSubject.CONVERSATION), entry(null)), page, 2))
            },
            mock(MedicalCardRepository::class.java).also {
                `when`(it.findMedicalCardEntityByPatientId(patient.id!!)).thenReturn(card)
            },
            loggedInAs(patient)
        )

        val content = service.getMyAuditLogs(0, 20).content

        assertEquals(listOf(AuditSubject.CONVERSATION, null), content.map { it.subject })
        val json = JsonMapper.builder().addModule(kotlinModule()).build().writeValueAsString(content)
        assertFalse("internal detail" in json || "10.1.2.3" in json)
    }
}
