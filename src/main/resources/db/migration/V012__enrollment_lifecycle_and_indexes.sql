-- =====================================================================
-- V012: تحسينات جدول الاشتراكات والفهارس المركبة (ENR-001 + CAT-007)
-- =====================================================================

-- 1. إضافة updated_at و version لدعم القفل التفاؤلي والتوافق مع BaseEntity
ALTER TABLE enrollments
    ADD COLUMN IF NOT EXISTS updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    ADD COLUMN IF NOT EXISTS version BIGINT NOT NULL DEFAULT 0;

-- 2. فهرس مركب للاستعلام عن الاشتراكات النشطة للطالب
CREATE INDEX IF NOT EXISTS ix_enrollments_student_active
    ON enrollments (student_id, status, starts_at, expires_at);

-- 3. فهرس لعرض طلاب الكورس للأستاذ مرتبين حسب تاريخ الاشتراك
CREATE INDEX IF NOT EXISTS ix_enrollments_course_created
    ON enrollments (course_id, created_at DESC);
