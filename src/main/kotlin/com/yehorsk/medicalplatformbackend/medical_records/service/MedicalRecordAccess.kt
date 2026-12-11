package com.yehorsk.medicalplatformbackend.medical_records.service

import com.yehorsk.medicalplatformbackend.common.domain.type.UserId
import com.yehorsk.medicalplatformbackend.medical_card.database.entity.MedicalCardEntity
import com.yehorsk.medicalplatformbackend.medical_records.database.entity.MedicalRecordEntity
import com.yehorsk.medicalplatformbackend.patient_doctor_access.database.entity.AccessStatus

/**
 * The only way a doctor gets at a patient's data: an APPROVED entry in patient_doctor_access.
 * Writing a record gives no rights of its own; PENDING, REJECTED and REVOKED all mean no access.
 */
fun MedicalCardEntity.isApprovedFor(doctorId: UserId): Boolean =
    doctors.any { it.doctor.id == doctorId && it.status == AccessStatus.APPROVED }

// The patient who owns the card, or a doctor with APPROVED access to it
fun MedicalRecordEntity.canBeViewedBy(userId: UserId): Boolean =
    medicalCard.patient?.id == userId || medicalCard.isApprovedFor(userId)
