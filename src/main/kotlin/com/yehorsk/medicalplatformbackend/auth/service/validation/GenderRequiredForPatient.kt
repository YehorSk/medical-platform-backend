package com.yehorsk.medicalplatformbackend.auth.service.validation

import jakarta.validation.Constraint
import jakarta.validation.Payload
import kotlin.reflect.KClass

@Target(AnnotationTarget.CLASS)
@Retention(AnnotationRetention.RUNTIME)
@Constraint(validatedBy = [GenderRequiredForPatientValidator::class])
annotation class GenderRequiredForPatient(
    val message: String = "{validation.gender.required}",
    val groups: Array<KClass<*>> = [],
    val payload: Array<KClass<out Payload>> = []
)
