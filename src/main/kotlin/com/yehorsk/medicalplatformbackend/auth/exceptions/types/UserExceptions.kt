package com.yehorsk.medicalplatformbackend.auth.exceptions.types

import com.yehorsk.medicalplatformbackend.auth.service.PasswordPolicy
import com.yehorsk.medicalplatformbackend.common.domain.exceptions.AppException
import org.springframework.http.HttpStatus

class EmailIsTakenException : AppException("EMAIL_TAKEN", HttpStatus.CONFLICT, "Email is already taken")
class InvalidCredentialsException : AppException("INVALID_CREDENTIALS", HttpStatus.UNAUTHORIZED, "Invalid credentials")
class InvalidTokenException : AppException("INVALID_TOKEN", HttpStatus.UNAUTHORIZED, "Invalid token")
class UserAlreadyExistException : AppException("USER_EXISTS", HttpStatus.CONFLICT, "User already exists")
class UserDoesNotExistException : AppException("USER_NOT_FOUND", HttpStatus.UNAUTHORIZED, "User does not exist")
class UserNotAuthenticatedException : AppException("UNAUTHORIZED", HttpStatus.UNAUTHORIZED, "Not authenticated")
// Same response for an unknown email, a missing/expired code and a wrong code, so it can't reveal which emails exist
class InvalidResetCodeException : AppException("INVALID_RESET_CODE",HttpStatus.BAD_REQUEST,"The code is invalid or has expired")
class TooManyAttemptsException : AppException("TOO_MANY_ATTEMPTS",HttpStatus.TOO_MANY_REQUESTS,"Too many failed attempts, please request a new code")
class TooManyRequestsException : AppException("TOO_MANY_REQUESTS",HttpStatus.TOO_MANY_REQUESTS,"Too many requests, please try again later")
class EmailNotVerifiedException : AppException("EMAIL_NOT_VERIFIED",HttpStatus.FORBIDDEN,"Email is not verified")
class TermsAcceptanceRequiredException : AppException("TERMS_ACCEPTANCE_REQUIRED",HttpStatus.FORBIDDEN,"Terms of Use must be accepted")
// The rule name is the only detail; the password itself is never included
class WeakPasswordException(val rule: PasswordPolicy.Rule) : AppException("WEAK_PASSWORD",HttpStatus.BAD_REQUEST,"Password does not meet requirements: ${rule.name}")
// 400, not 401, so clients don't treat a mistyped password as an expired session
class WrongCurrentPasswordException : AppException("WRONG_CURRENT_PASSWORD",HttpStatus.BAD_REQUEST,"Current password is incorrect")