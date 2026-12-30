package com.yehorsk.medicalplatformbackend.medical_records.service

import com.yehorsk.medicalplatformbackend.medical_records.database.repository.MedicalRecordVersionRepository
import com.yehorsk.medicalplatformbackend.common.i18n.localized
import com.yehorsk.medicalplatformbackend.audit_logs.database.model.AuditSubject
import com.yehorsk.medicalplatformbackend.appointments.database.model.AppointmentStatus
import com.yehorsk.medicalplatformbackend.appointments.database.repository.AppointmentRepository
import com.yehorsk.medicalplatformbackend.appointments.exceptions.AppointmentNotFoundException
import com.yehorsk.medicalplatformbackend.audit_logs.database.model.AuditLogAction
import com.yehorsk.medicalplatformbackend.audit_logs.database.model.AuditLogOutcome
import com.yehorsk.medicalplatformbackend.audit_logs.service.AuditLogService
import com.yehorsk.medicalplatformbackend.auth.database.entity.UserEntity
import com.yehorsk.medicalplatformbackend.auth.service.dto.response.PagedResponseDto
import org.springframework.data.domain.Sort
import com.yehorsk.medicalplatformbackend.common.security.CurrentUserProvider
import com.yehorsk.medicalplatformbackend.medical_records.service.dto.response.MedicalRecordSummaryDto
import org.springframework.data.domain.Page
import com.yehorsk.medicalplatformbackend.medical_card.database.repository.MedicalCardRepository
import com.yehorsk.medicalplatformbackend.medical_records.database.entity.MedicalRecordEntity
import com.yehorsk.medicalplatformbackend.medical_records.database.repository.MedicalRecordRepository
import com.yehorsk.medicalplatformbackend.medical_records.mappers.toBodyPartSelection
import com.yehorsk.medicalplatformbackend.medical_records.database.entity.MedicalRecordType
import com.yehorsk.medicalplatformbackend.medical_records.database.repository.specification.MedicalRecordSpecification
import com.yehorsk.medicalplatformbackend.medical_records.exceptions.types.InvalidMedicalRecordFilterException
import com.yehorsk.medicalplatformbackend.medical_records.service.dto.request.CreateMedicalRecordRequestDto
import com.yehorsk.medicalplatformbackend.medical_records.service.dto.request.GetMedicalRecordsWithFilterDto
import com.yehorsk.medicalplatformbackend.medical_records.service.dto.response.MedicalRecordCreatedResponseDto
import com.yehorsk.medicalplatformbackend.medical_records.service.dto.response.MedicalRecordDetailsResponseDto
import com.yehorsk.medicalplatformbackend.medical_records.exceptions.types.MedicalRecordAlreadyExistsException
import com.yehorsk.medicalplatformbackend.medical_records.exceptions.types.MedicalRecordNotFoundException
import com.yehorsk.medicalplatformbackend.common.domain.type.MedicalRecordId
import com.yehorsk.medicalplatformbackend.patient_doctor_access.exceptions.types.PatientNotFoundException
import jakarta.transaction.Transactional
import org.slf4j.LoggerFactory
import org.springframework.security.access.prepost.PreAuthorize
import org.springframework.stereotype.Service
import org.springframework.web.multipart.MultipartFile
import kotlin.collections.get

