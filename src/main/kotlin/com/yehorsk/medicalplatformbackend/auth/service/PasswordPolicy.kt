package com.yehorsk.medicalplatformbackend.auth.service

import com.yehorsk.medicalplatformbackend.common.i18n.localized
import com.yehorsk.medicalplatformbackend.common.i18n.LocalizedText
import com.yehorsk.medicalplatformbackend.auth.exceptions.types.WeakPasswordException
import org.springframework.core.io.ClassPathResource
import org.springframework.stereotype.Component

@Component
class PasswordPolicy internal constructor(
    private val commonPasswords: Set<String>
) {

    constructor() : this(loadCommonPasswords())

    companion object {
        const val MIN_LENGTH = 12
        const val MAX_LENGTH = 64

        const val MAX_BYTES = 72

        private const val MIN_PERSONAL_PART_LENGTH = 3
        private const val COMMON_PASSWORDS_FILE = "security/common-passwords.txt"

        fun messageFor(rule: Rule): LocalizedText {
            val key = "error.auth.password.${rule.name}"
            return when (rule) {
                Rule.TOO_SHORT -> localized(key, MIN_LENGTH)
                Rule.TOO_LONG -> localized(key, MAX_LENGTH)
                else -> localized(key)
            }
        }

        private fun loadCommonPasswords(): Set<String> =
            ClassPathResource(COMMON_PASSWORDS_FILE).inputStream.bufferedReader().useLines { lines ->
                lines.map { it.trim() }
                    .filter { it.isNotEmpty() && !it.startsWith("#") }
                    .map { it.lowercase() }
                    .toHashSet()
            }
    }

    enum class Rule {
        TOO_SHORT,
        TOO_LONG,
        TOO_COMMON,
        CONTAINS_PERSONAL_INFO,
        SAME_AS_CURRENT
    }

    fun validate(password: String, email: String, firstName: String?, lastName: String?) {
        val length = password.codePointCount(0, password.length)
        if (length < MIN_LENGTH) throw WeakPasswordException(Rule.TOO_SHORT)
        if (length > MAX_LENGTH || password.toByteArray(Charsets.UTF_8).size > MAX_BYTES) {
            throw WeakPasswordException(Rule.TOO_LONG)
        }

        val lowered = password.lowercase()
        if (lowered in commonPasswords) throw WeakPasswordException(Rule.TOO_COMMON)

        if (personalParts(email, firstName, lastName).any { lowered.contains(it) }) {
            throw WeakPasswordException(Rule.CONTAINS_PERSONAL_INFO)
        }
    }

    private fun personalParts(email: String, firstName: String?, lastName: String?): Set<String> {
        val localPart = email.substringBefore("@").lowercase()
        return buildSet {
            add(localPart)
            addAll(localPart.split('.', '_', '-', '+'))
            firstName?.let { add(it.trim().lowercase()) }
            lastName?.let { add(it.trim().lowercase()) }
        }.filter { it.length >= MIN_PERSONAL_PART_LENGTH }.toSet()
    }
}
