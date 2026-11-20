package com.elsaidi.TalebSaidi.common.security;

import com.elsaidi.TalebSaidi.common.exception.BusinessException;
import com.elsaidi.TalebSaidi.common.exception.ErrorCode;
import lombok.Getter;

/**
 * Canonical catalog of the 7 granular permissions assignable to a teaching assistant ({@code MODERATOR})
 * within their bound teacher space (TEN-003, final.pdf §9.3 pp. 62-63).
 *
 * <p><strong>Architectural invariant (BR-02):</strong> Publish, approve, release-results, code-generation,
 * and hard-delete permissions intentionally DO NOT EXIST in this catalog; those operations belong
 * exclusively to the {@code TEACHER} owner.</p>
 */
@Getter
public enum StaffPermission {

    CONTENT_WRITE(
            "إدارة مسودات المحتوى",
            "إنشاء وتعديل مسودات الكورسات والأقسام والدروس وترتيبها (دون النشر المباشر).",
            "CONTENT"
    ),
    VIDEO_UPLOAD(
            "رفع الفيديوهات والملفات",
            "طلب تذكرة رفع فيديو، وإرفاق الفيديوهات والملفات بالدروس.",
            "CONTENT"
    ),
    QUESTION_WRITE(
            "إدارة بنك الأسئلة",
            "إضافة وتعديل أسئلة بنك الأسئلة الخاصة بالأستاذ.",
            "ASSESSMENT"
    ),
    EXAM_DRAFT(
            "إعداد مسودات الواجبات والامتحانات",
            "تجميع مسودات الواجبات والامتحانات وضبط إعداداتها (يظل النشر للأستاذ فقط).",
            "ASSESSMENT"
    ),
    ESSAY_GRADE(
            "تصحيح الأسئلة المقالية",
            "الوصول لقائمة التصحيح اليدوي وتصحيح إجابات الأسئلة المقالية.",
            "GRADING"
    ),
    STUDENTS_VIEW(
            "عرض قائمة الطلاب",
            "عرض قائمة طلاب الأستاذ المشتركين في كورساته (بيانات أساسية فقط).",
            "STUDENTS"
    ),
    REPORTS_VIEW(
            "عرض تقارير الأداء",
            "عرض تقارير أداء الطلاب وإحصائيات الكورسات والامتحانات.",
            "REPORTS"
    );

    private final String arabicTitle;
    private final String description;
    private final String category;

    StaffPermission(String arabicTitle, String description, String category) {
        this.arabicTitle = arabicTitle;
        this.description = description;
        this.category = category;
    }

    /**
     * Strictly resolves a permission key. Fail-closed on blank, unknown, or disallowed keys (e.g. PUBLISH).
     */
    public static StaffPermission fromKey(String rawKey) {
        if (rawKey == null || rawKey.isBlank()) {
            throw new BusinessException(ErrorCode.INVALID_PERMISSION_KEY, "Permission key must not be blank");
        }
        try {
            return StaffPermission.valueOf(rawKey.trim().toUpperCase());
        } catch (IllegalArgumentException ex) {
            throw new BusinessException(ErrorCode.INVALID_PERMISSION_KEY, "Unsupported permission key: " + rawKey);
        }
    }
}