@Service
class MedicalRecordService(
    private val medicalCardRepository: MedicalCardRepository,
    private val medicalRecordRepository: MedicalRecordRepository,
    private val appointmentRepository: AppointmentRepository,
    private val currentUserProvider: CurrentUserProvider,
    private val attachmentService: MedicalRecordAttachmentService,
    private val auditLogService: AuditLogService,
    private val listAccess: MedicalRecordListAccess,
    private val versionRepository: MedicalRecordVersionRepository,
) {

    private val logger = LoggerFactory.getLogger(MedicalRecordService::class.java)

    @Transactional
    @PreAuthorize("hasRole('DOCTOR')")
    fun createMedicalRecord(
        request: CreateMedicalRecordRequestDto,
        files: List<MultipartFile> = emptyList(),
    ): MedicalRecordCreatedResponseDto {
        logger.info("Creating medical record: appointmentId=${request.appointmentId}, patientId=${request.patientId}")

        val validatedFiles = attachmentService.validateFiles(files)

        val currentUser = currentUserProvider.getCurrentUserEntity()

        val appointment = appointmentRepository.findByDoctorIdAndId(currentUser.id!!, request.appointmentId)
            ?: run {
                logger.warn (
                    "Appointment not found. doctorId=${currentUser.id}, " +
                            "appointmentId=${request.appointmentId}"
                    )
                auditCreateDenied(currentUser, request)
                throw AppointmentNotFoundException()
            }

        if (medicalRecordRepository.existsByAppointmentId(request.appointmentId)) {
            logger.warn("Medical record already exists. doctorId=${currentUser.id}, appointmentId=${request.appointmentId}")
            throw MedicalRecordAlreadyExistsException()
        }

        if (appointment.patient.id != request.patientId) {
            logger.warn (
                "Appointment patient mismatch. doctorId=${currentUser.id}, " +
                        "appointmentId=${request.appointmentId}, " +
                        "expectedPatientId=${request.patientId}, " +
                        "actualPatientId=${appointment.patient.id}"
            )
            auditCreateDenied(currentUser, request)
            throw AppointmentNotFoundException()
        }

        val medicalCard = medicalCardRepository.findMedicalCardEntityByPatientId(request.patientId)
            ?: run {
                logger.warn(
                    "Medical card not found. patientId=${request.patientId}, " +
                            "doctorId=${currentUser.id}"
                )
                throw PatientNotFoundException()
            }

        if (!medicalCard.isApprovedFor(currentUser.id!!)) {
            auditLogService.record(
                currentUser, medicalCard, AuditLogAction.CREATE, AuditSubject.MEDICAL_RECORD, AuditLogOutcome.DENIED,
                "Attempted to create a medical record for appointment ${request.appointmentId} without approved access"
            )
            throw AppointmentNotFoundException()
        }

        val medicalRecord = MedicalRecordEntity(
            appointment = appointment,
            title = request.title,
            doctor = currentUser,
            medicalCard = medicalCard,
            type = request.type,
            diagnosis = request.diagnosis,
            description = request.description,
            recommendations = request.recommendations,
            bodyParts = request.bodyParts.map { it.toBodyPartSelection() }.toMutableSet()
        )

        appointment.status = AppointmentStatus.COMPLETED
        appointmentRepository.save(appointment)

        val saved = medicalRecordRepository.save(medicalRecord)


        val attachments = attachmentService.storeAttachments(saved, currentUser, validatedFiles)

        medicalRecordRepository.flush()
        auditLogService.record(
            currentUser, medicalCard, AuditLogAction.CREATE, AuditSubject.MEDICAL_RECORD, AuditLogOutcome.SUCCESS,
            "Created medical record ${saved.id} with ${attachments.size} attachment(s) " +
                    "and completed appointment ${request.appointmentId}"
        )

        return MedicalRecordCreatedResponseDto(
            id = saved.id!!,
            attachments = attachments,
            message = localized("medical-record.created")
        )
    }

    private fun auditCreateDenied(doctor: UserEntity, request: CreateMedicalRecordRequestDto) =
        auditLogService.recordForPatient(
            doctor.id!!, request.patientId, AuditLogAction.CREATE, AuditSubject.MEDICAL_RECORD, AuditLogOutcome.DENIED,
            "Attempted to create a medical record for appointment ${request.appointmentId} without access"
        )

    @Transactional
    fun getMedicalRecord(recordId: MedicalRecordId): MedicalRecordDetailsResponseDto {
        val currentUser = currentUserProvider.getCurrentUserEntity()
        val record = medicalRecordRepository.findById(recordId).orElseThrow { MedicalRecordNotFoundException() }
        attachmentService.checkCanView(currentUser, record)

        auditLogService.record(
            currentUser, record.medicalCard, AuditLogAction.READ, AuditSubject.MEDICAL_RECORD, AuditLogOutcome.SUCCESS,
            "Viewed medical record $recordId"
        )

        // Kept with the version it replaced
        val correctionReason = if (record.versionNumber > 1) {
            versionRepository.findByMedicalRecordIdAndVersionNumber(recordId, record.versionNumber - 1)?.reason
        } else null

        return MedicalRecordDetailsResponseDto(
            id = record.id!!,
            title = record.title,
            type = record.type,
            diagnosis = record.diagnosis,
            description = record.description,
            recommendations = record.recommendations,
            bodyParts = record.bodyParts.toList(),
            doctorId = record.doctor.id!!,
            doctorName = record.doctor.displayName(),
            patientId = record.medicalCard.patient?.id,
            patientGender = record.medicalCard.gender,
            appointmentId = (record.appointment ?: record.originalAppointment)?.id,
            createdAt = record.createdAt,
            updatedAt = record.updatedAt,
            version = record.versionNumber,
            status = record.status,
            correctedAt = record.correctedAt,
            correctionReason = correctionReason,
            enteredInErrorAt = record.enteredInErrorAt,
            errorReason = record.errorReason,
            attachments = attachmentService.getAttachmentDtos(record, currentUser),
        )
    }

    @Transactional
    @PreAuthorize("hasAnyRole('ROLE_PATIENT', 'ROLE_DOCTOR')")
    fun searchMedicalRecords(
        request: GetMedicalRecordsWithFilterDto,
        page: Int,
        size: Int
    ): PagedResponseDto<MedicalRecordSummaryDto> {
        validateFilter(request)
        val access = listAccess.forCurrentUser(request.patientId, AuditSubject.MEDICAL_RECORD, "medical records")

        val accessRestrictions = listOf(MedicalRecordSpecification.inMedicalCard(access.medicalCard.id!!))
        val spec = MedicalRecordSpecification.buildDynamicSpecification(request, accessRestrictions)
        val result = medicalRecordRepository.findAll(
            spec, MedicalRecordListAccess.pageRequest(page, size, request.sortDirection)
        )

        auditLogService.record(
            access.user, access.medicalCard, AuditLogAction.READ, AuditSubject.MEDICAL_RECORD, AuditLogOutcome.SUCCESS,
            access.listedDetail("medical records") + MedicalRecordListAccess.filterNote(
                filtered = request.copy(patientId = null, sortDirection = Sort.Direction.DESC) !=
                        GetMedicalRecordsWithFilterDto()
            )
        )
        return result.toSummaryPage()
    }

    private fun validateFilter(request: GetMedicalRecordsWithFilterDto) {
        if (request.search != null && request.search.length > MAX_SEARCH_LENGTH) {
            throw InvalidMedicalRecordFilterException(localized("error.search-too-long", MAX_SEARCH_LENGTH))
        }
        if (request.types != null && request.types.size > MedicalRecordType.entries.size) {
            throw InvalidMedicalRecordFilterException(localized("error.too-many-filter-values"))
        }
        if (request.from != null && request.to != null && request.from.isAfter(request.to)) {
            throw InvalidMedicalRecordFilterException(localized("error.date-range"))
        }
    }


    private fun Page<MedicalRecordEntity>.toSummaryPage(): PagedResponseDto<MedicalRecordSummaryDto> {
        val counts = attachmentService.countAttachments(content.mapNotNull { it.id })
        return PagedResponseDto(
            content = content.map { record ->
                MedicalRecordSummaryDto(
                    id = record.id!!,
                    title = record.title,
                    type = record.type,
                    doctorId = record.doctor.id!!,
                    doctorName = record.doctor.displayName(),
                    appointmentId = (record.appointment ?: record.originalAppointment)?.id,
                    createdAt = record.createdAt,
                    attachmentCount = counts[record.id] ?: 0,
                    status = record.status,
                    correctedAt = record.correctedAt,
                )
            },
            page = number,
            size = size,
            hasNext = hasNext(),
            totalElements = totalElements,
            totalPages = totalPages
        )
    }


    private companion object {
        const val MAX_SEARCH_LENGTH = MedicalRecordListAccess.MAX_SEARCH_LENGTH
    }

}
