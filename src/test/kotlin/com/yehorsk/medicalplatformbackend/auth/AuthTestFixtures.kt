package com.yehorsk.medicalplatformbackend.auth

import com.yehorsk.medicalplatformbackend.auth.database.repository.UserSessionRepository
import com.yehorsk.medicalplatformbackend.auth.database.entity.UserSessionEntity
import com.yehorsk.medicalplatformbackend.auth.database.entity.UserEntity
import com.yehorsk.medicalplatformbackend.auth.database.entity.UserRole
import com.yehorsk.medicalplatformbackend.common.util.PasswordEncoder
import com.yehorsk.medicalplatformbackend.doctor.database.entity.DoctorEntity
import io.jsonwebtoken.Jwts
import io.jsonwebtoken.io.Decoders
import io.jsonwebtoken.security.Keys
import org.mockito.Mockito.mock
import org.mockito.Mockito.mockingDetails
import org.springframework.data.redis.core.StringRedisTemplate
import org.springframework.data.redis.core.ValueOperations
import java.security.MessageDigest
import java.time.Duration
import java.time.Instant
import java.util.Base64
import java.util.Date
import java.util.UUID

const val TEST_JWT_SECRET = "dGVzdC1vbmx5LXNlY3JldC10ZXN0LW9ubHktc2VjcmV0LTEyMzQ1Ng=="
const val OTHER_JWT_SECRET = "b3RoZXItb25seS1zZWNyZXQtb3RoZXItb25seS1zZWNyZXQtNjU0MzIx"
const val TEST_PASSWORD = "Tr1cky-Horse-Battery!"

private val encoder = PasswordEncoder()

fun testUser(role: UserRole = UserRole.PATIENT, doctorApproved: Boolean = true) = UserEntity(
    id = UUID.randomUUID(), email = "jane@example.com", hashedPassword = encoder.encode(TEST_PASSWORD)!!,
    firstName = "Jane", lastName = "Doe", role = role, hasVerifiedEmail = true
).also {
    if (role == UserRole.DOCTOR) it.doctor = DoctorEntity(licenseNumber = "L-1", user = it, approved = doctorApproved)
}

fun signedToken(
    userId: UUID,
    type: String,
    sessionId: UUID? = UUID.randomUUID(),
    issuedAt: Instant = Instant.now().minusSeconds(3600),
    expiresAt: Instant = Instant.now().plusSeconds(3600),
    secret: String = TEST_JWT_SECRET,
): String = Jwts.builder()
    .subject(userId.toString())
    .claim("role", UserRole.PATIENT.name)
    .claim("type", type)
    .apply { sessionId?.let { claim("sid", it.toString()) } }
    .issuedAt(Date.from(issuedAt))
    .expiration(Date.from(expiresAt))
    .signWith(Keys.hmacShaKeyFor(Decoders.BASE64.decode(secret)), Jwts.SIG.HS256)
    .compact()

fun sha256(token: String): String =
    Base64.getEncoder().encodeToString(MessageDigest.getInstance("SHA-256").digest(token.toByteArray()))

/** Arguments of every call to [method] on a mock. */
fun callsTo(mock: Any, method: String): List<List<Any?>> =
    mockingDetails(mock).invocations.filter { it.method.name == method }.map { it.arguments.toList() }

/** Session table kept in memory. */
class FakeSessions {
    val rows = linkedMapOf<UUID, UserSessionEntity>()
    val active get() = rows.values.filter { it.isActive(Instant.now()) }

    val repository: UserSessionRepository = mock(UserSessionRepository::class.java) { call ->
        val args = call.arguments
        when (call.method.name) {
            "lockUser" -> args[0]
            "findActive" -> active.filter { it.userId == args[0] }.sortedBy { it.createdAt }
            "existsByUserIdAndDeviceId" -> rows.values.any { it.userId == args[0] && it.deviceId == args[1] }
            "findForUpdate" -> rows[args[0]]?.takeIf { it.userId == args[1] }
            "existsByIdAndUserIdAndEndedAtIsNullAndExpiresAtAfter" ->
                rows[args[0]]?.let { it.userId == args[1] && it.isActive(args[2] as Instant) } ?: false
            "save" -> (args[0] as UserSessionEntity).also { rows[it.id] = it }
            "deleteFinished" -> 0
            else -> null
        }
    }
}

/** Keeps values and their time to live in memory; nothing expires by itself. */
class FakeRedis {
    val values = mutableMapOf<String, String>()
    val ttls = mutableMapOf<String, Duration>()

    @Suppress("UNCHECKED_CAST")
    private val ops = mock(ValueOperations::class.java) { call ->
        val key = call.arguments.firstOrNull() as? String
        when (call.method.name) {
            "get" -> values[key]
            "set" -> {
                values[key!!] = call.getArgument(1)
                ttls[key] = call.getArgument(2)
                null
            }
            "increment" -> ((values[key]?.toLong() ?: 0) + 1).also { values[key!!] = it.toString() }
            else -> null
        }
    } as ValueOperations<String, String>

    val template: StringRedisTemplate = mock(StringRedisTemplate::class.java) { call ->
        when (call.method.name) {
            "opsForValue" -> ops
            "expire" -> true.also { ttls[call.getArgument(0)] = call.getArgument(1) }
            "delete" -> when (val keys = call.getArgument<Any>(0)) {
                is Collection<*> -> keys.count { values.remove(it) != null }.toLong()
                else -> values.remove(keys) != null
            }
            else -> null
        }
    }

    fun clear() {
        values.clear()
        ttls.clear()
    }
}
