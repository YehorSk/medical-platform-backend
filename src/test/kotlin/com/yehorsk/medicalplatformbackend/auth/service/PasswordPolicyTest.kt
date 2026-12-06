package com.yehorsk.medicalplatformbackend.auth.service

import com.yehorsk.medicalplatformbackend.auth.exceptions.types.WeakPasswordException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class PasswordPolicyTest {

    private val policy = PasswordPolicy(setOf("passwordpassword", "qwertyuiop123"))

    private fun ruleFor(password: String, email: String = "jane.doe@example.com", first: String = "Jane", last: String = "Doe") =
        assertFailsWith<WeakPasswordException> { policy.validate(password, email, first, last) }.rule

    @Test
    fun `accepts a long unrelated password`() {
        policy.validate("correct horse battery", "jane.doe@example.com", "Jane", "Doe")
    }

    @Test
    fun `rejects passwords shorter than 12 characters`() {
        assertEquals(PasswordPolicy.Rule.TOO_SHORT, ruleFor("short pass1"))
    }

    @Test
    fun `rejects passwords longer than 64 characters`() {
        assertEquals(PasswordPolicy.Rule.TOO_LONG, ruleFor("a".repeat(65)))
    }

    @Test
    fun `rejects passwords over bcrypt's 72-byte limit even when under 64 characters`() {
        // 30 characters, 3 bytes each in UTF-8 = 90 bytes
        assertEquals(PasswordPolicy.Rule.TOO_LONG, ruleFor("密".repeat(30)))
    }

    @Test
    fun `counts characters, not UTF-16 units, for the minimum length`() {
        policy.validate("😀".repeat(12), "jane.doe@example.com", "Jane", "Doe")
    }

    @Test
    fun `rejects common passwords case-insensitively`() {
        assertEquals(PasswordPolicy.Rule.TOO_COMMON, ruleFor("PasswordPassword"))
    }

    @Test
    fun `rejects passwords containing the name or email`() {
        assertEquals(PasswordPolicy.Rule.CONTAINS_PERSONAL_INFO, ruleFor("my name is JANE ok"))
        assertEquals(PasswordPolicy.Rule.CONTAINS_PERSONAL_INFO, ruleFor("doe and some more words"))
        assertEquals(PasswordPolicy.Rule.CONTAINS_PERSONAL_INFO, ruleFor("xx jane.doe xx yy"))
    }

    @Test
    fun `ignores very short name parts`() {
        // "Al" and "Li" are under 3 characters, so a password merely containing them is fine
        policy.validate("totally alright line", "al.li@example.com", "Al", "Li")
    }

    @Test
    fun `bundled common-password list loads`() {
        val bundled = PasswordPolicy()
        val e = assertFailsWith<WeakPasswordException> {
            bundled.validate("Unbelievable", "someone@example.com", "Some", "One")
        }
        assertEquals(PasswordPolicy.Rule.TOO_COMMON, e.rule)
    }
}
