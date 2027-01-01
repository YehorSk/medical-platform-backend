package com.yehorsk.medicalplatformbackend.common.validation

import com.yehorsk.medicalplatformbackend.auth.service.dto.request.RegisterRequestDto
import com.yehorsk.medicalplatformbackend.medical_card.database.entity.Gender
import com.yehorsk.medicalplatformbackend.user.service.dto.request.UpdateUserRequestDto
import jakarta.validation.Validation
import kotlin.test.Test
import kotlin.test.assertEquals

/** Names end up in emails to other people, so they must not carry links or whole messages. */
class ProfileRulesTest {

    private val validator = Validation.buildDefaultValidatorFactory().validator

    private fun invalidFields(request: Any): Set<String> =
        validator.validate(request).map { it.propertyPath.toString() }.toSet()

    private fun register(name: String = "Jana", phone: String = "+421900000001", email: String = "jana@example.com", license: String? = null) =
        RegisterRequestDto(
            email = email, password = "Long-password-1", passwordConfirm = "Long-password-1",
            firstName = name, lastName = name, phone = phone, role = "PATIENT", licenseNumber = license,
            gender = Gender.FEMALE, termsAccepted = true
        )

    private fun update(name: String) = UpdateUserRequestDto(firstName = name, lastName = name)

    private fun assertNames(expected: Set<String>, names: List<String>) = names.forEach { name ->
        listOf(register(name), update(name)).forEach {
            assertEquals(expected, invalidFields(it), "${it::class.simpleName}: ${name.take(60)}")
        }
    }

    @Test
    fun `real names are accepted`() = assertNames(
        emptySet(),
        listOf(
            "Ľudmila", "O'Brien", "O’Brien", "J. R.", "J.-P.", "Kováčová-Nagyová", "Мар’яна", "Ёлкина", "van der Berg",
            "'t Hart", "Zoe\u0308", "李", "a".repeat(50)
        )
    )

    @Test
    fun `links, markup and messages are refused as names`() = assertNames(
        setOf("firstName", "lastName"),
        listOf(
            "evil.com", "www.evil.com", "http://evil", "J.evil", "a@b", "<b>Jana</b>", "Win 100 EUR", "Jana\nNova",
            "Jana\u202Eavon", "-", ".", " ", "", "a".repeat(51), "a".repeat(200_000), "a. ".repeat(100_000)
        )
    )

    @Test
    fun `an empty name only gets the message that it is required`() = listOf("", " ").forEach { name ->
        listOf(register(name), update(name)).forEach { request ->
            assertEquals(
                setOf("{validation.first-name.required}", "{validation.last-name.required}"),
                validator.validate(request).map { it.messageTemplate }.toSet()
            )
        }
    }

    @Test
    fun `too long profile fields are refused before they reach the database`() {
        val text = "1".repeat(256)
        assertEquals(setOf("phone", "licenseNumber"), invalidFields(register(phone = text, license = text)))
        assertEquals(setOf("email"), invalidFields(register(email = "a@" + "b.".repeat(150) + "com")))
        assertEquals(
            setOf("title", "address", "phone", "emergencyContactName", "emergencyContactPhone"),
            invalidFields(
                UpdateUserRequestDto(
                    firstName = "Jana", lastName = "Nova", title = text, address = text, phone = text,
                    emergencyContactName = text, emergencyContactPhone = text
                )
            )
        )
    }

    @Test
    fun `usual titles and empty optional fields are accepted`() =
        listOf(null, "", "MUDr.", "doc. MUDr. Ing., Ph.D.", "Dr.h.c.").forEach {
            assertEquals(
                emptySet(),
                invalidFields(UpdateUserRequestDto("Jana", "Nova", title = it, address = "", phone = "+421 900 000 001"))
            )
        }
}
