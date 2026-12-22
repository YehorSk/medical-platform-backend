package com.yehorsk.medicalplatformbackend.auth.service

import com.yehorsk.medicalplatformbackend.audit_logs.database.model.AuditLogAction
import com.yehorsk.medicalplatformbackend.audit_logs.service.AuthEventService
import com.yehorsk.medicalplatformbackend.auth.database.entity.UserEntity
import com.yehorsk.medicalplatformbackend.auth.database.repository.UserRepository
import com.yehorsk.medicalplatformbackend.common.domain.type.UserId
import org.springframework.beans.factory.annotation.Value
import org.springframework.stereotype.Service
import org.springframework.transaction.support.TransactionSynchronization
import org.springframework.transaction.support.TransactionSynchronizationManager
import java.time.Instant

@Service
class TermsService(
    private val userRepository: UserRepository,
    private val authEventService: AuthEventService,
    @param:Value("\${medical-platform.terms.version}")
    private val termsVersion: String,
) {

    fun isAccepted(userId: UserId): Boolean =
        userRepository.existsByIdAndTermsAcceptedAtIsNotNull(userId)

    fun markAccepted(user: UserEntity): Boolean {
        if (user.termsAcceptedAt != null) return false
        user.termsAcceptedAt = Instant.now()
        return true
    }

    fun recordAcceptedAfterCommit(userId: UserId) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(object : TransactionSynchronization {
                override fun afterCommit() {
                    recordAccepted(userId)
                }
            })
        } else {
            recordAccepted(userId)
        }
    }

    private fun recordAccepted(userId: UserId) =
        authEventService.record(userId, AuditLogAction.TERMS_ACCEPTED, detail = "version=$termsVersion")
}
