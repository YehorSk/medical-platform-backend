package com.yehorsk.medicalplatformbackend.common.util

import com.yehorsk.medicalplatformbackend.common.domain.type.SessionId
import com.yehorsk.medicalplatformbackend.common.domain.type.UserId
import com.yehorsk.medicalplatformbackend.auth.database.entity.UserRole
import com.yehorsk.medicalplatformbackend.auth.exceptions.types.InvalidTokenException
import io.jsonwebtoken.Claims
import io.jsonwebtoken.Jwts
import io.jsonwebtoken.io.Decoders
import io.jsonwebtoken.security.Keys
import org.springframework.beans.factory.annotation.Value
import org.springframework.stereotype.Service
import java.time.Instant
import java.util.Date
import java.util.UUID


@Service
class JwtService(
    @param:Value("\${jwt.secret}") private val jwtSecret: String,
    @param:Value("\${jwt.expiration-minutes}") private val expirationMinutes: Int,
) {

    private val signingKey = Keys.hmacShaKeyFor(
        Decoders.BASE64.decode(jwtSecret)
    )

    private val accessTokenValidityMs = expirationMinutes * 60 * 1000L
    val refreshTokenValidityMs = 30 * 24 * 60 * 60 * 1000L

    private fun generateToken(
        userId: UserId,
        type: String,
        role: UserRole,
        sessionId: SessionId,
        expiry: Long
    ): String {
        val now = Date()
        val expiryDate = Date(now.time + expiry)
        return Jwts
            .builder()
            // Without it, two tokens made in the same second would be identical
            .id(UUID.randomUUID().toString())
            .subject(userId.toString())
            .claim("role", role.name)
            .claim("type", type)
            .claim("sid", sessionId.toString())
            .issuedAt(now)
            .expiration(expiryDate)
            .signWith(signingKey, Jwts.SIG.HS256)
            .compact()
    }

    fun generateAccessToken(userId: UserId, role: UserRole, sessionId: SessionId): String {
        return generateToken(userId, "access", role, sessionId, accessTokenValidityMs)
    }

    fun generateRefreshToken(userId: UserId, role: UserRole, sessionId: SessionId): String {
        return generateToken(userId, "refresh", role, sessionId, refreshTokenValidityMs)
    }

    fun validateAccessToken(token: String): Boolean {
        val claims = parseAllClaims(token) ?: return false
        if (claims["sid"] == null) return false
        val tokenType = claims["type"] as? String ?: return false
        return tokenType == "access"
    }

    fun validateRefreshToken(token: String): Boolean {
        val claims = parseAllClaims(token) ?: return false
        if (claims["sid"] == null) return false
        val tokenType = claims["type"] as? String ?: return false
        return tokenType == "refresh"
    }

    fun getUserIdFromToken(token: String): UserId {
        val claims = parseAllClaims(token) ?: throw InvalidTokenException()
        return UUID.fromString(claims.subject)
    }

    /** Tokens from before sessions existed have none and are refused. */
    fun getSessionIdFromToken(token: String): SessionId {
        val sessionId = parseAllClaims(token)?.get("sid") as? String ?: throw InvalidTokenException()
        return UUID.fromString(sessionId)
    }

    fun getExpirationFromToken(token: String): Instant {
        val claims = parseAllClaims(token) ?: throw InvalidTokenException()
        return claims.expiration.toInstant()
    }

    fun getUserRoleFromToken(token: String): UserRole {
        val claims = parseAllClaims(token) ?: throw InvalidTokenException()
        return UserRole.valueOf(claims["role"] as String)
    }

    private fun parseAllClaims(token: String): Claims? {
        val rawToken = if(token.startsWith("Bearer ")) {
            token.removePrefix("Bearer ")
        } else token

        return try {
            Jwts.parser()
                .verifyWith(signingKey)
                .build()
                .parseSignedClaims(rawToken)
                .payload
        }catch (e: Exception){
            null
        }
    }
}