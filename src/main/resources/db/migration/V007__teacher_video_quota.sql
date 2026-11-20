-- =====================================================================
-- V007: إضافة حدود مساحة الفيديو لمساحة الأستاذ (TEN-006, A-01)
-- =====================================================================

ALTER TABLE teacher_profiles
    ADD COLUMN max_video_assets INT NOT NULL DEFAULT 500
        CONSTRAINT ck_teacher_max_video_assets CHECK (max_video_assets >= 0),
    ADD COLUMN max_video_minutes INT NOT NULL DEFAULT 6000
        CONSTRAINT ck_teacher_max_video_minutes CHECK (max_video_minutes >= 0);
