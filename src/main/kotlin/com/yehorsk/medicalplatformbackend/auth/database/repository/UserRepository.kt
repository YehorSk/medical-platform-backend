package com.yehorsk.medicalplatformbackend.auth.database.repository

import org.springframework.data.jpa.repository.Query
import com.yehorsk.medicalplatformbackend.auth.database.entity.UserLang
import com.yehorsk.medicalplatformbackend.common.domain.type.UserId
import com.yehorsk.medicalplatformbackend.auth.database.entity.UserEntity
import org.springframework.data.jpa.repository.JpaRepository

interface UserLanguage {
    val id: UserId
    val lang: UserLang
}

interface UserRepository : JpaRepository<UserEntity, UserId> {

    fun existsByEmail(email: String): Boolean

    fun findUserEntityById(id: UserId): UserEntity?

    fun findByEmail(email: String): UserEntity?

    fun existsByIdAndTermsAcceptedAtIsNotNull(id: UserId): Boolean

    @Query("select u.id as id, u.lang as lang from UserEntity u where u.id in :ids")
    fun findLanguages(ids: Collection<UserId>): List<UserLanguage>

}