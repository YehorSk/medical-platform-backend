package com.yehorsk.medicalplatformbackend.auth.exceptions.types

import com.yehorsk.medicalplatformbackend.common.i18n.localized
import com.yehorsk.medicalplatformbackend.auth.service.PasswordPolicy
import com.yehorsk.medicalplatformbackend.common.domain.exceptions.AppException
import org.springframework.http.HttpStatus

class EmailIsTakenException : AppException("EMAIL_TAKEN", HttpStatus.CONFLICT, localized("error.auth.email-taken"))
class InvalidCredentialsException : AppException("INVALID_CREDENTIALS", HttpStatus.UNAUTHORIZED, localized("error.auth.invalid-credentials"))
class InvalidTokenException : AppException("INVALID_TOKEN", HttpStatus.UNAUTHORIZED, localized("error.auth.invalid-token"))
// Same response for an unknown session and one of another user, so IDs can't be probed
class SessionNotFoundException : AppException("SESSION_NOT_FOUND", HttpStatus.NOT_FOUND, localized("error.auth.session-not-found"))
class UserAlreadyExistException : AppException("USER_EXISTS", HttpStatus.CONFLICT, localized("error.auth.user-exists"))
class UserDoesNotExistException : AppException("USER_NOT_FOUND", HttpStatus.UNAUTHORIZED, localized("error.auth.user-not-found"))
class UserNotAuthenticatedException : AppException("UNAUTHORIZED", HttpStatus.UNAUTHORIZED, localized("error.auth.not-authenticated"))
// Same response for an unknown email, a missing/expired code and a wrong code, so it can't reveal which emails exist
class InvalidResetCodeException : AppException("INVALID_RESET_CODE",HttpStatus.BAD_REQUEST,localized("error.auth.invalid-reset-code"))
class TooManyAttemptsException : AppException("TOO_MANY_ATTEMPTS",HttpStatus.TOO_MANY_REQUESTS,localized("error.auth.too-many-attempts"))
class TooManyRequestsException : AppException("TOO_MANY_REQUESTS",HttpStatus.TOO_MANY_REQUESTS,localized("error.auth.too-many-requests"))
class EmailNotVerifiedException : AppException("EMAIL_NOT_VERIFIED",HttpStatus.FORBIDDEN,localized("error.auth.email-not-verified"))
class TermsAcceptanceRequiredException : AppException("TERMS_ACCEPTANCE_REQUIRED",HttpStatus.FORBIDDEN,localized("error.auth.terms-required"))
// The rule name is the only detail; the password itself is never included
class WeakPasswordException(val rule: PasswordPolicy.Rule) : AppException("WEAK_PASSWORD",HttpStatus.BAD_REQUEST,PasswordPolicy.messageFor(rule), reason = rule.name)
// 400, not 401, so clients don't treat a mistyped password as an expired session
class WrongCurrentPasswordException : AppException("WRONG_CURRENT_PASSWORD",HttpStatus.BAD_REQUEST,localized("error.auth.wrong-current-password"))