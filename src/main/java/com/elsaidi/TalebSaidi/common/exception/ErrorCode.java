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
    EXAM_DISCONNECT_TIMEOUT("BIZ-008", "Reconnection window (60s) has expired; exam has been auto-submitted", HttpStatus.BAD_REQUEST),

    // Teacher Space & Multi-tenancy
    TEACHER_NOT_FOUND("TEN-001", "Teacher profile not found", HttpStatus.NOT_FOUND),
    TEACHER_SLUG_ALREADY_EXISTS("TEN-002", "Teacher space slug is already in use", HttpStatus.CONFLICT),
    STAFF_ALREADY_ASSIGNED("TEN-003", "Staff user is already assigned to a teacher space", HttpStatus.CONFLICT),
    STAFF_LIMIT_EXCEEDED("TEN-004", "Teacher space has reached maximum staff limit", HttpStatus.CONFLICT),
    STAFF_NOT_FOUND("TEN-005", "Staff member not found in teacher space", HttpStatus.NOT_FOUND),
    INVALID_STAFF_ROLE("TEN-006", "Assigned staff user must have MODERATOR role", HttpStatus.BAD_REQUEST),
    TEACHER_SUSPENDED("TEN-007", "Teacher space is suspended", HttpStatus.FORBIDDEN),
    USER_NOT_TEACHER("TEN-008", "Target user does not have TEACHER role", HttpStatus.BAD_REQUEST),
    STAFF_PERMISSION_DENIED("TEN-009", "Staff member does not hold the required permission", HttpStatus.FORBIDDEN),
    STAFF_SUSPENDED("TEN-010", "Staff membership is suspended or inactive", HttpStatus.FORBIDDEN),
    INVALID_PERMISSION_KEY("TEN-011", "Unknown or unsupported staff permission key", HttpStatus.BAD_REQUEST),
    STUDENT_QUOTA_EXCEEDED("TEN-012", "Teacher space has reached maximum student quota", HttpStatus.CONFLICT),
    VIDEO_QUOTA_EXCEEDED("TEN-013", "Teacher space has reached maximum video quota", HttpStatus.CONFLICT),

    // Support Scope Operations
    SUPPORT_TARGET_NOT_STUDENT("SUP-001", "Support operations are strictly restricted to STUDENT accounts", HttpStatus.FORBIDDEN),
    SUPPORT_REASON_REQUIRED("SUP-002", "A valid operational reason is required for support actions", HttpStatus.BAD_REQUEST),

    // Catalog & Content
    COURSE_NOT_FOUND("CAT-001", "Course not found", HttpStatus.NOT_FOUND),
    COURSE_SLUG_ALREADY_EXISTS("CAT-002", "Course slug is already in use within this teacher space", HttpStatus.CONFLICT),
    COURSE_STATE_INVALID("CAT-003", "Operation is not allowed for the current course status", HttpStatus.BAD_REQUEST),
    SECTION_NOT_FOUND("CAT-004", "Course section not found", HttpStatus.NOT_FOUND),
    SECTION_REORDER_INVALID("CAT-005", "Reorder request must contain exact unique section IDs belonging to this course", HttpStatus.BAD_REQUEST),
    LEARNING_PATH_NOT_FOUND("CAT-006", "Learning path not found", HttpStatus.NOT_FOUND),
    LEARNING_PATH_COURSE_INVALID("CAT-007", "Course cannot be added to learning path because it does not exist or belongs to another teacher", HttpStatus.BAD_REQUEST),
    LEARNING_PATH_REORDER_INVALID("CAT-008", "Reorder request must contain exact unique course IDs belonging to this learning path", HttpStatus.BAD_REQUEST),
    LEARNING_PATH_STATE_INVALID("CAT-009", "Operation is not allowed for the current learning path status", HttpStatus.BAD_REQUEST),
    LESSON_NOT_FOUND("CAT-010", "Lesson not found", HttpStatus.NOT_FOUND),
    LESSON_STATE_INVALID("CAT-011", "Operation is not allowed for the current lesson status", HttpStatus.BAD_REQUEST),
    LESSON_MEDIA_NOT_READY("CAT-012", "Lesson cannot be approved or published until a valid READY video asset is attached", HttpStatus.CONFLICT),
    LESSON_VIDEO_ASSET_INVALID("CAT-013", "Video asset not found, failed, or does not belong to this teacher space", HttpStatus.BAD_REQUEST),
    LESSON_ATTACHMENT_NOT_FOUND("CAT-014", "Lesson attachment not found", HttpStatus.NOT_FOUND),
    LESSON_REORDER_INVALID("CAT-015", "Reorder request must contain exact unique lesson IDs belonging to this section", HttpStatus.BAD_REQUEST),
    REVIEW_NOTE_REQUIRED("CAT-016", "A review note is required when rejecting content", HttpStatus.BAD_REQUEST),

    // Media & Video Provider Abstraction (MED-002, MED-005, MED-006, MED-007, MED-008)
    VIDEO_ASSET_NOT_FOUND("MED-001", "Video asset not found", HttpStatus.NOT_FOUND),
    VIDEO_PROVIDER_UNAVAILABLE("MED-002", "Video service is temporarily unavailable. Please retry later", HttpStatus.SERVICE_UNAVAILABLE),
    VIDEO_PROVIDER_ERROR("MED-003", "Video provider request could not be completed", HttpStatus.BAD_GATEWAY),
    VIDEO_PROVIDER_MISCONFIGURED("MED-004", "Video provider configuration is invalid or incomplete", HttpStatus.INTERNAL_SERVER_ERROR),
    VIDEO_PLAYBACK_NOT_READY("MED-005", "Video is not ready for playback yet", HttpStatus.CONFLICT),
    VIDEO_WEBHOOK_SIGNATURE_INVALID("MED-006", "Invalid video webhook signature", HttpStatus.UNAUTHORIZED),
    LESSON_MAX_VIEWS_EXCEEDED("MED-007", "Maximum allowed views reached for this lesson", HttpStatus.FORBIDDEN),
    ATTACHMENT_LINK_EXPIRED("MED-008", "Attachment download link has expired. Please request a new download link", HttpStatus.FORBIDDEN),
    ATTACHMENT_SIGNATURE_INVALID("MED-009", "Attachment download link signature is invalid or tampered", HttpStatus.FORBIDDEN),
    ATTACHMENT_MIME_SPOOFED("MED-010", "File contents do not match the declared MIME type (magic bytes validation failed)", HttpStatus.BAD_REQUEST),

    // Enrollment & Activation Code Export (ENR-004, ENR-005)
    ACTIVATION_BATCH_EXPORT_EXPIRED("ENR-001", "Activation code export window has expired or codes were already exported", HttpStatus.GONE),
    ENROLLMENT_STATE_INVALID("ENR-002", "Operation is not allowed for the current enrollment status", HttpStatus.BAD_REQUEST),
    ENROLLMENT_TARGET_NOT_STUDENT("ENR-003", "Enrollments can only be granted to STUDENT accounts", HttpStatus.BAD_REQUEST),

    // Assessment & Question Bank (ASM-001..ASM-016)
    QUESTION_NOT_FOUND("ASM-001", "Question not found", HttpStatus.NOT_FOUND),
    QUESTION_STATE_INVALID("ASM-002", "Operation is not allowed for the current question status", HttpStatus.BAD_REQUEST),
    QUESTION_VALIDATION_FAILED("ASM-003", "Question structure or answer configuration is invalid", HttpStatus.BAD_REQUEST),
    ASSESSMENT_NOT_FOUND("ASM-004", "Assessment (homework or exam) not found", HttpStatus.NOT_FOUND),
    ASSESSMENT_STATE_INVALID("ASM-005", "Operation is not allowed for the current assessment status", HttpStatus.BAD_REQUEST),
    ASSESSMENT_CONFIG_INVALID("ASM-006", "Assessment timing, marks, or policy configuration is invalid", HttpStatus.BAD_REQUEST),
    ASSESSMENT_WINDOW_CLOSED("ASM-007", "Assessment window is currently closed or has not opened yet", HttpStatus.FORBIDDEN),
    ATTEMPT_ALREADY_IN_PROGRESS("ASM-008", "An active in-progress attempt already exists for this assessment", HttpStatus.CONFLICT),
    MAX_ATTEMPTS_EXCEEDED("ASM-009", "Maximum allowed attempts reached for this assessment", HttpStatus.FORBIDDEN),
    ATTEMPT_NOT_FOUND("ASM-010", "Exam attempt not found", HttpStatus.NOT_FOUND),
    QUESTION_GROUP_NOT_FOUND("ASM-011", "Question group not found", HttpStatus.NOT_FOUND),
    QUESTION_GROUP_STATE_INVALID("ASM-012", "Operation is not allowed for the current question group status", HttpStatus.BAD_REQUEST),
    QUESTION_BATCH_LIMIT_EXCEEDED("ASM-013", "Question batch size exceeds the allowed maximum limit", HttpStatus.BAD_REQUEST),
    QUESTION_EXTRACTION_LIMIT_EXCEEDED("ASM-014", "Question extraction input exceeds allowed file, size, page, or question limits", HttpStatus.BAD_REQUEST),
    QUESTION_EXTRACTION_UNAVAILABLE("ASM-015", "AI vision extraction provider is unavailable or not configured; use structured text import", HttpStatus.SERVICE_UNAVAILABLE),
    QUESTION_EXTRACTION_INVALID_INPUT("ASM-016", "Question extraction file or text input is invalid or unsupported", HttpStatus.BAD_REQUEST),

    // Grading & Manual Essay Review (GRD-001..GRD-006)
    GRADING_ATTEMPT_NOT_FOUND("GRD-001", "Attempt not found in this teacher space", HttpStatus.NOT_FOUND),
    GRADING_ANSWER_NOT_FOUND("GRD-002", "Essay answer not found for this attempt", HttpStatus.NOT_FOUND),
    GRADING_SCORE_INVALID("GRD-003", "Score must be between 0 and the question's maximum marks", HttpStatus.BAD_REQUEST),
    GRADING_QUESTION_NOT_ESSAY("GRD-004", "Manual essay grading applies exclusively to ESSAY questions", HttpStatus.BAD_REQUEST),
    GRADING_ATTEMPT_NOT_PENDING("GRD-005", "Attempt is not eligible for manual grading (must be PENDING_MANUAL)", HttpStatus.BAD_REQUEST),
    GRADING_ANSWER_ALREADY_GRADED("GRD-006", "Essay answer has already been graded with different values", HttpStatus.CONFLICT),
    GRADING_ADJUSTMENT_REASON_REQUIRED("GRD-007", "Score adjustment requires an explicit reason (minimum 5 characters) (BR-12)", HttpStatus.BAD_REQUEST),

    // Review, Notifications & Audit (REV-001..REV-004, AUD-001..AUD-002)
    NOTIFICATION_NOT_FOUND("REV-004", "Notification not found", HttpStatus.NOT_FOUND),
    AUDIT_LOG_NOT_FOUND("AUD-001", "Audit log record not found", HttpStatus.NOT_FOUND),
    REVIEW_ENTITY_NOT_FOUND("REV-001", "Content entity not found or does not belong to the teacher space", HttpStatus.NOT_FOUND),
    UNSUPPORTED_REVIEW_ENTITY_TYPE("REV-002", "Unsupported content review entity type", HttpStatus.BAD_REQUEST),

    // Admin & Support Operations (ADM-001..ADM-010)
    TEACHER_SPACE_DELETION_FORBIDDEN("ADM-001", "Permanent deletion of teacher spaces is forbidden; use suspension instead", HttpStatus.BAD_REQUEST),
    SETTING_NOT_FOUND("ADM-002", "Platform setting not found", HttpStatus.NOT_FOUND),
    LOOKUP_NOT_FOUND("ADM-002", "Lookup entity not found", HttpStatus.NOT_FOUND),
    LOOKUP_CODE_ALREADY_EXISTS("ADM-002", "Lookup code already exists for this category", HttpStatus.CONFLICT),
    QUOTA_INVALID_VALUE("ADM-003", "Quota values cannot be lower than current consumption or negative", HttpStatus.BAD_REQUEST),
    STUDENT_NOT_LOCKED("ADM-004", "Student account is not currently locked", HttpStatus.BAD_REQUEST),
    LAST_SUPER_ADMIN_PROTECTED("ADM-005", "Cannot suspend, deactivate, or demote the last active SUPER_ADMIN account", HttpStatus.CONFLICT),
    LOOKUP_IN_USE("ADM-006", "Cannot delete a lookup value currently referenced by active platform data; deactivate it instead", HttpStatus.CONFLICT),
    COURSE_ADMIN_SUSPENDED("ADM-007", "Course is under administrative emergency suspension and cannot be published until restored by Super Admin", HttpStatus.FORBIDDEN),
    BROADCAST_NOT_FOUND("ADM-008", "Broadcast campaign not found", HttpStatus.NOT_FOUND),
    BROADCAST_STATE_INVALID("ADM-009", "Operation is not allowed for the current broadcast status", HttpStatus.BAD_REQUEST),
    ADMIN_REASON_REQUIRED("ADM-010", "An explicit administrative reason (minimum 5 characters) is required for this sensitive action", HttpStatus.BAD_REQUEST);

    private final String code;
    private final String defaultMessage;
    private final HttpStatus httpStatus;

    ErrorCode(String code, String defaultMessage, HttpStatus httpStatus) {
        this.code = code;
        this.defaultMessage = defaultMessage;
        this.httpStatus = httpStatus;
    }
}
