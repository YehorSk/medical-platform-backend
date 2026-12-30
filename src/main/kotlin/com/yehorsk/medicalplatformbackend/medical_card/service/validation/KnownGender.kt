package com.yehorsk.medicalplatformbackend.medical_card.service.validation

import jakarta.validation.Constraint
import jakarta.validation.Payload
import kotlin.reflect.KClass

/** Null is allowed and means "not changed"; UNKNOWN is not. */
@Target(AnnotationTarget.FIELD)
@Retention(AnnotationRetention.RUNTIME)
@Constraint(validatedBy = [KnownGenderValidator::class])
annotation class KnownGender(
    val message: String = "{validation.gender.required}",
    val groups: Array<KClass<*>> = [],
    val payload: Array<KClass<out Payload>> = []
)
