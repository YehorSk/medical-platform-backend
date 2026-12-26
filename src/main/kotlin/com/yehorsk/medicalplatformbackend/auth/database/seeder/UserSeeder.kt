package com.yehorsk.medicalplatformbackend.auth.database.seeder

import java.time.Instant
import com.yehorsk.medicalplatformbackend.auth.database.entity.UserEntity
import com.yehorsk.medicalplatformbackend.auth.database.entity.UserRole
import com.yehorsk.medicalplatformbackend.auth.database.repository.UserRepository
import com.yehorsk.medicalplatformbackend.common.util.PasswordEncoder
import com.yehorsk.medicalplatformbackend.doctor.database.repository.DoctorRepository
import com.yehorsk.medicalplatformbackend.medical_card.database.entity.BloodType
import com.yehorsk.medicalplatformbackend.medical_card.database.entity.Gender
import com.yehorsk.medicalplatformbackend.medical_card.database.entity.MedicalCardEntity
import com.yehorsk.medicalplatformbackend.medical_card.database.repository.MedicalCardRepository
import com.yehorsk.medicalplatformbackend.patient_doctor_access.service.PatientHasDoctorService
import org.springframework.boot.CommandLineRunner
import org.springframework.core.annotation.Order
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken
import org.springframework.security.core.authority.SimpleGrantedAuthority
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.stereotype.Component
import java.time.LocalDate
import kotlin.random.Random

@Order(9)
@Component
class UserSeeder(
    private val userRepository: UserRepository,
    private val medicalCardRepository: MedicalCardRepository,
    private val doctorRepository: DoctorRepository,
    private val patientHasDoctorService: PatientHasDoctorService,
    private val passwordEncoder: PasswordEncoder
) : CommandLineRunner {

    override fun run(vararg args: String) {
        if (userRepository.existsByEmail(FIRST_PATIENT_EMAIL)) {
            return
        }

        val commonPassword = "12345678"
        val hashedPassword = passwordEncoder.encode(commonPassword)!!

        val doctorUsers = doctorRepository.findAllByApprovedTrue().mapNotNull { it.user }

        val firstNames = listOf(
            "Emma", "Liam", "Olivia", "Noah", "Ava", "Ethan", "Sophia", "Mason",
            "Isabella", "Lucas", "Mia", "Oliver", "Amelia", "Elijah", "Harper",
            "Logan", "Evelyn", "Aiden", "Abigail"
        )
        val lastNames = listOf(
            "Clark", "Lewis", "Walker", "Hall", "Allen", "Young", "King", "Wright",
            "Scott", "Green", "Baker", "Adams", "Nelson", "Hill", "Campbell",
            "Mitchell", "Roberts", "Carter", "Phillips"
        )

        val patients = buildList {
            add(Triple(FIRST_PATIENT_EMAIL, "John", "Doe"))
            for (index in 0 until PATIENT_COUNT - 1) {
                add(Triple("patient${index + 2}@example.com", firstNames[index], lastNames[index]))
            }
        }

        patients.forEach { (email, firstName, lastName) ->
            val patient = userRepository.save(
                UserEntity(
                    email = email,
                    hashedPassword = hashedPassword,
                    firstName = firstName,
                    lastName = lastName,
                    role = UserRole.PATIENT,
                    hasVerifiedEmail = true,
                    termsAcceptedAt = Instant.now()
                )
            )
            medicalCardRepository.save(randomMedicalCard(patient))

            val doctorCount = Random.nextInt(MIN_DOCTORS, MAX_DOCTORS + 1).coerceAtMost(doctorUsers.size)
            val doctors = doctorUsers.shuffled().take(doctorCount)

            runAsPatient(patient) {
                doctors.forEach { doctor -> patientHasDoctorService.patientGiveAccessToDoctor(doctor.id!!) }
            }
        }

        val admin = UserEntity(
            email = "admin@example.com",
            hashedPassword = hashedPassword,
            firstName = "Admin",
            lastName = "User",
            role = UserRole.ADMIN,
            hasVerifiedEmail = true,
            termsAcceptedAt = Instant.now()
        )
        userRepository.save(admin)
    }

    // Access is given through the real service, which works for the signed-in patient only
    private fun runAsPatient(patient: UserEntity, action: () -> Unit) {
        val context = SecurityContextHolder.createEmptyContext()
        context.authentication = UsernamePasswordAuthenticationToken(
            patient.id!!, null, listOf(SimpleGrantedAuthority("ROLE_${patient.role.name}"))
        )
        SecurityContextHolder.setContext(context)
        try {
            action()
        } finally {
            SecurityContextHolder.clearContext()
        }
    }

    private fun randomMedicalCard(patient: UserEntity): MedicalCardEntity {
        val medicalCard = MedicalCardEntity()
        medicalCard.patient = patient

        val age = Random.nextInt(18, 91)
        val dayOffset = Random.nextInt(0, 365)
        medicalCard.dateOfBirth = LocalDate.now().minusYears(age.toLong()).minusDays(dayOffset.toLong())
        medicalCard.gender = Gender.entries[Random.nextInt(Gender.entries.size)]
        medicalCard.bloodType = BloodType.entries[Random.nextInt(BloodType.entries.size)]
        return medicalCard
    }

    private companion object {
        const val FIRST_PATIENT_EMAIL = "john.doe@example.com"
        const val PATIENT_COUNT = 20
        const val MIN_DOCTORS = 5
        const val MAX_DOCTORS = 10
    }
}
