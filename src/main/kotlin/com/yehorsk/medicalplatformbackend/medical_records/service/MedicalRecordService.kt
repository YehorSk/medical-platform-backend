package com.yehorsk.medicalplatformbackend.medical_records.service

import com.yehorsk.medicalplatformbackend.appointments.database.model.AppointmentStatus
import com.yehorsk.medicalplatformbackend.appointments.database.repository.AppointmentRepository
import com.yehorsk.medicalplatformbackend.appointments.exceptions.AppointmentNotFoundException
import com.yehorsk.medicalplatformbackend.audit_logs.database.model.AuditLogAction
import com.yehorsk.medicalplatformbackend.audit_logs.database.model.AuditLogOutcome
import com.yehorsk.medicalplatformbackend.audit_logs.service.AuditLogService
import com.yehorsk.medicalplatformbackend.auth.database.entity.UserEntity
import com.yehorsk.medicalplatformbackend.auth.service.dto.response.PagedResponseDto
import com.yehorsk.medicalplatformbackend.common.domain.type.UserId
import com.yehorsk.medicalplatformbackend.common.security.CurrentUserProvider
import com.yehorsk.medicalplatformbackend.medical_records.service.dto.response.MedicalRecordSummaryDto
import com.yehorsk.medicalplatformbackend.patient_doctor_access.database.entity.AccessStatus
import org.springframework.data.domain.Page
import org.springframework.data.domain.PageRequest
import org.springframework.data.domain.Sort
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

        val medicalRecord = MedicalRecordEntity(
            appointment = appointment,
            title = request.title,
            doctor = currentUser,
            medicalCard = medicalCard,
            type = request.type,
            diagnosis = request.diagnosis,
            recommendations = request.recommendations,
            bodyParts = request.bodyParts.map { it.toBodyPartSelection() }.toMutableSet()
        )

        appointment.status = AppointmentStatus.COMPLETED
        appointmentRepository.save(appointment)

        val saved = medicalRecordRepository.save(medicalRecord)


        val attachments = attachmentService.storeAttachments(saved, currentUser, validatedFiles)

        return MedicalRecordCreatedResponseDto(
            id = saved.id!!,
            attachments = attachments,
            message = "Medical record created successfully"
        )
    }

    @Transactional
    fun getMedicalRecord(recordId: MedicalRecordId): MedicalRecordDetailsResponseDto {
        val currentUser = currentUserProvider.getCurrentUserEntity()
        val record = medicalRecordRepository.findById(recordId).orElseThrow { MedicalRecordNotFoundException() }
        attachmentService.checkCanView(currentUser, record)

        auditLogService.record(
            currentUser, record.medicalCard, AuditLogAction.READ, AuditLogOutcome.SUCCESS,
            "Viewed medical record $recordId"
        )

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
            appointmentId = record.appointment?.id,
            createdAt = record.createdAt,
            updatedAt = record.updatedAt,
            attachments = attachmentService.getAttachmentDtos(record, currentUser),
        )
    }

    @Transactional
    @PreAuthorize("hasRole('ROLE_PATIENT')")
    fun getMyMedicalRecords(
        request: GetMedicalRecordsWithFilterDto,
        page: Int,
        size: Int
    ): PagedResponseDto<MedicalRecordSummaryDto> {
        validateFilter(request)
        val patient = currentUserProvider.getCurrentUserEntity()
        val medicalCard = medicalCardRepository.findMedicalCardEntityByPatientId(patient.id!!)
            ?: throw PatientNotFoundException()

        val spec = MedicalRecordSpecification.buildDynamicSpecification(
            request,
            accessRestrictions = listOf(MedicalRecordSpecification.inMedicalCard(medicalCard.id!!))
        )
        val result = medicalRecordRepository.findAll(spec, pageRequest(page, size, request.sortDirection))

        auditLogService.record(
            patient, medicalCard, AuditLogAction.READ, AuditLogOutcome.SUCCESS,
            "Listed own medical records" + filterNote(request)
        )
        return result.toSummaryPage()
    }

    @Transactional
    @PreAuthorize("hasRole('ROLE_DOCTOR')")
    fun getPatientMedicalRecords(
        patientId: UserId,
        request: GetMedicalRecordsWithFilterDto,
        page: Int,
        size: Int
    ): PagedResponseDto<MedicalRecordSummaryDto> {
        validateFilter(request)
        val doctor = currentUserProvider.getCurrentUserEntity()
        val doctorId = doctor.id!!
        val medicalCard = medicalCardRepository.findMedicalCardEntityByPatientId(patientId)
            ?: throw PatientNotFoundException()
        val medicalCardId = medicalCard.id!!

        val hasApprovedAccess = medicalCard.doctors.any {
            it.doctor.id == doctorId && it.status == AccessStatus.APPROVED
        }

        // Decided before filtering, so a filter that matches nothing isn't mistaken for missing access
        if (!hasApprovedAccess && !medicalRecordRepository.existsByMedicalCardIdAndDoctorId(medicalCardId, doctorId)) {
            auditLogService.record(
                doctor, medicalCard, AuditLogAction.READ, AuditLogOutcome.DENIED,
                "Attempted to list patient medical records without approved access"
            )
            throw PatientNotFoundException()
        }

        val accessRestrictions = buildList {
            add(MedicalRecordSpecification.inMedicalCard(medicalCardId))
            // Without approved access only the doctor's own records; a doctorId filter can't widen this
            if (!hasApprovedAccess) add(MedicalRecordSpecification.hasDoctor(doctorId)!!)
        }
        val spec = MedicalRecordSpecification.buildDynamicSpecification(request, accessRestrictions)
        val result = medicalRecordRepository.findAll(spec, pageRequest(page, size, request.sortDirection))

        auditLogService.record(
            doctor, medicalCard, AuditLogAction.READ, AuditLogOutcome.SUCCESS,
            (if (hasApprovedAccess) "Listed patient medical records"
            else "Listed own medical records for patient (no approved access)") + filterNote(request)
        )
        return result.toSummaryPage()
    }

    private fun validateFilter(request: GetMedicalRecordsWithFilterDto) {
        if (request.search != null && request.search.length > MAX_SEARCH_LENGTH) {
            throw InvalidMedicalRecordFilterException("Search text must be at most $MAX_SEARCH_LENGTH characters")
        }
        if (request.types != null && request.types.size > MedicalRecordType.entries.size) {
            throw InvalidMedicalRecordFilterException("Too many record types")
        }
        if (request.from != null && request.to != null && request.from.isAfter(request.to)) {
            throw InvalidMedicalRecordFilterException("'from' must not be after 'to'")
        }
    }

    // The audit detail is shown to the patient, so it says only that a filter was used, never its values
    private fun filterNote(request: GetMedicalRecordsWithFilterDto): String =
        if (request == GetMedicalRecordsWithFilterDto(sortDirection = request.sortDirection)) "" else " (filtered)"

    private fun pageRequest(page: Int, size: Int, direction: Sort.Direction) = PageRequest.of(
        page.coerceAtLeast(0),
        size.coerceIn(1, MAX_PAGE_SIZE),
        Sort.by(direction, "createdAt")
    )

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
                    appointmentId = record.appointment?.id,
                    createdAt = record.createdAt,
                    attachmentCount = counts[record.id] ?: 0,
                )
            },
            page = number,
            size = size,
            hasNext = hasNext(),
            totalElements = totalElements,
            totalPages = totalPages
        )
    }

    private fun UserEntity.displayName() =
        listOfNotNull(title, firstName, lastName).filter { it.isNotBlank() }.joinToString(" ")

    private companion object {
        const val MAX_PAGE_SIZE = 50
        const val MAX_SEARCH_LENGTH = 100
    }

}
