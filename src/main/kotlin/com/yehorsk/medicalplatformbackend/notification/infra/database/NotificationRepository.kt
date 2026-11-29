package com.yehorsk.medicalplatformbackend.notification.infra.database

import com.yehorsk.medicalplatformbackend.common.domain.type.NotificationId
import com.yehorsk.medicalplatformbackend.common.domain.type.UserId
import com.yehorsk.medicalplatformbackend.notification.infra.database.model.NotificationEntity
import com.yehorsk.medicalplatformbackend.notification.infra.database.model.NotificationType
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import java.time.Instant
import java.util.UUID

interface NotificationRepository : JpaRepository<NotificationEntity, NotificationId> {

    fun findFirstByUserIdAndTypeAndReferenceIdAndReadAtIsNull(
        userId: UserId,
        type: NotificationType,
        referenceId: UUID
    ): NotificationEntity?

    fun findAllByUserIdOrderByCreatedAtDesc(userId: UserId, pageable: Pageable): Page<NotificationEntity>

    fun findAllByUserIdAndReadAtIsNullOrderByCreatedAtDesc(userId: UserId, pageable: Pageable): Page<NotificationEntity>

    // Scoped by user: someone else's notification id simply matches nothing
    @Modifying
    @Query("""
        UPDATE NotificationEntity n SET n.readAt = :now
        WHERE n.id = :id AND n.userId = :userId AND n.readAt IS NULL
    """)
    fun markRead(@Param("id") id: NotificationId, @Param("userId") userId: UserId, @Param("now") now: Instant): Int

    fun existsByIdAndUserId(id: NotificationId, userId: UserId): Boolean

    @Modifying
    @Query("""
        UPDATE NotificationEntity n SET n.readAt = :now
        WHERE n.userId = :userId AND n.readAt IS NULL
    """)
    fun markAllRead(@Param("userId") userId: UserId, @Param("now") now: Instant): Int

    @Modifying
    @Query("""
        DELETE FROM NotificationEntity n
        WHERE (n.readAt IS NOT NULL AND n.readAt < :readBefore)
        OR n.createdAt < :createdBefore
    """)
    fun deleteExpired(@Param("readBefore") readBefore: Instant, @Param("createdBefore") createdBefore: Instant): Int
}
