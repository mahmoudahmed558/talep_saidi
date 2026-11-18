-- =====================================================================
-- V001: الهوية والمستخدمون ومساحة الأستاذ (identity + teacherspace)
-- المرجع: final.pdf (ص 134–136) + DATA_DICTIONARY.md (DB-001) + DB-002
-- المحرك: PostgreSQL 18 (يستخدم uuidv7() المرتب زمنياً لتحسين أداء فهارس B-Tree)
-- ملاحظة: نستخدم VARCHAR + CHECK بدل PostgreSQL ENUM لمرونة التعديل والتوافق مع JPA
-- =====================================================================

-- 1. جدول المستخدمين الموحد لكل الأدوار (identity)
CREATE TABLE users (
    id                  UUID            PRIMARY KEY DEFAULT uuidv7(),
    phone               VARCHAR(20)     NOT NULL,
    email               VARCHAR(254),
    password_hash       VARCHAR(100)    NOT NULL,
    full_name           VARCHAR(120)    NOT NULL,
    role                VARCHAR(20)     NOT NULL
        CONSTRAINT ck_users_role CHECK (role IN ('SUPER_ADMIN','SUPPORT','TEACHER','MODERATOR','STUDENT','PARENT')),
    status              VARCHAR(20)     NOT NULL DEFAULT 'PENDING'
        CONSTRAINT ck_users_status CHECK (status IN ('PENDING','ACTIVE','SUSPENDED','DELETED')),
    phone_verified_at   TIMESTAMPTZ,
    failed_login_count  INT             NOT NULL DEFAULT 0
        CONSTRAINT ck_users_failed_login_non_negative CHECK (failed_login_count >= 0),
    locked_until        TIMESTAMPTZ,
    active_session_id   UUID,                           -- الجلسة النشطة الوحيدة (نسخة احتياطية عن Redis — D-013)
    created_at          TIMESTAMPTZ     NOT NULL DEFAULT now(),
    updated_at          TIMESTAMPTZ     NOT NULL DEFAULT now(),
    version             BIGINT          NOT NULL DEFAULT 0
);

CREATE UNIQUE INDEX ux_users_phone       ON users (phone);
CREATE UNIQUE INDEX ux_users_email       ON users (lower(email)) WHERE email IS NOT NULL;
CREATE INDEX        ix_users_role_status ON users (role, status);


-- 2. ملف الطالب الدراسي والجغرافي 1:1 (identity)
-- ON DELETE CASCADE لدعم الحذف الفوري لبيانات الطالب الشخصية عند طلبه (D-012)
CREATE TABLE student_profiles (
    user_id         UUID            PRIMARY KEY REFERENCES users (id) ON DELETE CASCADE,
    grade_level     VARCHAR(20)     NOT NULL
        CONSTRAINT ck_student_grade_level CHECK (grade_level IN ('SEC_1','SEC_2','SEC_3')),
    governorate     VARCHAR(40)     NOT NULL,
    parent_phone    VARCHAR(20)
);


-- 3. ملف الأستاذ — جذر المساحة المعزولة Tenant Root (teacherspace)
-- بدون ON DELETE CASCADE (الافتراضي RESTRICT) لمنع الحذف العرضي لمساحة أستاذ (BR-13)
CREATE TABLE teacher_profiles (
    user_id         UUID            PRIMARY KEY REFERENCES users (id),
    display_name    VARCHAR(120)    NOT NULL,
    slug            VARCHAR(80)     NOT NULL,
    subject         VARCHAR(60)     NOT NULL,
    bio             TEXT,
    status          VARCHAR(20)     NOT NULL DEFAULT 'ACTIVE'
        CONSTRAINT ck_teacher_status CHECK (status IN ('ACTIVE','SUSPENDED')),
    max_students    INT             NOT NULL DEFAULT 20000
        CONSTRAINT ck_teacher_max_students CHECK (max_students > 0),
    max_staff       INT             NOT NULL DEFAULT 10
        CONSTRAINT ck_teacher_max_staff CHECK (max_staff >= 0),
    created_at      TIMESTAMPTZ     NOT NULL DEFAULT now()
);

CREATE UNIQUE INDEX ux_teacher_slug ON teacher_profiles (slug);


