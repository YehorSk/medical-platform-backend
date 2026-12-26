package com.yehorsk.medicalplatformbackend.auth.database.seeder

import com.yehorsk.medicalplatformbackend.auth.database.entity.UserEntity
import com.yehorsk.medicalplatformbackend.auth.database.entity.UserRole
import com.yehorsk.medicalplatformbackend.auth.database.repository.UserRepository
import com.yehorsk.medicalplatformbackend.common.domain.type.UserId
import com.yehorsk.medicalplatformbackend.common.util.PasswordEncoder
import com.yehorsk.medicalplatformbackend.doctor.database.entity.DoctorEntity
import com.yehorsk.medicalplatformbackend.doctor.database.repository.DoctorRepository
import com.yehorsk.medicalplatformbackend.medical_card.database.entity.MedicalCardEntity
import com.yehorsk.medicalplatformbackend.medical_card.database.repository.MedicalCardRepository
import com.yehorsk.medicalplatformbackend.patient_doctor_access.service.PatientHasDoctorService
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyString
import org.mockito.Mockito.mock
import org.mockito.Mockito.verifyNoInteractions
import org.mockito.Mockito.`when`
import org.springframework.security.core.context.SecurityContextHolder
import java.util.UUID
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class UserSeederTest {

    private data class Grant(val principal: Any?, val authorities: List<String?>, val doctorId: UserId)

    private val doctors = List(12) { index ->
        val user = UserEntity(
            id = UUID.randomUUID(), email = "d$index@example.com", hashedPassword = "x",
            firstName = "D", lastName = "D", role = UserRole.DOCTOR
        )
        DoctorEntity(licenseNumber = "L$index", approved = true, user = user)
    }
    private val savedUsers = mutableListOf<UserEntity>()
    private val grants = mutableListOf<Grant>()
    private var failure: RuntimeException? = null

    private val users = mock(UserRepository::class.java).also {
        `when`(it.save(any(UserEntity::class.java))).thenAnswer { call ->
            call.getArgument<UserEntity>(0).also { user ->
                user.id = UUID.randomUUID()
                savedUsers += user
            }
        }
    }
    private val cards = mock(MedicalCardRepository::class.java).also {
        `when`(it.save(any(MedicalCardEntity::class.java))).thenAnswer { call -> call.getArgument(0) }
    }

    // Records who is signed in at the moment access is given
    private val accessService = mock(PatientHasDoctorService::class.java) { call ->
        if (call.method.name.startsWith("patientGiveAccessToDoctor")) {
            val authentication = SecurityContextHolder.getContext().authentication
            grants += Grant(
                authentication?.principal,
                authentication?.authorities.orEmpty().map { it.authority },
                call.getArgument(0)
            )
            failure?.let { throw it }
        }
        null
    }

    private val seeder = UserSeeder(
        userRepository = users,
        medicalCardRepository = cards,
        doctorRepository = mock(DoctorRepository::class.java).also {
            `when`(it.findAllByApprovedTrue()).thenReturn(doctors)
        },
        patientHasDoctorService = accessService,
        passwordEncoder = mock(PasswordEncoder::class.java).also {
            `when`(it.encode(anyString())).thenReturn("hash")
        }
    )

    @AfterTest
    fun clearContext() = SecurityContextHolder.clearContext()

    @Test
    fun `every patient gives access through the service as themselves`() {
        seeder.run()

        val patientIds = savedUsers.filter { it.role == UserRole.PATIENT }.map { it.id }
        val byPatient = grants.groupBy { it.principal }
        assertEquals(patientIds.toSet<Any?>(), byPatient.keys)
        assertTrue(grants.all { it.authorities == listOf("ROLE_PATIENT") })
        byPatient.values.forEach { given ->
            assertTrue(given.size in 5..10)
            assertEquals(given.size, given.distinctBy { it.doctorId }.size)
        }
        assertNull(SecurityContextHolder.getContext().authentication)
    }

    @Test
    fun `patient is signed out even if giving access fails`() {
        failure = IllegalStateException("boom")

        assertFailsWith<IllegalStateException> { seeder.run() }

        assertEquals(1, grants.size)
        assertNull(SecurityContextHolder.getContext().authentication)
    }

    @Test
    fun `already seeded database is left alone`() {
        `when`(users.existsByEmail("john.doe@example.com")).thenReturn(true)

        seeder.run()

        assertTrue(savedUsers.isEmpty())
        verifyNoInteractions(accessService, cards)
    }
}
