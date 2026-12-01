-- =====================================================================
-- V021: مركز قيادة السوبر أدمن — التعليق الطارئ للمقررات والإذاعة العامة واللافتات
-- Repair Wave 07 (ISS-01): Super Admin Command Center
-- =====================================================================

-- 1. فصل التعليق الطارئ الإداري للمقرر عن الأرشفة (بدون حذف أو تغيير ملكية أو مساس بالاشتراكات)
ALTER TABLE courses
    ADD COLUMN IF NOT EXISTS admin_suspended_at TIMESTAMPTZ,
    ADD COLUMN IF NOT EXISTS admin_suspended_by UUID REFERENCES users (id),
    ADD COLUMN IF NOT EXISTS admin_suspend_reason TEXT;

CREATE INDEX IF NOT EXISTS ix_courses_admin_suspended
    ON courses (admin_suspended_at)
    WHERE admin_suspended_at IS NOT NULL;

-- 2. حملات الإذاعة العامة ولافتات النظام (Broadcast & System Banner) مع Idempotency-Key
CREATE TABLE IF NOT EXISTS admin_broadcasts (
    id                      UUID            PRIMARY KEY DEFAULT uuidv7(),
    idempotency_key         VARCHAR(120)    NOT NULL,
    title                   VARCHAR(200)    NOT NULL,
    body                    TEXT            NOT NULL,
    audience_type           VARCHAR(30)     NOT NULL
        CONSTRAINT ck_broadcast_audience CHECK (audience_type IN (
            'ALL_USERS',
            'ALL_STUDENTS',
            'STUDENTS_BY_GRADE',
            'ALL_TEACHERS',
            'ALL_MODERATORS',
            'TEACHER_SPACE_STUDENTS'
        )),
    target_grade            VARCHAR(20),
    target_teacher_id       UUID            REFERENCES teacher_profiles (user_id),
    show_as_banner          BOOLEAN         NOT NULL DEFAULT false,
    banner_severity         VARCHAR(20)     NOT NULL DEFAULT 'INFO'
        CONSTRAINT ck_broadcast_severity CHECK (banner_severity IN ('INFO', 'WARNING', 'CRITICAL')),
    status                  VARCHAR(20)     NOT NULL DEFAULT 'QUEUED'
        CONSTRAINT ck_broadcast_status CHECK (status IN (
            'SCHEDULED',
            'QUEUED',
            'PROCESSING',
            'COMPLETED',
            'PARTIAL_FAILURE',
            'CANCELLED',
            'EXPIRED'
        )),
    scheduled_at            TIMESTAMPTZ,
    expires_at              TIMESTAMPTZ,
    estimated_recipients    INT             NOT NULL DEFAULT 0,
    delivered_count         INT             NOT NULL DEFAULT 0,
    failed_count            INT             NOT NULL DEFAULT 0,
    retry_count             INT             NOT NULL DEFAULT 0,
    last_error              TEXT,
    reason                  TEXT            NOT NULL,
    created_by              UUID            NOT NULL REFERENCES users (id),
    created_at              TIMESTAMPTZ     NOT NULL DEFAULT now(),
    updated_at              TIMESTAMPTZ     NOT NULL DEFAULT now(),
    completed_at            TIMESTAMPTZ,
    cancelled_by            UUID            REFERENCES users (id),
    cancelled_at            TIMESTAMPTZ,
    version                 BIGINT          NOT NULL DEFAULT 0,
    CONSTRAINT ux_admin_broadcast_idempotency UNIQUE (idempotency_key)
);

CREATE INDEX IF NOT EXISTS ix_admin_broadcasts_status_sched
    ON admin_broadcasts (status, scheduled_at);

CREATE INDEX IF NOT EXISTS ix_admin_broadcasts_active_banners
    ON admin_broadcasts (show_as_banner, status, expires_at)
    WHERE show_as_banner = true;

-- 3. سجل التسليم الدقيق مرة واحدة لكل مستخدم لكل حملة إذاعة (Exact-Once Delivery on Retries)
CREATE TABLE IF NOT EXISTS admin_broadcast_deliveries (
    broadcast_id            UUID            NOT NULL REFERENCES admin_broadcasts (id) ON DELETE CASCADE,
    user_id                 UUID            NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    delivered_at            TIMESTAMPTZ     NOT NULL DEFAULT now(),
    PRIMARY KEY (broadcast_id, user_id)
);
