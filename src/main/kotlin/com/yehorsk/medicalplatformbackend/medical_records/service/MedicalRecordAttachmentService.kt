package com.yehorsk.medicalplatformbackend.medical_records.service

import com.yehorsk.medicalplatformbackend.medical_records.database.entity.MedicalRecordStatus
import com.yehorsk.medicalplatformbackend.medical_records.exceptions.types.MedicalRecordEnteredInErrorException
import com.yehorsk.medicalplatformbackend.common.i18n.localized
import com.yehorsk.medicalplatformbackend.audit_logs.database.model.AuditSubject
import com.yehorsk.medicalplatformbackend.audit_logs.database.model.AuditLogAction
import com.yehorsk.medicalplatformbackend.audit_logs.database.model.AuditLogOutcome
import com.yehorsk.medicalplatformbackend.audit_logs.service.AuditLogService
import com.yehorsk.medicalplatformbackend.auth.database.entity.UserEntity
import com.yehorsk.medicalplatformbackend.common.domain.events.attachment.AttachmentEvent
import com.yehorsk.medicalplatformbackend.common.domain.type.MedicalRecordAttachmentId
import com.yehorsk.medicalplatformbackend.common.domain.type.MedicalRecordId
import com.yehorsk.medicalplatformbackend.common.infra.EventPublisher
import com.yehorsk.medicalplatformbackend.common.security.CurrentUserProvider
import com.yehorsk.medicalplatformbackend.common.service.FileStorageService
import com.yehorsk.medicalplatformbackend.auth.service.dto.response.PagedResponseDto
import org.springframework.data.domain.Sort
import com.yehorsk.medicalplatformbackend.medical_records.database.entity.AttachmentKind
import com.yehorsk.medicalplatformbackend.medical_records.database.entity.AttachmentStatus
import com.yehorsk.medicalplatformbackend.medical_records.database.entity.MedicalRecordType
import com.yehorsk.medicalplatformbackend.medical_records.database.repository.specification.MedicalRecordAttachmentSpecification
import com.yehorsk.medicalplatformbackend.medical_records.exceptions.types.InvalidMedicalRecordFilterException
import com.yehorsk.medicalplatformbackend.medical_records.service.dto.request.GetAttachmentsWithFilterDto
import com.yehorsk.medicalplatformbackend.medical_records.service.dto.response.PatientAttachmentDto
import com.yehorsk.medicalplatformbackend.medical_records.database.entity.MedicalRecordAttachmentEntity
import com.yehorsk.medicalplatformbackend.medical_records.database.entity.MedicalRecordEntity
import com.yehorsk.medicalplatformbackend.medical_records.database.repository.MedicalRecordAttachmentRepository
import com.yehorsk.medicalplatformbackend.medical_records.database.repository.MedicalRecordRepository
import com.yehorsk.medicalplatformbackend.medical_records.exceptions.types.AttachmentNotAvailableException
import com.yehorsk.medicalplatformbackend.medical_records.exceptions.types.AttachmentNotFoundException
import com.yehorsk.medicalplatformbackend.medical_records.exceptions.types.InvalidAttachmentException
import com.yehorsk.medicalplatformbackend.medical_records.exceptions.types.MedicalRecordNotFoundException
import com.yehorsk.medicalplatformbackend.medical_records.exceptions.types.UnsupportedAttachmentTypeException
import com.yehorsk.medicalplatformbackend.medical_records.service.dto.response.AttachmentDownload
import com.yehorsk.medicalplatformbackend.medical_records.service.dto.response.AttachmentResponseDto
import org.apache.tika.Tika
import org.slf4j.LoggerFactory
import org.springframework.boot.context.properties.ConfigurationProperties
import org.springframework.security.access.prepost.PreAuthorize
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import org.springframework.web.multipart.MultipartFile
import java.security.MessageDigest

