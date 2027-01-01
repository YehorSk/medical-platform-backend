package com.yehorsk.medicalplatformbackend.doctor.service

import com.yehorsk.medicalplatformbackend.auth.service.SessionService
import com.yehorsk.medicalplatformbackend.audit_logs.auditUser
import com.yehorsk.medicalplatformbackend.audit_logs.loggedInAs
import com.yehorsk.medicalplatformbackend.audit_logs.service.AuthEventService
import com.yehorsk.medicalplatformbackend.auth.database.entity.UserEntity
import com.yehorsk.medicalplatformbackend.auth.database.entity.UserRole
import com.yehorsk.medicalplatformbackend.chat.database.repository.ConversationRepository
import com.yehorsk.medicalplatformbackend.doctor.database.entity.ClinicEntity
import com.yehorsk.medicalplatformbackend.doctor.database.entity.DoctorEntity
import com.yehorsk.medicalplatformbackend.doctor.database.entity.SpecializationEntity
import com.yehorsk.medicalplatformbackend.doctor.database.entity.WorkplaceEntity
import com.yehorsk.medicalplatformbackend.doctor.database.repository.DoctorRepository
import com.yehorsk.medicalplatformbackend.doctor.database.repository.SpecializationRepository
import com.yehorsk.medicalplatformbackend.doctor.service.dto.request.GetDoctorsWithFilterDto
import com.yehorsk.medicalplatformbackend.doctor.service.dto.response.DoctorSummaryDto
import com.yehorsk.medicalplatformbackend.patient_doctor_access.database.repository.PatientHasDoctorRepository
import org.mockito.Mockito.mock
import org.springframework.data.domain.PageImpl
import org.springframework.data.domain.PageRequest
import org.springframework.data.domain.Pageable
import org.springframework.data.domain.Sort
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class DoctorServiceTest {

    private val doctor = DoctorEntity(
        id = UUID.randomUUID(),
        licenseNumber = "L1",
        user = UserEntity(
            email = "doctor@example.com", hashedPassword = "x",
            firstName = "Jan", lastName = "Novak", title = "MUDr.", role = UserRole.DOCTOR
        ),
        specialization = SpecializationEntity(name = "Cardiology")
    ).also {
        val clinic = ClinicEntity(name = "City Clinic", address = "Street 1", phone = "123", city = "Kosice")
        it.workplace = WorkplaceEntity(roomNumber = "12", clinic = clinic, doctor = it)
    }
    private var requested: Pageable? = null

    private val doctors = mock(DoctorRepository::class.java) { call ->
        val pageable = call.arguments.filterIsInstance<Pageable>().single()
        requested = pageable
        PageImpl(listOf(doctor), pageable, 120)
    }

    private val service = DoctorService(
        doctorRepository = doctors,
        specializationRepository = mock(SpecializationRepository::class.java),
        patientHasDoctorRepository = mock(PatientHasDoctorRepository::class.java),
        currentUserProvider = loggedInAs(auditUser(UserRole.PATIENT)),
        conversationRepository = mock(ConversationRepository::class.java),
        authEventService = mock(AuthEventService::class.java),
        sessionService = mock(SessionService::class.java)
    )

    @Test
    fun `returns the requested page`() {
        val response = service.getAllDoctors(GetDoctorsWithFilterDto(), PageRequest.of(1, 20))

        assertEquals(1, response.page)
        assertEquals(20, response.size)
        assertTrue(response.hasNext)
        assertEquals(120, response.totalElements)
        assertEquals(
            listOf(DoctorSummaryDto(doctor.id!!, "MUDr.", "Jan", "Novak", "Cardiology", "City Clinic")),
            response.content
        )
    }

    @Test
    fun `caps the page size and ignores the client sort`() {
        service.getAllDoctors(GetDoctorsWithFilterDto(), PageRequest.of(0, 1000, Sort.by("licenseNumber")))

        assertEquals(PageRequest.of(0, 50, Sort.by("user.lastName", "user.firstName", "id")), requested)
    }
}
