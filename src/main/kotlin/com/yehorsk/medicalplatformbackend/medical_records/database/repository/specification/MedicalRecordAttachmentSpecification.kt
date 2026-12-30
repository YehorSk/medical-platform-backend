package com.yehorsk.medicalplatformbackend.medical_records.database.repository.specification

import com.yehorsk.medicalplatformbackend.medical_records.database.entity.MedicalRecordStatus
import com.yehorsk.medicalplatformbackend.common.domain.type.MedicalCardId
import com.yehorsk.medicalplatformbackend.medical_card.database.entity.MedicalCardEntity
import com.yehorsk.medicalplatformbackend.medical_records.database.entity.AttachmentKind
import com.yehorsk.medicalplatformbackend.medical_records.database.entity.AttachmentStatus
import com.yehorsk.medicalplatformbackend.medical_records.database.entity.MedicalRecordAttachmentEntity
import com.yehorsk.medicalplatformbackend.medical_records.database.entity.MedicalRecordEntity
import com.yehorsk.medicalplatformbackend.medical_records.database.entity.MedicalRecordType
import com.yehorsk.medicalplatformbackend.medical_records.service.dto.request.GetAttachmentsWithFilterDto
import jakarta.persistence.criteria.Path
import jakarta.persistence.criteria.Root
import org.springframework.data.jpa.domain.Specification
import java.time.Instant

object MedicalRecordAttachmentSpecification {

    private fun Root<MedicalRecordAttachmentEntity>.record(): Path<MedicalRecordEntity> = get("medicalRecord")

    // Access restriction: always applied, never taken from the client
    fun inMedicalCard(medicalCardId: MedicalCardId): Specification<MedicalRecordAttachmentEntity> =
        Specification { root, _, cb ->
            cb.equal(root.record().get<MedicalCardEntity>("medicalCard").get<MedicalCardId>("id"), medicalCardId)
        }

    fun recordNotEnteredInError(): Specification<MedicalRecordAttachmentEntity> =
        Specification { root, _, cb ->
            cb.notEqual(root.record().get<MedicalRecordStatus>("status"), MedicalRecordStatus.ENTERED_IN_ERROR)
        }

    fun hasRecordTypes(types: List<MedicalRecordType>?): Specification<MedicalRecordAttachmentEntity>? {
        if (types.isNullOrEmpty()) return null
        return Specification { root, _, _ ->
            root.record().get<MedicalRecordType>("type").`in`(types)
        }
    }

    fun hasKinds(kinds: List<AttachmentKind>?): Specification<MedicalRecordAttachmentEntity>? {
        if (kinds.isNullOrEmpty()) return null
        val contentTypes = kinds.flatMap { it.contentTypes }.toSet()
        return Specification { root, _, _ ->
            root.get<String>("contentType").`in`(contentTypes)
        }
    }

    // Empty means AVAILABLE only: by default the list shows files that can actually be opened
    fun hasStatuses(statuses: List<AttachmentStatus>?): Specification<MedicalRecordAttachmentEntity> {
        val effective = statuses?.takeIf { it.isNotEmpty() } ?: listOf(AttachmentStatus.AVAILABLE)
        return Specification { root, _, _ ->
            root.get<AttachmentStatus>("status").`in`(effective)
        }
    }

    fun createdBetween(from: Instant?, to: Instant?): Specification<MedicalRecordAttachmentEntity>? {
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

    fun filenameContains(search: String?): Specification<MedicalRecordAttachmentEntity>? {
        if (search.isNullOrBlank()) return null
        val pattern = containsPattern(search)
        return Specification { root, _, cb ->
            cb.like(cb.lower(root.get("originalFilename")), pattern, LIKE_ESCAPE)
        }
    }

    /**
     * [accessRestrictions] come from the service (card, and author when the doctor has no approved access);
     * the request's filters are added on top and can only narrow the result.
     */
    fun buildDynamicSpecification(
        request: GetAttachmentsWithFilterDto,
        accessRestrictions: List<Specification<MedicalRecordAttachmentEntity>>,
    ): Specification<MedicalRecordAttachmentEntity> {
        val specifications = accessRestrictions + listOfNotNull(
            hasStatuses(request.statuses),
            hasRecordTypes(request.recordTypes),
            hasKinds(request.kinds),
            createdBetween(request.from, request.to),
            filenameContains(request.search),
        )
        return Specification.allOf(specifications)
    }
}
