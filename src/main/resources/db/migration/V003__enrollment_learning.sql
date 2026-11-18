-- =====================================================================
-- V003: الاشتراكات وأكواد التفعيل وتقدّم الطالب (enrollment + learning)
-- المرجع: final.pdf (ص 46، ص 138–139) + DATA_DICTIONARY.md (DB-001) + DB-002
-- المحرك: PostgreSQL 18 (DEFAULT uuidv7() + BIGINT GENERATED ALWAYS AS IDENTITY)
-- =====================================================================

-- 1. جدول اشتراكات الطلاب في الكورسات (enrollment)
-- الطالب يملك حساباً موحداً ويمكنه الاشتراك في كورسات أكثر من أستاذ مع عزل كل كورس (PRD-002)
-- الحذف منطقي عبر تحويل الحالة إلى SUSPENDED أو EXPIRED (BR-13)
CREATE TABLE enrollments (
    id              UUID            PRIMARY KEY DEFAULT uuidv7(),
    student_id      UUID            NOT NULL REFERENCES users (id),
    course_id       UUID            NOT NULL REFERENCES courses (id),
    source          VARCHAR(20)     NOT NULL
        CONSTRAINT ck_enrollment_source CHECK (source IN ('CODE','MANUAL','PAYMENT')),
    status          VARCHAR(20)     NOT NULL DEFAULT 'ACTIVE'
        CONSTRAINT ck_enrollment_status CHECK (status IN ('ACTIVE','SUSPENDED','EXPIRED')),
    starts_at       TIMESTAMPTZ     NOT NULL DEFAULT now(),
    expires_at      TIMESTAMPTZ,                                    -- NULL = بدون انتهاء
    created_at      TIMESTAMPTZ     NOT NULL DEFAULT now(),
    -- يمنع تكرار اشتراك نفس الطالب في نفس الكورس حتى مع الطلبات المتزامنة
    CONSTRAINT ux_enrollment UNIQUE (student_id, course_id)
);

CREATE INDEX ix_enroll_course ON enrollments (course_id, status);


-- 2. دفعات توليد أكواد التفعيل المرتبطة بأستاذ وكورس محدد (enrollment)
CREATE TABLE activation_code_batches (
    id              UUID            PRIMARY KEY DEFAULT uuidv7(),
    teacher_id      UUID            NOT NULL REFERENCES teacher_profiles (user_id),
    course_id       UUID            NOT NULL REFERENCES courses (id),
    quantity        INT             NOT NULL
        CONSTRAINT ck_batch_quantity CHECK (quantity BETWEEN 1 AND 10000),
    expires_at      TIMESTAMPTZ,
    note            VARCHAR(200),
    created_by      UUID            NOT NULL REFERENCES users (id),
    created_at      TIMESTAMPTZ     NOT NULL DEFAULT now()
);

CREATE INDEX ix_batches_teacher ON activation_code_batches (teacher_id, created_at DESC);


-- 3. أكواد التفعيل الفردية — نخزن بصمة HMAC-SHA256 فقط وليس الكود الخام (enrollment)
-- BIGINT IDENTITY لتقليل حجم المفتاح الأساسي والفهارس إلى النصف في الجداول عالية الحجم (DB-002)
CREATE TABLE activation_codes (
    id              BIGINT          GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    batch_id        UUID            NOT NULL REFERENCES activation_code_batches (id),
    code_hash       CHAR(64)        NOT NULL CONSTRAINT ux_activation_code_hash UNIQUE,
    status          VARCHAR(10)     NOT NULL DEFAULT 'NEW'
        CONSTRAINT ck_activation_code_status CHECK (status IN ('NEW','USED','REVOKED')),
    used_by         UUID            REFERENCES users (id),
    used_at         TIMESTAMPTZ,
    -- BR-05: الكود المستخدم يجب أن يرتبط دائماً بمستخدِم، وغير المستخدم لا يحمل used_by
    CONSTRAINT ck_code_used CHECK ((status = 'USED') = (used_by IS NOT NULL))
);

CREATE INDEX ix_codes_batch ON activation_codes (batch_id, status);


-- 4. تقدّم الطالب في مشاهدة الدروس واستئناف التشغيل وشرط الـ 60% (learning)
-- ON DELETE CASCADE على student_id لدعم المسح الفوري عند طلب الطالب حذف حسابه (D-012)
CREATE TABLE lesson_progress (
    student_id          UUID            NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    lesson_id           UUID            NOT NULL REFERENCES lessons (id),
    last_position_sec   INT             NOT NULL DEFAULT 0
        CONSTRAINT ck_progress_last_pos CHECK (last_position_sec >= 0),
    watched_sec         INT             NOT NULL DEFAULT 0
        CONSTRAINT ck_progress_watched CHECK (watched_sec >= 0),
    views_used          INT             NOT NULL DEFAULT 0
        CONSTRAINT ck_progress_views CHECK (views_used >= 0),
    completed_at        TIMESTAMPTZ,
    updated_at          TIMESTAMPTZ     NOT NULL DEFAULT now(),
    PRIMARY KEY (student_id, lesson_id)
);

CREATE INDEX ix_progress_lesson ON lesson_progress (lesson_id);
