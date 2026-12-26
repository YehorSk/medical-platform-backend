package com.yehorsk.medicalplatformbackend.auth.service

import com.yehorsk.medicalplatformbackend.audit_logs.database.model.AuditLogAction
import com.yehorsk.medicalplatformbackend.audit_logs.service.AuthEventService
import com.yehorsk.medicalplatformbackend.auth.database.entity.UserEntity
import com.yehorsk.medicalplatformbackend.auth.database.entity.UserLang
import com.yehorsk.medicalplatformbackend.auth.database.repository.UserRepository
import org.springframework.stereotype.Service

@Service
class UserLanguageService(
    private val userRepository: UserRepository,
    private val authEventService: AuthEventService,
) {

    /**
     * Saves and audits a new language; choosing the current one changes nothing, so nothing is audited.
     * The caller must already have checked that the request comes from [user].
     */
    fun change(user: UserEntity, lang: UserLang) {
        if (user.lang == lang) return
        user.lang = lang
        userRepository.save(user)
        authEventService.record(user.id!!, AuditLogAction.PROFILE_UPDATED, detail = "changedFields=lang")
    }
}
