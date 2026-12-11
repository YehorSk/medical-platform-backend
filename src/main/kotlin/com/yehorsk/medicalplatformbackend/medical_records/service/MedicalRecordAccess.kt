package com.yehorsk.medicalplatformbackend.medical_records.service

import com.yehorsk.medicalplatformbackend.common.domain.type.UserId
import com.yehorsk.medicalplatformbackend.medical_card.database.entity.MedicalCardEntity
import com.yehorsk.medicalplatformbackend.medical_records.database.entity.MedicalRecordEntity
import com.yehorsk.medicalplatformbackend.patient_doctor_access.database.entity.AccessStatus

fun MedicalCardEntity.isApprovedFor(doctorId: UserId): Boolean =
    doctors.any { it.doctor.id == doctorId && it.status == AccessStatus.APPROVED }

fun MedicalRecordEntity.canBeViewedBy(userId: UserId): Boolean =
    medicalCard.patient?.id == userId || medicalCard.isApprovedFor(userId)
