package com.yehorsk.medicalplatformbackend.medical_card.database.repository

import org.springframework.data.jpa.repository.Query
import com.yehorsk.medicalplatformbackend.common.domain.type.MedicalCardId
import com.yehorsk.medicalplatformbackend.common.domain.type.UserId
import com.yehorsk.medicalplatformbackend.medical_card.database.entity.MedicalCardEntity
import org.springframework.data.jpa.repository.JpaRepository

interface MedicalCardRepository: JpaRepository<MedicalCardEntity, MedicalCardId> {

    fun findMedicalCardEntityByPatientId(patientId: UserId): MedicalCardEntity?

    @Query("SELECT c.id FROM MedicalCardEntity c WHERE c.patient.id = :patientId")
    fun findIdByPatientId(patientId: UserId): MedicalCardId?

}