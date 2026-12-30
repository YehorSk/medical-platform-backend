package com.yehorsk.medicalplatformbackend.medical_records.database.repository.specification

import com.yehorsk.medicalplatformbackend.medical_records.database.entity.MedicalRecordStatus
import com.yehorsk.medicalplatformbackend.auth.database.entity.UserEntity
import com.yehorsk.medicalplatformbackend.common.domain.type.MedicalCardId
import com.yehorsk.medicalplatformbackend.common.domain.type.MedicalRecordAttachmentId
import com.yehorsk.medicalplatformbackend.common.domain.type.MedicalRecordId
import com.yehorsk.medicalplatformbackend.common.domain.type.UserId
import com.yehorsk.medicalplatformbackend.medical_card.database.entity.MedicalCardEntity
import com.yehorsk.medicalplatformbackend.medical_records.database.entity.MedicalRecordAttachmentEntity
import com.yehorsk.medicalplatformbackend.medical_records.database.entity.MedicalRecordEntity
import com.yehorsk.medicalplatformbackend.medical_records.database.entity.MedicalRecordType
import com.yehorsk.medicalplatformbackend.medical_records.service.dto.request.GetMedicalRecordsWithFilterDto
import org.springframework.data.jpa.domain.Specification
import java.time.Instant

internal const val LIKE_ESCAPE = '\\'

// Lower-cased "%text%" with % and _ escaped, so the client can't send its own LIKE pattern
internal fun containsPattern(search: String): String =
    "%" + search.trim().lowercase()
        .replace("\\", "\\\\")
        .replace("%", "\\%")
        .replace("_", "\\_") + "%"

object MedicalRecordSpecification {

    // Access restriction: always applied, never taken from the client
    fun inMedicalCard(medicalCardId: MedicalCardId): Specification<MedicalRecordEntity> =
        Specification { root, _, cb ->
            cb.equal(root.get<MedicalCardEntity>("medicalCard").get<MedicalCardId>("id"), medicalCardId)
        }

    fun hasDoctor(doctorId: UserId?): Specification<MedicalRecordEntity>? {
        if (doctorId == null) return null
        return Specification { root, _, cb ->
            cb.equal(root.get<UserEntity>("doctor").get<UserId>("id"), doctorId)
        }
    }

    fun notEnteredInError(): Specification<MedicalRecordEntity> =
        Specification { root, _, cb ->
            cb.notEqual(root.get<MedicalRecordStatus>("status"), MedicalRecordStatus.ENTERED_IN_ERROR)
        }

    fun hasTypes(types: List<MedicalRecordType>?): Specification<MedicalRecordEntity>? {
        if (types.isNullOrEmpty()) return null
        return Specification { root, _, _ ->
            root.get<MedicalRecordType>("type").`in`(types)
        }
    }

    fun titleOrDoctorContains(search: String?): Specification<MedicalRecordEntity>? {
        if (search.isNullOrBlank()) return null
        val pattern = containsPattern(search)
        return Specification { root, _, cb ->
            val doctor = root.get<UserEntity>("doctor")
            val doctorName = cb.concat(
                cb.concat(cb.lower(doctor.get("firstName")), " "),
                cb.lower(doctor.get("lastName"))
            )
            cb.or(
                cb.like(cb.lower(root.get("title")), pattern, LIKE_ESCAPE),
                cb.like(doctorName, pattern, LIKE_ESCAPE)
            )
        }
    }

    fun createdBetween(from: Instant?, to: Instant?): Specification<MedicalRecordEntity>? {
        if (from == null && to == null) return null
        return Specification { root, _, cb ->
            val createdAt = root.get<Instant>("createdAt")
            when {
                from != null && to != null -> cb.between(createdAt, from, to)
                from != null -> cb.greaterThanOrEqualTo(createdAt, from)
                else -> cb.lessThanOrEqualTo(createdAt, to)
            }
        }
    }

    fun hasAttachments(hasAttachments: Boolean?): Specification<MedicalRecordEntity>? {
        if (hasAttachments == null) return null
        return Specification { root, query, cb ->
            val subquery = query!!.subquery(MedicalRecordAttachmentId::class.java)
            val attachment = subquery.from(MedicalRecordAttachmentEntity::class.java)
            subquery.select(attachment.get("id"))
            subquery.where(
                cb.equal(
                    attachment.get<MedicalRecordEntity>("medicalRecord").get<MedicalRecordId>("id"),
                    root.get<MedicalRecordId>("id")
                )
            )
            if (hasAttachments) cb.exists(subquery) else cb.not(cb.exists(subquery))
        }
    }

    /**
     * [accessRestrictions] come from the service (card, and author when the doctor has no approved access);
     * the request's filters are added on top and can only narrow the result.
     */
    fun buildDynamicSpecification(
        request: GetMedicalRecordsWithFilterDto,
        accessRestrictions: List<Specification<MedicalRecordEntity>>,
    ): Specification<MedicalRecordEntity> {
        val specifications = accessRestrictions + listOfNotNull(
            hasTypes(request.types),
            titleOrDoctorContains(request.search),
            hasDoctor(request.doctorId),
            createdBetween(request.from, request.to),
            hasAttachments(request.hasAttachments),
            if (request.includeEnteredInError) null else notEnteredInError(),
        )
        return Specification.allOf(specifications)
    }
}
