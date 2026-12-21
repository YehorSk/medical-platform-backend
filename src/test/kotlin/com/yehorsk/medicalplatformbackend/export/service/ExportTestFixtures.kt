package com.yehorsk.medicalplatformbackend.export.service

import com.yehorsk.medicalplatformbackend.auth.database.entity.UserEntity
import com.yehorsk.medicalplatformbackend.auth.database.entity.UserRole
import com.yehorsk.medicalplatformbackend.export.database.entity.ExportJobEntity
import com.yehorsk.medicalplatformbackend.export.database.entity.ExportStatus
import com.yehorsk.medicalplatformbackend.medical_card.database.entity.MedicalCardEntity
import com.yehorsk.medicalplatformbackend.medical_records.database.entity.MedicalRecordEntity
import com.yehorsk.medicalplatformbackend.medical_records.database.entity.MedicalRecordType
import com.yehorsk.medicalplatformbackend.patient_doctor_access.database.entity.AccessStatus
import com.yehorsk.medicalplatformbackend.patient_doctor_access.database.entity.PatientHasDoctorEntity
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.TransactionDefinition
import org.springframework.transaction.TransactionStatus
import org.springframework.transaction.support.SimpleTransactionStatus
import org.springframework.transaction.support.TransactionTemplate
import java.time.Instant
import java.util.UUID

internal object ExportFixtures {

    fun user(role: UserRole, name: String) = UserEntity(
        id = UUID.randomUUID(), email = "$name@example.com", hashedPassword = "x",
        firstName = name, lastName = "Test", role = role
    )

    fun card(patient: UserEntity) = MedicalCardEntity(id = UUID.randomUUID(), patient = patient)

    fun grant(card: MedicalCardEntity, doctor: UserEntity, status: AccessStatus) {
        card.doctors.add(
            PatientHasDoctorEntity(medicalCard = card, doctor = doctor, status = status, initiatedBy = UserRole.PATIENT)
        )
    }

    fun record(card: MedicalCardEntity, doctor: UserEntity) = MedicalRecordEntity(
        id = UUID.randomUUID(), title = "Visit", doctor = doctor, medicalCard = card, type = MedicalRecordType.VISIT
    )

    fun exportJob(requester: UserEntity, record: MedicalRecordEntity, status: ExportStatus) = ExportJobEntity(
        id = UUID.randomUUID(), requestedBy = requester, medicalCard = record.medicalCard, medicalRecord = record,
        status = status,
        expiresAt = if (status == ExportStatus.READY) Instant.now().plusSeconds(3600) else null,
    )

    /** Runs the callback directly: the tests check what happens inside the transactions, not Spring's TX handling. */
    fun transactionTemplate() = TransactionTemplate(object : PlatformTransactionManager {
        override fun getTransaction(definition: TransactionDefinition?): TransactionStatus = SimpleTransactionStatus()
        override fun commit(status: TransactionStatus) = Unit
        override fun rollback(status: TransactionStatus) = Unit
    })
}
