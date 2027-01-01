package com.yehorsk.medicalplatformbackend.doctor.service

import com.yehorsk.medicalplatformbackend.appointments.database.repository.AppointmentRepository
import com.yehorsk.medicalplatformbackend.audit_logs.auditUser
import com.yehorsk.medicalplatformbackend.audit_logs.loggedInAs
import com.yehorsk.medicalplatformbackend.audit_logs.service.AuthEventService
import com.yehorsk.medicalplatformbackend.auth.database.entity.UserEntity
import com.yehorsk.medicalplatformbackend.auth.database.entity.UserRole
import com.yehorsk.medicalplatformbackend.auth.service.SessionService
import com.yehorsk.medicalplatformbackend.chat.database.repository.ConversationRepository
import com.yehorsk.medicalplatformbackend.doctor.database.entity.DoctorEntity
import com.yehorsk.medicalplatformbackend.doctor.database.entity.SpecializationEntity
import com.yehorsk.medicalplatformbackend.doctor.database.repository.DoctorRepository
import com.yehorsk.medicalplatformbackend.doctor.database.repository.DoctorScheduleRepository
import com.yehorsk.medicalplatformbackend.doctor.database.repository.SpecializationRepository
import com.yehorsk.medicalplatformbackend.doctor.exceptions.types.DoctorDoesNotExistException
import com.yehorsk.medicalplatformbackend.medical_card.database.entity.MedicalCardEntity
import com.yehorsk.medicalplatformbackend.patient_doctor_access.database.entity.AccessStatus
import com.yehorsk.medicalplatformbackend.patient_doctor_access.database.entity.PatientHasDoctorEntity
import com.yehorsk.medicalplatformbackend.patient_doctor_access.database.repository.PatientHasDoctorRepository
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** Contact details and the licence number of a doctor nobody has checked yet must not be shown to patients. */
class DoctorVisibilityTest {

    private val patient = auditUser(UserRole.PATIENT)
    private val profile = DoctorEntity(
        id = UUID.randomUUID(), licenseNumber = "L1", specialization = SpecializationEntity(name = "Cardiology")
    )
    private val doctor = auditUser(UserRole.DOCTOR).also { it.doctor = profile; profile.user = it }

    private val doctors = mock(DoctorRepository::class.java).also {
        `when`(it.findDoctorEntityById(profile.id!!)).thenReturn(profile)
    }
    private val relations = mock(PatientHasDoctorRepository::class.java)

    private val service = DoctorService(
        doctorRepository = doctors,
        specializationRepository = mock(SpecializationRepository::class.java),
        patientHasDoctorRepository = relations,
        currentUserProvider = loggedInAs(patient),
        conversationRepository = mock(ConversationRepository::class.java),
        authEventService = mock(AuthEventService::class.java),
        sessionService = mock(SessionService::class.java)
    )

    private fun schedulesAs(user: UserEntity) = DoctorScheduleService(
        mock(DoctorScheduleRepository::class.java), loggedInAs(user), mock(AppointmentRepository::class.java), doctors
    )

    private fun relation(status: AccessStatus) = PatientHasDoctorEntity(
        id = UUID.randomUUID(), medicalCard = MedicalCardEntity(id = UUID.randomUUID(), patient = patient),
        doctor = doctor, status = status, initiatedBy = UserRole.PATIENT
    ).also { `when`(relations.getActiveRelation(patient.id!!, doctor.id!!)).thenReturn(it) }

    @Test
    fun `an unapproved doctor looks like one that does not exist`() {
        val unapproved = listOf(
            assertFailsWith<DoctorDoesNotExistException> { service.getDoctor(profile.id!!) },
            assertFailsWith<DoctorDoesNotExistException> { schedulesAs(patient).getSchedule(profile.id!!) },
        )
        val missing = assertFailsWith<DoctorDoesNotExistException> { service.getDoctor(UUID.randomUUID()) }
        unapproved.forEach { assertEquals(missing.message, it.message) }

        relation(AccessStatus.PENDING)
        assertFailsWith<DoctorDoesNotExistException> { service.getDoctor(profile.id!!) }
    }

    @Test
    fun `an approved doctor is shown with the schedule`() {
        profile.approved = true
        assertEquals(profile.id, service.getDoctor(profile.id!!).doctor.id)
        assertEquals(profile.id, schedulesAs(patient).getSchedule(profile.id!!).data!!.doctor.id)
    }

    @Test
    fun `a patient can still open a withdrawn doctor who has access, to revoke it`() {
        val relation = relation(AccessStatus.APPROVED)
        assertEquals(relation.id, service.getDoctor(profile.id!!).access?.id)
    }

    @Test
    fun `a doctor prepares the own schedule before approval`() {
        assertEquals(profile.id, schedulesAs(doctor).getMySchedule().data!!.doctor.id)
    }
}
