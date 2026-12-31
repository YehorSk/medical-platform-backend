package com.yehorsk.medicalplatformbackend.appointments.database.model

import com.yehorsk.medicalplatformbackend.auth.database.entity.UserEntity
import com.yehorsk.medicalplatformbackend.common.domain.type.AppointmentId
import com.yehorsk.medicalplatformbackend.common.domain.type.PatientHasDoctorId
import com.yehorsk.medicalplatformbackend.doctor.database.entity.SpecializationEntity
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.FetchType
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.JoinColumn
import jakarta.persistence.ManyToOne
import jakarta.persistence.Table
import org.hibernate.annotations.CreationTimestamp
import org.hibernate.annotations.UpdateTimestamp
import jakarta.persistence.UniqueConstraint
import java.time.Instant

@Entity
@Table(
    name = "appointments",
    uniqueConstraints = [
        UniqueConstraint(name = "uk_appointments_held_slot", columnNames = ["doctor_id", "date_time", "holds_slot"])
    ]
)
class AppointmentEntity (
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    var id: AppointmentId? = null,

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "doctor_id")
    var doctor: UserEntity,

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "patient_id")
    var patient: UserEntity,

    @Enumerated(EnumType.STRING)
    var status: AppointmentStatus = AppointmentStatus.PENDING,

    var note: String = "",

    @Column(name = "date_time")
    var dateTime: Instant,

    @CreationTimestamp
    @Column(name = "created_at", updatable = false)
    var createdAt: Instant = Instant.now(),

    @UpdateTimestamp
    @Column(name = "updated_at")
    var updatedAt: Instant = Instant.now(),

    @Column(name = "reminder_sent_at")
    var reminderSentAt: Instant? = null,

    ){
    @Column(
        name = "holds_slot",
        insertable = false,
        updatable = false,
        columnDefinition = "boolean generated always as " +
                "(case when status in ('CANCELLED', 'REJECTED') then null else true end) stored"
    )
    private var holdsSlot: Boolean? = null

    fun confirm() {
        check(status == AppointmentStatus.PENDING) { "Only pending appointments can be confirmed" }
        status = AppointmentStatus.CONFIRMED
    }

    fun reject() {
        check(status == AppointmentStatus.PENDING) { "Only pending appointments can be rejected" }
        status = AppointmentStatus.REJECTED
    }

    fun cancel() {
        check(status == AppointmentStatus.PENDING || status == AppointmentStatus.CONFIRMED) {
            "Only pending or confirmed appointments can be cancelled"
        }
        status = AppointmentStatus.CANCELLED
    }

    fun complete() {
        check(status == AppointmentStatus.CONFIRMED) { "Only confirmed appointments can be completed" }
        status = AppointmentStatus.COMPLETED
    }
}

enum class AppointmentStatus {
    PENDING, CONFIRMED, REJECTED, CANCELLED, COMPLETED
}