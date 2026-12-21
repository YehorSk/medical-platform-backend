package com.yehorsk.medicalplatformbackend.export.service

import com.yehorsk.medicalplatformbackend.auth.database.entity.UserEntity
import com.yehorsk.medicalplatformbackend.auth.database.entity.UserRole
import com.yehorsk.medicalplatformbackend.export.database.entity.ExportJobEntity
import com.yehorsk.medicalplatformbackend.medical_card.database.entity.MedicalCardEntity

/**
 * PDF export is for patients only: a patient may export their own medical records.
 * Doctors view records in the app; they never get an offline copy that would outlive revoked access.
 */
internal object ExportAccess {

    fun canExport(user: UserEntity, card: MedicalCardEntity): Boolean =
        user.role == UserRole.PATIENT && card.patient?.id == user.id

    /** The requester may still export the job's data, and the record still belongs to the job's card. */
    fun stillAllowed(job: ExportJobEntity): Boolean =
        canExport(job.requestedBy, job.medicalCard) && job.medicalRecord.medicalCard.id == job.medicalCard.id
}
