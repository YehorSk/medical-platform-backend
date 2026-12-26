package com.yehorsk.medicalplatformbackend.auth.database.entity

import java.util.Locale
import com.yehorsk.medicalplatformbackend.common.domain.type.UserId
import com.yehorsk.medicalplatformbackend.doctor.database.entity.DoctorEntity
import com.yehorsk.medicalplatformbackend.medical_card.database.entity.MedicalCardEntity
import jakarta.persistence.CascadeType
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.FetchType
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.OneToOne
import jakarta.persistence.Table
import jakarta.validation.constraints.Email
import org.hibernate.annotations.CreationTimestamp
import org.hibernate.annotations.UpdateTimestamp
import java.time.Instant

@Entity
@Table(name = "users")
class UserEntity(

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    var id: UserId? = null,

    @field:Email
    @Column(nullable = false, unique = true)
    var email: String,

    @Column(nullable = false)
    var hashedPassword: String,

    @Column(name = "first_name", nullable = false)
    var firstName: String,

    @Column(name = "last_name", nullable = false)
    var lastName: String,

    @Column(nullable = true)
    var title: String? = null,

    @Column(nullable = true)
    var address: String? = null,

    @Column(nullable = true)
    var phone: String? = null,

    @Column(name = "emergency_contact_name", nullable = true)
    var emergencyContactName: String? = null,

    @Column(name = "emergency_contact_phone", nullable = true)
    var emergencyContactPhone: String? = null,

    @Column(name = "has_verified_email", nullable = false)
    var hasVerifiedEmail: Boolean = false,

    @Column(name = "terms_accepted_at", nullable = true)
    var termsAcceptedAt: Instant? = null,

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    var role: UserRole = UserRole.PATIENT,

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    var lang: UserLang = UserLang.EN,

    @OneToOne(
        fetch = FetchType.LAZY,
        mappedBy = "user",
        cascade = [CascadeType.ALL],
        orphanRemoval = true
    )
    var doctor: DoctorEntity? = null,

//    @OneToOne(
//        fetch = FetchType.LAZY,
//        mappedBy = "user",
//        cascade = [CascadeType.ALL],
//        orphanRemoval = true
//    )
//    var medicalCard: MedicalCardEntity? = null,

    @CreationTimestamp
    @Column(name = "created_at", updatable = false)
    var createdAt: Instant = Instant.now(),

    @UpdateTimestamp
    @Column(name = "updated_at")
    var updatedAt: Instant = Instant.now(),
)

enum class UserRole {
    PATIENT, DOCTOR, ADMIN
}

enum class UserLang(val locale: Locale) {
    EN(Locale.ENGLISH),
    SK(Locale.of("sk")),
    UA(Locale.of("uk")),
    RU(Locale.of("ru"));

    companion object {
        fun fromAcceptLanguage(header: String?): UserLang? {
            if (header.isNullOrBlank()) return null
            val ranges = try {
                Locale.LanguageRange.parse(header)
            } catch (_: IllegalArgumentException) {
                return null
            }
            val match = Locale.lookup(ranges, entries.map { it.locale }) ?: return null
            return entries.first { it.locale == match }
        }
    }
}

fun maxSessionsFor(role: UserRole): Int = when (role) {
    UserRole.PATIENT -> 1
    UserRole.DOCTOR -> 2
    UserRole.ADMIN -> 1
}