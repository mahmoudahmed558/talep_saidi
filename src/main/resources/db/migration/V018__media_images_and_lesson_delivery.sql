-- =====================================================================
-- V018: منظومة الصور والأغلفة وأنماط تقديم الدروس وحالات الفيديو (Wave 04)
-- Issues: ISS-05B, ISS-08, ISS-11.3, ISS-11.7
-- =====================================================================

-- 1. الصورة الشخصية الموحدة للمستخدمين المسموح لهم (STUDENT, TEACHER, MODERATOR, SUPPORT)
ALTER TABLE users
    ADD COLUMN IF NOT EXISTS avatar_key VARCHAR(300);

-- 2. صورة مصغرة للدرس + نمط التقديم (VIDEO / READING / MIXED) + المحتوى النصي المعتمد لدروس القراءة
ALTER TABLE lessons
    ADD COLUMN IF NOT EXISTS thumbnail_key VARCHAR(300),
    ADD COLUMN IF NOT EXISTS delivery_type VARCHAR(20) NOT NULL DEFAULT 'VIDEO',
    ADD COLUMN IF NOT EXISTS content_text  TEXT;

ALTER TABLE lessons
    DROP CONSTRAINT IF EXISTS ck_lesson_delivery_type;

ALTER TABLE lessons
    ADD CONSTRAINT ck_lesson_delivery_type
        CHECK (delivery_type IN ('VIDEO', 'READING', 'MIXED'));

-- تحديث قيد نشر الدرس ليسمح بنشر دروس القراءة بدون video_asset_id مع اشتراط المراجعة والاعتماد دائماً
-- (كان القيد ck_lesson_published في V011 يفحص reviewed_by/approved_by/published_by فقط — نحافظ عليه تماماً)

-- 3. توسيع بيانات وحالات أصول الفيديو لدعم الإلغاء الصريح (CANCELED) والأرشفة وحفظ الحجم والكودك الفعليين
ALTER TABLE video_assets
    ADD COLUMN IF NOT EXISTS codec      VARCHAR(40),
    ADD COLUMN IF NOT EXISTS size_bytes BIGINT;

ALTER TABLE video_assets
    DROP CONSTRAINT IF EXISTS ck_video_status;

ALTER TABLE video_assets
    ADD CONSTRAINT ck_video_status
        CHECK (status IN ('UPLOADING', 'PROCESSING', 'READY', 'FAILED', 'CANCELED', 'ARCHIVED'));
