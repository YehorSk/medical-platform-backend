package com.yehorsk.medicalplatformbackend.auth.database.repository

import com.yehorsk.medicalplatformbackend.auth.database.entity.UserSessionEntity
import com.yehorsk.medicalplatformbackend.common.domain.type.SessionId
import com.yehorsk.medicalplatformbackend.common.domain.type.UserId
import jakarta.persistence.LockModeType
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Lock
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import java.time.Instant
import java.util.UUID

interface UserSessionRepository : JpaRepository<UserSessionEntity, SessionId> {

    /**
     * Makes logins of one user wait for each other, so one device can't get two sessions.
     * NO KEY: audit entries refer to this user from their own transaction and would otherwise wait forever.
     */
    @Query("SELECT id FROM users WHERE id = :userId FOR NO KEY UPDATE", nativeQuery = true)
    fun lockUser(@Param("userId") userId: UserId): UserId?

    @Query("SELECT s FROM UserSessionEntity s WHERE s.userId = :userId AND s.endedAt IS NULL AND s.expiresAt > :now ORDER BY s.createdAt")
    fun findActive(@Param("userId") userId: UserId, @Param("now") now: Instant): List<UserSessionEntity>

    /** Also true for a device whose session has ended but isn't deleted yet. */
    fun existsByUserIdAndDeviceId(userId: UserId, deviceId: UUID): Boolean

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT s FROM UserSessionEntity s WHERE s.id = :id AND s.userId = :userId")
    fun findForUpdate(@Param("id") id: SessionId, @Param("userId") userId: UserId): UserSessionEntity?

    fun existsByIdAndUserIdAndEndedAtIsNullAndExpiresAtAfter(id: SessionId, userId: UserId, now: Instant): Boolean

    @Modifying
    @Query("DELETE FROM UserSessionEntity s WHERE s.endedAt <= :before OR s.expiresAt <= :before")
    fun deleteFinished(@Param("before") before: Instant): Int
}
