package com.elsaidi.TalebSaidi.common.security;

import lombok.Getter;

import java.util.Set;

/**
 * Explicitly bounded operational permission set for {@code SUPPORT} personnel (TEN-007, final.pdf pp. 20, 61).
 *
 * <p><strong>Privilege boundary:</strong> Support personnel can triage student onboarding/device issues
 * with a mandatory logged reason and masked PII, and NEVER hold super-admin privileges, teacher content
 * access, credential visibility, or tenant mutation capabilities.</p>
 */
@Getter
public enum SupportPermission {

    STUDENT_SEARCH("البحث المحدود عن حسابات الطلاب فقط"),
    DEVICE_AND_SESSION_RESET("إعادة ضبط أجهزة وجلسات الطالب"),
    OTP_RESEND("إعادة إرسال رمز التحقق وفق سياسة التهدئة");

    public static final Set<String> FORBIDDEN_AREAS = Set.of(
            "SUPER_ADMIN_OPERATIONS",
            "TEACHER_SPACE_MANAGEMENT",
            "COURSE_AND_EXAM_CONTENT",
            "PASSWORD_OR_TOKEN_VIEW",
            "ACTIVATION_CODE_GENERATION",
            "SYSTEM_AUDIT_LOG_READ"
    );

    private final String arabicDescription;

    SupportPermission(String arabicDescription) {
        this.arabicDescription = arabicDescription;
    }
}
