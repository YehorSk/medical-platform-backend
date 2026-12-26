package com.yehorsk.medicalplatformbackend.audit_logs.database.repository

import com.yehorsk.medicalplatformbackend.audit_logs.database.model.AuditLogAction
import com.yehorsk.medicalplatformbackend.audit_logs.database.model.AuditLogEntity
import com.yehorsk.medicalplatformbackend.common.domain.type.AuditLogId
import com.yehorsk.medicalplatformbackend.common.domain.type.MedicalCardId
import com.yehorsk.medicalplatformbackend.common.domain.type.UserId
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.EntityGraph
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Query

interface AuditLogRepository : JpaRepository<AuditLogEntity, AuditLogId> {

    // The users (and their doctor profiles) are fetched with the page to avoid one query per row
    @EntityGraph(attributePaths = ["accessedBy", "accessedBy.doctor", "targetUser", "targetUser.doctor"])
    // What doctors and admins did, plus the patient's own changes of doctor access.
    // Refused attempts by other patients stay in the table only: showing them would reveal who those patients are
    @Query(
        """
        SELECT a FROM AuditLogEntity a
        WHERE a.medicalCardId = :medicalCardId
          AND (
              a.accessedBy.role <> com.yehorsk.medicalplatformbackend.auth.database.entity.UserRole.PATIENT
              OR (
                  a.accessedById = :patientId
                  AND a.subject = com.yehorsk.medicalplatformbackend.audit_logs.database.model.AuditSubject.DOCTOR_ACCESS
              )
          )
        ORDER BY a.createdAt DESC
        """
    )
    fun findAccessHistory(
        medicalCardId: MedicalCardId,
        patientId: UserId,
        pageable: Pageable
    ): Page<AuditLogEntity>

    // Account activity of one user: the rows without a medical card, limited to the given actions (login, logout, password reset)
    fun findAllByAccessedByIdAndMedicalCardIdIsNullAndActionInOrderByCreatedAtDesc(
        userId: UserId,
        actions: Collection<AuditLogAction>,
        pageable: Pageable
    ): Page<AuditLogEntity>
}
