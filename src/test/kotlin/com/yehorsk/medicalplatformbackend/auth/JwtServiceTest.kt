package com.yehorsk.medicalplatformbackend.auth

import com.yehorsk.medicalplatformbackend.auth.database.entity.UserRole
import com.yehorsk.medicalplatformbackend.auth.exceptions.types.InvalidTokenException
import com.yehorsk.medicalplatformbackend.common.util.JwtService
import java.time.Duration
import java.time.Instant
import java.util.Base64
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class JwtServiceTest {

    private val jwt = JwtService(TEST_JWT_SECRET, 15)
    private val userId = UUID.randomUUID()
    private val sessionId = UUID.randomUUID()

    private fun assertRejected(token: String) {
        assertFalse(jwt.validateAccessToken(token))
        assertFalse(jwt.validateRefreshToken(token))
        assertFailsWith<InvalidTokenException> { jwt.getUserIdFromToken(token) }
        assertFailsWith<InvalidTokenException> { jwt.getUserRoleFromToken(token) }
        assertFailsWith<InvalidTokenException> { jwt.getSessionIdFromToken(token) }
        assertFailsWith<InvalidTokenException> { jwt.getExpirationFromToken(token) }
    }

    private fun assertExpiresIn(expected: Duration, token: String) {
        val left = Duration.between(Instant.now(), jwt.getExpirationFromToken(token))
        assertTrue(left <= expected && left > expected.minusSeconds(30), "expires in $left")
    }

    @Test
    fun `tokens carry the user, role and expiry`() {
        val access = jwt.generateAccessToken(userId, UserRole.DOCTOR, sessionId)
        val refresh = jwt.generateRefreshToken(userId, UserRole.PATIENT, sessionId)

        assertEquals(userId, jwt.getUserIdFromToken(access))
        assertEquals(sessionId, jwt.getSessionIdFromToken(access))
        assertEquals(sessionId, jwt.getSessionIdFromToken(refresh))
        assertEquals(UserRole.DOCTOR, jwt.getUserRoleFromToken(access))
        assertEquals(UserRole.PATIENT, jwt.getUserRoleFromToken(refresh))
        assertExpiresIn(Duration.ofMinutes(15), access)
        assertExpiresIn(Duration.ofDays(30), refresh)
    }

    @Test
    fun `access and refresh tokens are not interchangeable`() {
        val access = jwt.generateAccessToken(userId, UserRole.PATIENT, sessionId)
        val refresh = jwt.generateRefreshToken(userId, UserRole.PATIENT, sessionId)

        assertTrue(jwt.validateAccessToken(access))
        assertFalse(jwt.validateRefreshToken(access))
        assertTrue(jwt.validateRefreshToken(refresh))
        assertFalse(jwt.validateAccessToken(refresh))
    }

    @Test
    fun `tokens made in the same second differ`() {
        assertEquals(20, List(20) { jwt.generateRefreshToken(userId, UserRole.PATIENT, sessionId) }.toSet().size)
    }

    @Test
    fun `tokens from before sessions existed are refused`() {
        assertFalse(jwt.validateAccessToken(signedToken(userId, "access", sessionId = null)))
        assertFalse(jwt.validateRefreshToken(signedToken(userId, "refresh", sessionId = null)))
    }

    @Test
    fun `Bearer prefix is accepted`() {
        val token = "Bearer ${jwt.generateAccessToken(userId, UserRole.PATIENT, sessionId)}"
        assertTrue(jwt.validateAccessToken(token))
        assertEquals(userId, jwt.getUserIdFromToken(token))
    }

    @Test
    fun `expired token is rejected`() =
        assertRejected(signedToken(userId, "access", expiresAt = Instant.now().minusSeconds(60)))

    @Test
    fun `token signed with another key is rejected`() =
        assertRejected(signedToken(userId, "access", secret = OTHER_JWT_SECRET))

    @Test
    fun `changed role is rejected`() {
        val (header, payload, signature) = jwt.generateAccessToken(userId, UserRole.PATIENT, sessionId).split(".")
        val changed = String(Base64.getUrlDecoder().decode(payload)).replace("PATIENT", "ADMIN")
        assertTrue("ADMIN" in changed)
        assertRejected("$header.${encode(changed)}.$signature")
    }

    @Test
    fun `unsigned and malformed tokens are rejected`() {
        val payload = """{"sub":"$userId","role":"ADMIN","type":"access","exp":4102444800}"""
        assertRejected("${encode("""{"alg":"none"}""")}.${encode(payload)}.")
        listOf("", "not-a-token", "a.b.c").forEach(::assertRejected)
    }

    private fun encode(json: String) = Base64.getUrlEncoder().withoutPadding().encodeToString(json.toByteArray())
}
