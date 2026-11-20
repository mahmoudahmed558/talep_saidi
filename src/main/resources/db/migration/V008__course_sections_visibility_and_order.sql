-- =====================================================================
-- V008: إضافة حالة الإخفاء ومنع تكرار الترتيب في أقسام الكورس (CAT-002)
-- =====================================================================

ALTER TABLE course_sections
    ADD COLUMN hidden BOOLEAN NOT NULL DEFAULT FALSE;

-- قيد تفرد مؤجل حتى نهاية المعاملة لمنع تكرار sort_order مع السماح بإعادة الترتيب الذرية
ALTER TABLE course_sections
    ADD CONSTRAINT ux_section_course_order UNIQUE (course_id, sort_order) DEFERRABLE INITIALLY DEFERRED;