@ConfigurationProperties("medical-platform.attachments")
data class AttachmentProperties(
    val maxFilesPerRecord: Int = 10,
    val allowedContentTypes: Set<String> = setOf(
        "application/pdf",
        "image/jpeg",
        "image/png",
        "image/webp",
        "application/dicom",
        "text/plain",
    ),
)

class ValidatedFile(val file: MultipartFile, val contentType: String)

@Service
class MedicalRecordAttachmentService(
    private val medicalRecordRepository: MedicalRecordRepository,
    private val attachmentRepository: MedicalRecordAttachmentRepository,
    private val auditLogService: AuditLogService,
    private val fileStorageService: FileStorageService,
    private val currentUserProvider: CurrentUserProvider,
    private val eventPublisher: EventPublisher,
    private val props: AttachmentProperties,
    private val listAccess: MedicalRecordListAccess,
) {

    private val logger = LoggerFactory.getLogger(javaClass)
    private val tika = Tika()

    fun validateFiles(files: List<MultipartFile>, alreadyAttached: Int = 0): List<ValidatedFile> {
        if (alreadyAttached + files.size > props.maxFilesPerRecord) {
            throw InvalidAttachmentException(localized("error.attachment.too-many", props.maxFilesPerRecord))
        }
        return files.map { file ->
            if (file.isEmpty) throw InvalidAttachmentException(localized("error.attachment.empty", file.originalFilename.orEmpty()))
            val detected = file.inputStream.use { tika.detect(it, file.originalFilename) }
            if (detected !in props.allowedContentTypes) {
                logger.warn("Rejected upload: detected type {}", detected)
                throw UnsupportedAttachmentTypeException(detected)
            }
            ValidatedFile(file, detected)
        }
    }

    fun storeAttachments(
        record: MedicalRecordEntity,
        uploadedBy: UserEntity,
        files: List<ValidatedFile>
    ): List<AttachmentResponseDto> {
        return files.map { validated ->
            val file = validated.file
            val attachment = attachmentRepository.save(
                MedicalRecordAttachmentEntity(
                    medicalRecord = record,
                    uploadedBy = uploadedBy,
                    originalFilename = sanitizeFilename(file.originalFilename),
                    contentType = validated.contentType,
                    sizeBytes = file.size,
                    sha256 = sha256(file),
                )
            )
            val attachmentId = attachment.id!!
            try {
                fileStorageService.uploadToQuarantine(attachmentId, file, validated.contentType)
                eventPublisher.publishAfterCommit(AttachmentEvent.Uploaded(attachmentId = attachmentId))
            } catch (e: Exception) {
                logger.error("Failed to store attachment {} for record {}", attachmentId, record.id, e)
                attachment.status = AttachmentStatus.UPLOAD_FAILED
            }
            attachment.toDto(includeVirusName = true)
        }
    }

    @Transactional
    @PreAuthorize("hasRole('DOCTOR')")
    fun addAttachments(recordId: MedicalRecordId, files: List<MultipartFile>): List<AttachmentResponseDto> {
        val currentUser = currentUserProvider.getCurrentUserEntity()
        val record = medicalRecordRepository.findById(recordId).orElseThrow { MedicalRecordNotFoundException() }
        // Only the author, and only while they have APPROVED access; denied looks like a missing record
        if (!record.canBeChangedBy(currentUser.id!!)) {
            auditLogService.record(
                currentUser, record.medicalCard, AuditLogAction.UPDATE, AuditSubject.ATTACHMENT, AuditLogOutcome.DENIED,
                "Attempted to add attachments to medical record $recordId without access"
            )
            throw MedicalRecordNotFoundException()
        }
        if (record.status == MedicalRecordStatus.ENTERED_IN_ERROR) throw MedicalRecordEnteredInErrorException()
        if (files.isEmpty()) throw InvalidAttachmentException(localized("error.attachment.none"))

        val validated = validateFiles(files, alreadyAttached = countActiveAttachments(recordId))
        val stored = storeAttachments(record, currentUser, validated)

        attachmentRepository.flush()
        auditLogService.record(
            currentUser, record.medicalCard, AuditLogAction.UPDATE, AuditSubject.ATTACHMENT, AuditLogOutcome.SUCCESS,
            "Added ${stored.size} attachment(s) to medical record $recordId: " +
                    stored.joinToString { it.id.toString() }
        )

        logger.info("Doctor {} added {} attachment(s) to record {}", currentUser.id, stored.size, recordId)
        return stored
    }

    @Transactional(readOnly = true)
    fun getAttachments(recordId: MedicalRecordId): List<AttachmentResponseDto> {
        val record = medicalRecordRepository.findById(recordId).orElseThrow { MedicalRecordNotFoundException() }
        val currentUser = currentUserProvider.getCurrentUserEntity()
        checkCanView(currentUser, record)

        val attachments = getAttachmentDtos(record, currentUser)
        auditLogService.record(
            currentUser, record.medicalCard, AuditLogAction.READ, AuditSubject.ATTACHMENT, AuditLogOutcome.SUCCESS,
            "Listed attachments of medical record $recordId"
        )
        return attachments
    }

    fun getAttachmentDtos(record: MedicalRecordEntity, viewer: UserEntity): List<AttachmentResponseDto> {
        val isAuthor = record.doctor.id == viewer.id
        return attachmentRepository.findAllByMedicalRecordIdOrderByCreatedAtAsc(record.id!!)
            .map { it.toDto(includeVirusName = isAuthor) }
    }

    @Transactional(readOnly = true)
    @PreAuthorize("hasAnyRole('ROLE_PATIENT', 'ROLE_DOCTOR')")
    fun searchAttachments(
        request: GetAttachmentsWithFilterDto,
        page: Int,
        size: Int
    ): PagedResponseDto<PatientAttachmentDto> {
        validateFilter(request)
        val access = listAccess.forCurrentUser(request.patientId, AuditSubject.ATTACHMENT, "attachments")

        val accessRestrictions = listOf(
            MedicalRecordAttachmentSpecification.inMedicalCard(access.medicalCard.id!!),
            MedicalRecordAttachmentSpecification.recordNotEnteredInError(),
        )
        val spec = MedicalRecordAttachmentSpecification.buildDynamicSpecification(request, accessRestrictions)
        val result = attachmentRepository.findAll(
            spec, MedicalRecordListAccess.pageRequest(page, size, request.sortDirection)
        )

        auditLogService.record(
            access.user, access.medicalCard, AuditLogAction.READ, AuditSubject.ATTACHMENT, AuditLogOutcome.SUCCESS,
            access.listedDetail("attachments") + MedicalRecordListAccess.filterNote(
                filtered = request.copy(patientId = null, sortDirection = Sort.Direction.DESC) !=
                        GetAttachmentsWithFilterDto()
            )
        )

        return PagedResponseDto(
            content = result.content.map { attachment ->
                val record = attachment.medicalRecord
                PatientAttachmentDto(
                    id = attachment.id!!,
                    originalFilename = attachment.originalFilename,
                    contentType = attachment.contentType,
                    kind = AttachmentKind.of(attachment.contentType),
                    sizeBytes = attachment.sizeBytes,
                    status = attachment.status,
                    createdAt = attachment.createdAt,
                    recordId = record.id!!,
                    recordTitle = record.title,
                    recordType = record.type,
                    recordCreatedAt = record.createdAt,
                    doctorId = record.doctor.id!!,
                    doctorName = record.doctor.displayName(),
                )
            },
            page = result.number,
            size = result.size,
            hasNext = result.hasNext(),
            totalElements = result.totalElements,
            totalPages = result.totalPages
        )
    }

    private fun validateFilter(request: GetAttachmentsWithFilterDto) {
        val maxSearch = MedicalRecordListAccess.MAX_SEARCH_LENGTH
        if (request.search != null && request.search.length > maxSearch) {
            throw InvalidMedicalRecordFilterException(localized("error.search-too-long", maxSearch))
        }
        if ((request.recordTypes?.size ?: 0) > MedicalRecordType.entries.size ||
            (request.kinds?.size ?: 0) > AttachmentKind.entries.size ||
            (request.statuses?.size ?: 0) > AttachmentStatus.entries.size
        ) {
            throw InvalidMedicalRecordFilterException(localized("error.too-many-filter-values"))
        }
        if (request.from != null && request.to != null && request.from.isAfter(request.to)) {
            throw InvalidMedicalRecordFilterException(localized("error.date-range"))
        }
    }

    fun countAttachments(recordIds: Collection<MedicalRecordId>): Map<MedicalRecordId, Int> {
        if (recordIds.isEmpty()) return emptyMap()
        return attachmentRepository.countByMedicalRecordIds(recordIds)
            .associate { (id, count) -> id as MedicalRecordId to (count as Long).toInt() }
    }

    @Transactional(readOnly = true)
    fun downloadAttachment(recordId: MedicalRecordId, attachmentId: MedicalRecordAttachmentId): AttachmentDownload {
        val record = medicalRecordRepository.findById(recordId).orElseThrow { MedicalRecordNotFoundException() }
        val user = currentUserProvider.getCurrentUserEntity()
        checkCanView(user, record)

        val attachment = attachmentRepository.findByIdAndMedicalRecordId(attachmentId, recordId)
            ?: run {
                auditLogService.record(
                    user, record.medicalCard, AuditLogAction.READ, AuditSubject.ATTACHMENT, AuditLogOutcome.FAILED,
                    "Attempted to download missing attachment $attachmentId of medical record $recordId"
                )
                throw AttachmentNotFoundException()
            }

        if (attachment.status != AttachmentStatus.AVAILABLE) {
            auditLogService.record(
                user, record.medicalCard, AuditLogAction.READ, AuditSubject.ATTACHMENT, AuditLogOutcome.FAILED,
                "Attempted to download attachment $attachmentId of medical record $recordId " +
                        "with status ${attachment.status}"
            )
            throw AttachmentNotAvailableException(attachment.status.name)
        }

        val content = fileStorageService.download(attachmentId)
        auditLogService.record(
            user, record.medicalCard, AuditLogAction.READ, AuditSubject.ATTACHMENT, AuditLogOutcome.SUCCESS,
            "Downloaded attachment $attachmentId of medical record $recordId"
        )
        return AttachmentDownload(
            filename = attachment.originalFilename,
            contentType = attachment.contentType,
            sizeBytes = attachment.sizeBytes,
            content = content,
        )
    }

    fun checkCanView(user: UserEntity, record: MedicalRecordEntity) {
        if (!record.canBeViewedBy(user.id!!)) {
            auditLogService.record(
                user, record.medicalCard, AuditLogAction.READ, AuditSubject.MEDICAL_RECORD, AuditLogOutcome.DENIED,
                "Attempted to access medical record ${record.id} without access"
            )
            throw MedicalRecordNotFoundException()
        }
    }

    private fun countActiveAttachments(recordId: MedicalRecordId): Int =
        attachmentRepository.findAllByMedicalRecordIdOrderByCreatedAtAsc(recordId)
            .count { it.status == AttachmentStatus.PENDING_SCAN || it.status == AttachmentStatus.AVAILABLE }

    private fun sha256(file: MultipartFile): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream.use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read == -1) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun sanitizeFilename(name: String?): String {
        val base = name?.substringAfterLast('/')?.substringAfterLast('\\')?.trim().orEmpty()
        val cleaned = base.replace(Regex("[\\p{Cntrl}\"]"), "_").take(255)
        return cleaned.ifBlank { "file" }
    }

    private fun MedicalRecordAttachmentEntity.toDto(includeVirusName: Boolean) = AttachmentResponseDto(
        id = id!!,
        originalFilename = originalFilename,
        contentType = contentType,
        sizeBytes = sizeBytes,
        status = status,
        virusName = if (includeVirusName) virusName else null,
        createdAt = createdAt,
        scannedAt = scannedAt,
    )
}