-- 4. ربط المساعدين بالأساتذة (teacherspace)
-- المساعد مرتبط بأستاذ واحد فقط حصراً (BR-03) -> UNIQUE على staff_user_id
CREATE TABLE teacher_staff (
    id              UUID            PRIMARY KEY DEFAULT uuidv7(),
    teacher_id      UUID            NOT NULL REFERENCES teacher_profiles (user_id),
    staff_user_id   UUID            NOT NULL CONSTRAINT ux_teacher_staff_user UNIQUE REFERENCES users (id),
    status          VARCHAR(20)     NOT NULL DEFAULT 'ACTIVE'
        CONSTRAINT ck_teacher_staff_status CHECK (status IN ('ACTIVE','SUSPENDED')),
    created_at      TIMESTAMPTZ     NOT NULL DEFAULT now()
);

CREATE INDEX ix_staff_teacher ON teacher_staff (teacher_id);


-- 5. الصلاحيات الدقيقة للمساعدين كصفوف مرنة (teacherspace)
-- ON DELETE CASCADE لحذف الصلاحيات تلقائياً عند إزالة سجل المساعد
CREATE TABLE staff_permissions (
    staff_id        UUID            NOT NULL REFERENCES teacher_staff (id) ON DELETE CASCADE,
    permission      VARCHAR(50)     NOT NULL,
    PRIMARY KEY (staff_id, permission)
);


-- 6. بصمات أجهزة المستخدم المجزأة بلا بيانات شخصية (identity)
CREATE TABLE devices (
    id                  UUID            PRIMARY KEY DEFAULT uuidv7(),
    user_id             UUID            NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    fingerprint_hash    CHAR(64)        NOT NULL,
    label               VARCHAR(100),
    status              VARCHAR(20)     NOT NULL DEFAULT 'ACTIVE'
        CONSTRAINT ck_devices_status CHECK (status IN ('ACTIVE','REVOKED')),
    first_seen_at       TIMESTAMPTZ     NOT NULL DEFAULT now(),
    last_seen_at        TIMESTAMPTZ     NOT NULL DEFAULT now(),
    CONSTRAINT ux_devices_user_fingerprint UNIQUE (user_id, fingerprint_hash)
);


-- 7. توكنات التجديد مع التدوير واكتشاف السرقة عبر family_id (identity)
CREATE TABLE refresh_tokens (
    id              UUID            PRIMARY KEY DEFAULT uuidv7(),
    user_id         UUID            NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    family_id       UUID            NOT NULL,               -- كل سلسلة تجديد لها family
    device_id       UUID            REFERENCES devices (id) ON DELETE CASCADE,
    token_hash      CHAR(64)        NOT NULL CONSTRAINT ux_refresh_token_hash UNIQUE,
    expires_at      TIMESTAMPTZ     NOT NULL,
    used_at         TIMESTAMPTZ,
    revoked_at      TIMESTAMPTZ,
    created_at      TIMESTAMPTZ     NOT NULL DEFAULT now()
);

CREATE INDEX ix_refresh_user   ON refresh_tokens (user_id);
CREATE INDEX ix_refresh_family ON refresh_tokens (family_id);
CREATE INDEX ix_refresh_expiry ON refresh_tokens (expires_at);


-- 8. تحديات رموز التحقق لمرة واحدة OTP (identity)
CREATE TABLE otp_challenges (
    id              UUID            PRIMARY KEY DEFAULT uuidv7(),
    phone           VARCHAR(20)     NOT NULL,
    purpose         VARCHAR(20)     NOT NULL
        CONSTRAINT ck_otp_purpose CHECK (purpose IN ('REGISTER','RESET_PASSWORD')),
    code_hash       CHAR(64)        NOT NULL,
    attempts        INT             NOT NULL DEFAULT 0
        CONSTRAINT ck_otp_attempts_non_negative CHECK (attempts >= 0),
    expires_at      TIMESTAMPTZ     NOT NULL,
    consumed_at     TIMESTAMPTZ,
    created_at      TIMESTAMPTZ     NOT NULL DEFAULT now()
);

CREATE INDEX ix_otp_phone_created ON otp_challenges (phone, created_at DESC);
