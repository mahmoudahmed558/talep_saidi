package com.elsaidi.TalebSaidi.common.security;

import lombok.Getter;

import java.util.Collections;
import java.util.EnumSet;
import java.util.Set;

/**
 * Optional ready-made permission bundles for quick assistant onboarding in the UI (TEN-003, final.pdf §9.3 p. 63).
 * Individual permissions remain freely customizable after applying any bundle.
 */
@Getter
public enum PermissionBundle {

    CONTENT(
            "مساعد محتوى",
            "إعداد وتعديل مسودات الكورسات والدروس ورفع الفيديوهات والملفات.",
            EnumSet.of(StaffPermission.CONTENT_WRITE, StaffPermission.VIDEO_UPLOAD)
    ),
    EXAM(
            "مساعد امتحانات",
            "بناء بنك الأسئلة وتجميع مسودات الواجبات والامتحانات.",
            EnumSet.of(StaffPermission.QUESTION_WRITE, StaffPermission.EXAM_DRAFT)
    ),
    GRADING(
            "مساعد تصحيح",
            "تصحيح الأسئلة المقالية ومتابعة قائمة طلاب الأستاذ.",
            EnumSet.of(StaffPermission.ESSAY_GRADE, StaffPermission.STUDENTS_VIEW)
    ),
    FULL(
            "مساعد شامل",
            "كافة صلاحيات المساعد التفصيلية السبعة (دون صلاحية النشر المباشر أو حذف المحتوى المنشور).",
            EnumSet.allOf(StaffPermission.class)
    );

    private final String arabicTitle;
    private final String description;
    private final Set<StaffPermission> permissions;

    PermissionBundle(String arabicTitle, String description, EnumSet<StaffPermission> permissions) {
        this.arabicTitle = arabicTitle;
        this.description = description;
        this.permissions = Collections.unmodifiableSet(permissions);
    }
}
