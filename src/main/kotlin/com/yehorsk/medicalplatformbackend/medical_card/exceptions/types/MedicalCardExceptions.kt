package com.yehorsk.medicalplatformbackend.medical_card.exceptions.types

import com.yehorsk.medicalplatformbackend.common.i18n.LocalizedText
import com.yehorsk.medicalplatformbackend.common.domain.exceptions.AppException
import org.springframework.http.HttpStatus

class InvalidMedicalCardDataException(text: LocalizedText): AppException("INVALID_MEDICAL_CARD_DATA", HttpStatus.BAD_REQUEST, text)

