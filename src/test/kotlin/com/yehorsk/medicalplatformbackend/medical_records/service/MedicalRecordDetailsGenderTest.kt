package com.yehorsk.medicalplatformbackend.medical_records.service

import com.yehorsk.medicalplatformbackend.appointments.database.repository.AppointmentRepository
import com.yehorsk.medicalplatformbackend.audit_logs.database.model.AuditLogAction
import com.yehorsk.medicalplatformbackend.audit_logs.database.model.AuditLogOutcome
import com.yehorsk.medicalplatformbackend.audit_logs.database.model.AuditSubject
import com.yehorsk.medicalplatformbackend.audit_logs.loggedInAs
import com.yehorsk.medicalplatformbackend.audit_logs.service.AuditLogService
import com.yehorsk.medicalplatformbackend.auth.database.entity.UserEntity
import com.yehorsk.medicalplatformbackend.auth.database.entity.UserRole
import com.yehorsk.medicalplatformbackend.common.i18n.LocalizedTextModule
import com.yehorsk.medicalplatformbackend.common.i18n.testMessageSource
import com.yehorsk.medicalplatformbackend.common.infra.EventPublisher
import com.yehorsk.medicalplatformbackend.common.service.FileStorageService
import com.yehorsk.medicalplatformbackend.export.service.ExportFixtures
import com.yehorsk.medicalplatformbackend.medical_card.database.entity.Gender
import com.yehorsk.medicalplatformbackend.medical_card.database.repository.MedicalCardRepository
import com.yehorsk.medicalplatformbackend.medical_records.controller.MedicalRecordController
import com.yehorsk.medicalplatformbackend.medical_records.database.repository.MedicalRecordAttachmentRepository
import com.yehorsk.medicalplatformbackend.medical_records.database.repository.MedicalRecordRepository
import com.yehorsk.medicalplatformbackend.medical_records.exceptions.MedicalRecordExceptionHandler
import com.yehorsk.medicalplatformbackend.patient_doctor_access.database.entity.AccessStatus
import com.yehorsk.medicalplatformbackend.medical_records.database.repository.MedicalRecordVersionRepository
import org.mockito.Mockito.mock
import org.mockito.Mockito.verify
import org.mockito.Mockito.verifyNoMoreInteractions
import org.mockito.Mockito.`when`
import org.springframework.http.converter.json.JacksonJsonHttpMessageConverter
import org.springframework.test.util.ReflectionTestUtils
import org.springframework.test.web.servlet.ResultActions
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.springframework.test.web.servlet.setup.MockMvcBuilders
import tools.jackson.databind.json.JsonMapper
import java.util.Optional
import kotlin.test.Test

class MedicalRecordDetailsGenderTest {

    private val patient = ExportFixtures.user(UserRole.PATIENT, "patient")
    private val doctor = ExportFixtures.user(UserRole.DOCTOR, "doctor")
    private val card = ExportFixtures.card(patient)
    private val record = ExportFixtures.record(card, doctor)

    private val audit = mock(AuditLogService::class.java)
    private val records = mock(MedicalRecordRepository::class.java).also {
        `when`(it.findById(record.id!!)).thenReturn(Optional.of(record))
    }

    private fun openRecordAs(user: UserEntity): ResultActions {
        val currentUser = loggedInAs(user)
        val listAccess = mock(MedicalRecordListAccess::class.java)
        val attachments = MedicalRecordAttachmentService(
            records, mock(MedicalRecordAttachmentRepository::class.java), audit, mock(FileStorageService::class.java),
            currentUser, mock(EventPublisher::class.java), AttachmentProperties(), listAccess
        )
        val service = MedicalRecordService(
            mock(MedicalCardRepository::class.java), records, mock(AppointmentRepository::class.java),
            currentUser, attachments, audit, listAccess, mock(MedicalRecordVersionRepository::class.java)
        )
        return MockMvcBuilders.standaloneSetup(MedicalRecordController(service, attachments, mock(MedicalRecordCorrectionService::class.java)))
            .setControllerAdvice(MedicalRecordExceptionHandler())
            .setMessageConverters(
                JacksonJsonHttpMessageConverter(
                    JsonMapper.builder().findAndAddModules().addModule(LocalizedTextModule(testMessageSource())).build()
                )
            )
            .build()
            .perform(get("/api/medical-records/${record.id}"))
    }

    @Test
    fun `patient gets the gender from their medical card`() {
        Gender.entries.forEach { gender ->
            card.gender = gender
            openRecordAs(patient)
                .andExpect(status().isOk)
                .andExpect(jsonPath("$.patientGender").value(gender.name))
        }
    }

    @Test
    fun `doctor with approved access gets the patient's gender`() {
        ExportFixtures.grant(card, doctor, AccessStatus.APPROVED)
        Gender.entries.forEach { gender ->
            card.gender = gender
            openRecordAs(doctor)
                .andExpect(status().isOk)
                .andExpect(jsonPath("$.patientGender").value(gender.name))
        }
    }

    @Test
    fun `gender is null when the medical card has none`() {
        ReflectionTestUtils.setField(card, "gender", null)
        openRecordAs(patient)
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.patientGender").hasJsonPath())
            .andExpect(jsonPath("$.patientGender").value(null as Any?))
    }

    @Test
    fun `doctor without approved access does not get the gender`() {
        card.gender = Gender.FEMALE
        ExportFixtures.grant(card, doctor, AccessStatus.REVOKED)

        openRecordAs(doctor)
            .andExpect(status().isNotFound)
            .andExpect(jsonPath("$.patientGender").doesNotHaveJsonPath())

        verify(audit).record(
            doctor, card, AuditLogAction.READ, AuditSubject.MEDICAL_RECORD, AuditLogOutcome.DENIED,
            "Attempted to access medical record ${record.id} without access"
        )
        verifyNoMoreInteractions(audit)
    }

    @Test
    fun `opening a record writes one audit entry without the gender`() {
        card.gender = Gender.FEMALE
        openRecordAs(patient).andExpect(status().isOk)

        verify(audit).record(
            patient, card, AuditLogAction.READ, AuditSubject.MEDICAL_RECORD, AuditLogOutcome.SUCCESS,
            "Viewed medical record ${record.id}"
        )
        verifyNoMoreInteractions(audit)
    }
}
