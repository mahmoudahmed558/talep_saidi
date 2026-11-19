package com.elsaidi.TalebSaidi.common.exception;

import lombok.Getter;
import org.springframework.http.HttpStatus;

@Getter
public enum ErrorCode {
    // Generic
    INTERNAL_SERVER_ERROR("GEN-001", "An unexpected error occurred", HttpStatus.INTERNAL_SERVER_ERROR),
    VALIDATION_FAILED("GEN-002", "Validation failed for request parameters", HttpStatus.BAD_REQUEST),
    RESOURCE_NOT_FOUND("GEN-003", "Requested resource was not found", HttpStatus.NOT_FOUND),
    METHOD_NOT_ALLOWED("GEN-004", "HTTP method not allowed", HttpStatus.METHOD_NOT_ALLOWED),

    // Auth & Security
    UNAUTHORIZED("SEC-001", "Authentication required or token expired", HttpStatus.UNAUTHORIZED),
    ACCESS_DENIED("SEC-002", "You do not have permission to perform this action", HttpStatus.FORBIDDEN),
    TENANT_ACCESS_DENIED("SEC-003", "Cross-tenant access is strictly prohibited", HttpStatus.FORBIDDEN),
    INVALID_CREDENTIALS("SEC-004", "Invalid phone number or password", HttpStatus.UNAUTHORIZED),
    SESSION_EXPIRED("SEC-005", "Session has expired or was terminated from another device", HttpStatus.UNAUTHORIZED),
    OTP_INVALID_OR_EXPIRED("SEC-006", "OTP is invalid or has expired", HttpStatus.BAD_REQUEST),
    OTP_RATE_LIMITED("SEC-007", "Too many OTP attempts. Please wait before retrying", HttpStatus.TOO_MANY_REQUESTS),
    DEVICE_LIMIT_REACHED("SEC-008", "Maximum registered devices reached for this account. Please contact support to reset your device", HttpStatus.FORBIDDEN),
    DEVICE_REVOKED("SEC-009", "This device has been revoked. Please contact support to reset your device", HttpStatus.FORBIDDEN),
    RATE_LIMIT_EXCEEDED("SEC-010", "Too many requests. Please slow down and try again later", HttpStatus.TOO_MANY_REQUESTS),
    CAPTCHA_REQUIRED("SEC-011", "Human verification (CAPTCHA) failed or is required", HttpStatus.FORBIDDEN),

    // Identity & Account Lifecycle
    USER_NOT_FOUND("IDN-001", "User account not found", HttpStatus.NOT_FOUND),
    PHONE_ALREADY_REGISTERED("IDN-002", "Phone number is already registered", HttpStatus.CONFLICT),
    EMAIL_ALREADY_REGISTERED("IDN-003", "Email address is already registered", HttpStatus.CONFLICT),
    ACCOUNT_STATE_INVALID("IDN-004", "Operation not allowed for current account state", HttpStatus.BAD_REQUEST),

    // Business Rules & Concurrency
    CONCURRENCY_CONFLICT("BIZ-001", "Resource was modified by another transaction. Please retry", HttpStatus.CONFLICT),
    ACTIVATION_CODE_ALREADY_USED("BIZ-002", "Activation code has already been redeemed", HttpStatus.CONFLICT),
    ACTIVATION_CODE_INVALID("BIZ-003", "Activation code is invalid or inactive", HttpStatus.BAD_REQUEST),
    ENROLLMENT_REQUIRED("BIZ-004", "Active course enrollment is required to access this content", HttpStatus.FORBIDDEN),
    MODERATOR_CANNOT_PUBLISH("BIZ-005", "Moderator cannot publish content directly; submission for teacher review required", HttpStatus.FORBIDDEN),
    EXAM_ALREADY_SUBMITTED("BIZ-006", "Exam attempt is already submitted or timed out", HttpStatus.BAD_REQUEST),
    EXAM_TIME_EXPIRED("BIZ-007", "Exam window or duration has expired", HttpStatus.BAD_REQUEST),
    EXAM_DISCONNECT_TIMEOUT("BIZ-008", "Reconnection window (60s) has expired; exam has been auto-submitted", HttpStatus.BAD_REQUEST);

    private final String code;
    private final String defaultMessage;
    private final HttpStatus httpStatus;

    ErrorCode(String code, String defaultMessage, HttpStatus httpStatus) {
        this.code = code;
        this.defaultMessage = defaultMessage;
        this.httpStatus = httpStatus;
    }
}
