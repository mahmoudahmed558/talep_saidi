-- =====================================================================
-- V013: إدارة اشتراكات الطلاب والسحب النهائي وبيانات السبب (ENR-005)
-- المرجع: ENR-005 (ص 20، ص 61-68) — بحث/إيقاف/منح/سحب اشتراك مع سبب إلزامي
-- =====================================================================

-- 1. توسيع حالات الاشتراك لتشمل REVOKED (السحب النهائي الذي يمنع الوصول ولا يُعاد تفعيله تلقائياً)
ALTER TABLE enrollments
    DROP CONSTRAINT IF EXISTS ck_enrollment_status;

ALTER TABLE enrollments
    ADD CONSTRAINT ck_enrollment_status
        CHECK (status IN ('ACTIVE', 'SUSPENDED', 'EXPIRED', 'REVOKED'));

-- 2. إضافة أعمدة التتبع الإداري للسبب ومنفّذ التغيير وتوقيته على جدول الاشتراكات
ALTER TABLE enrollments
    ADD COLUMN IF NOT EXISTS status_reason VARCHAR(500),
    ADD COLUMN IF NOT EXISTS status_changed_by UUID REFERENCES users (id),
    ADD COLUMN IF NOT EXISTS status_changed_at TIMESTAMPTZ;

-- 3. فهرس مركب لتسريع البحث والتصفية ضمن مساحة المدرس حسب الكورس والحالة
CREATE INDEX IF NOT EXISTS ix_enrollments_course_status_created
    ON enrollments (course_id, status, created_at DESC);
