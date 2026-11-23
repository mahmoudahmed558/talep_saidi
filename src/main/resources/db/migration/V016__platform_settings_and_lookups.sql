-- =====================================================================
-- V016: إدارة الإعدادات العامة والجداول المرجعية (ADM-002)
-- المرجع: المواصفة (ص 20) + D-007 (أولوية محافظات الصعيد) + D-012/DB-001 (سياسات الاحتفاظ)
-- المحرك: PostgreSQL 18 (BIGINT GENERATED ALWAYS AS IDENTITY + JSONB)
-- =====================================================================

-- 1. جدول الجداول المرجعية المركزية للمنصة (صفوف، مواد، محافظات)
CREATE TABLE platform_lookups (
    id              BIGINT          GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    category        VARCHAR(30)     NOT NULL
        CONSTRAINT ck_platform_lookup_category CHECK (category IN ('GRADE_LEVEL', 'SUBJECT', 'GOVERNORATE', 'OTHER')),
    code            VARCHAR(60)     NOT NULL,
    name_ar         VARCHAR(120)    NOT NULL,
    name_en         VARCHAR(120),
    sort_order      INT             NOT NULL DEFAULT 0,
    is_active       BOOLEAN         NOT NULL DEFAULT true,
    metadata        JSONB           NOT NULL DEFAULT '{}'::jsonb,
    created_at      TIMESTAMPTZ     NOT NULL DEFAULT now(),
    updated_at      TIMESTAMPTZ     NOT NULL DEFAULT now(),
    CONSTRAINT ux_platform_lookup_category_code UNIQUE (category, code)
);

CREATE INDEX ix_platform_lookup_cat_active ON platform_lookups (category, is_active, sort_order);

-- 2. جدول إعدادات وسياسات المنصة المركزية (Platform Settings / Retention Policies)
CREATE TABLE platform_settings (
    key             VARCHAR(64)     PRIMARY KEY,
    value           TEXT            NOT NULL,
    value_type      VARCHAR(20)     NOT NULL DEFAULT 'STRING'
        CONSTRAINT ck_platform_setting_value_type CHECK (value_type IN ('STRING', 'INTEGER', 'BOOLEAN', 'JSON')),
    category        VARCHAR(30)     NOT NULL DEFAULT 'GENERAL'
        CONSTRAINT ck_platform_setting_category CHECK (category IN ('RETENTION', 'GENERAL', 'SECURITY', 'SYSTEM')),
    description     TEXT,
    is_public       BOOLEAN         NOT NULL DEFAULT false,
    version         BIGINT          NOT NULL DEFAULT 0,
    updated_by      UUID            REFERENCES users (id),
    updated_at      TIMESTAMPTZ     NOT NULL DEFAULT now()
);

CREATE INDEX ix_platform_settings_category ON platform_settings (category);
CREATE INDEX ix_platform_settings_public   ON platform_settings (is_public);

-- 3. بذر البيانات المرجعية الأساسية: الصفوف الدراسية (Grade Levels)
INSERT INTO platform_lookups (category, code, name_ar, name_en, sort_order, is_active, metadata) VALUES
    ('GRADE_LEVEL', 'SEC_1', 'الصف الأول الثانوي', 'First Secondary', 10, true, '{"stage": "SECONDARY"}'::jsonb),
    ('GRADE_LEVEL', 'SEC_2', 'الصف الثاني الثانوي', 'Second Secondary', 20, true, '{"stage": "SECONDARY"}'::jsonb),
    ('GRADE_LEVEL', 'SEC_3', 'الصف الثالث الثانوي', 'Third Secondary', 30, true, '{"stage": "SECONDARY"}'::jsonb);

-- 4. بذر البيانات المرجعية الأساسية: المواد الدراسية (Subjects)
INSERT INTO platform_lookups (category, code, name_ar, name_en, sort_order, is_active, metadata) VALUES
    ('SUBJECT', 'PHYSICS', 'الفيزياء', 'Physics', 10, true, '{}'::jsonb),
    ('SUBJECT', 'CHEMISTRY', 'الكيمياء', 'Chemistry', 20, true, '{}'::jsonb),
    ('SUBJECT', 'BIOLOGY', 'الأحياء', 'Biology', 30, true, '{}'::jsonb),
    ('SUBJECT', 'ARABIC', 'اللغة العربية', 'Arabic', 40, true, '{}'::jsonb),
    ('SUBJECT', 'MATHEMATICS', 'الرياضيات', 'Mathematics', 50, true, '{}'::jsonb),
    ('SUBJECT', 'ENGLISH', 'اللغة الإنجليزية', 'English', 60, true, '{}'::jsonb),
    ('SUBJECT', 'FRENCH', 'اللغة الفرنسية', 'French', 70, true, '{}'::jsonb),
    ('SUBJECT', 'GEOLOGY', 'الجيولوجيا وعلوم البيئة', 'Geology', 80, true, '{}'::jsonb),
    ('SUBJECT', 'HISTORY', 'التاريخ', 'History', 90, true, '{}'::jsonb),
    ('SUBJECT', 'GEOGRAPHY', 'الجغرافيا', 'Geography', 100, true, '{}'::jsonb),
    ('SUBJECT', 'PHILOSOPHY', 'الفلسفة والمنطق', 'Philosophy', 110, true, '{}'::jsonb);

-- 5. بذر البيانات المرجعية الأساسية: المحافظات المصرية مع أولوية فرز محافظات الصعيد (D-007)
INSERT INTO platform_lookups (category, code, name_ar, name_en, sort_order, is_active, metadata) VALUES
    -- محافظات صعيد مصر (أولوية فرز أولية)
    ('GOVERNORATE', 'ASYUT', 'أسيوط', 'Asyut', 10, true, '{"isUpperEgypt": true}'::jsonb),
    ('GOVERNORATE', 'SOHAG', 'سوهاج', 'Sohag', 20, true, '{"isUpperEgypt": true}'::jsonb),
    ('GOVERNORATE', 'QENA', 'قنا', 'Qena', 30, true, '{"isUpperEgypt": true}'::jsonb),
    ('GOVERNORATE', 'LUXOR', 'الأقصر', 'Luxor', 40, true, '{"isUpperEgypt": true}'::jsonb),
    ('GOVERNORATE', 'ASWAN', 'أسوان', 'Aswan', 50, true, '{"isUpperEgypt": true}'::jsonb),
    ('GOVERNORATE', 'MINYA', 'المنيا', 'Minya', 60, true, '{"isUpperEgypt": true}'::jsonb),
    ('GOVERNORATE', 'BENI_SUEF', 'بني سويف', 'Beni Suef', 70, true, '{"isUpperEgypt": true}'::jsonb),
    ('GOVERNORATE', 'FAYOUM', 'الفيوم', 'Fayoum', 80, true, '{"isUpperEgypt": true}'::jsonb),
    ('GOVERNORATE', 'NEW_VALLEY', 'الوادي الجديد', 'New Valley', 90, true, '{"isUpperEgypt": true}'::jsonb),
    ('GOVERNORATE', 'RED_SEA', 'البحر الأحمر', 'Red Sea', 100, true, '{"isUpperEgypt": true}'::jsonb),
    -- باقي محافظات جمهورية مصر العربية
    ('GOVERNORATE', 'CAIRO', 'القاهرة', 'Cairo', 110, true, '{"isUpperEgypt": false}'::jsonb),
    ('GOVERNORATE', 'GIZA', 'الجيزة', 'Giza', 120, true, '{"isUpperEgypt": false}'::jsonb),
    ('GOVERNORATE', 'ALEXANDRIA', 'الإسكندرية', 'Alexandria', 130, true, '{"isUpperEgypt": false}'::jsonb),
    ('GOVERNORATE', 'QALYUBIA', 'القليوبية', 'Qalyubia', 140, true, '{"isUpperEgypt": false}'::jsonb),
    ('GOVERNORATE', 'SHARQIA', 'الشرقية', 'Sharqia', 150, true, '{"isUpperEgypt": false}'::jsonb),
    ('GOVERNORATE', 'DAKAHLIA', 'الدقهلية', 'Dakahlia', 160, true, '{"isUpperEgypt": false}'::jsonb),
    ('GOVERNORATE', 'BEHEIRA', 'البحيرة', 'Beheira', 170, true, '{"isUpperEgypt": false}'::jsonb),
    ('GOVERNORATE', 'KAFR_EL_SHEIKH', 'كفر الشيخ', 'Kafr El Sheikh', 180, true, '{"isUpperEgypt": false}'::jsonb),
    ('GOVERNORATE', 'GHARBIA', 'الغربية', 'Gharbia', 190, true, '{"isUpperEgypt": false}'::jsonb),
    ('GOVERNORATE', 'MONUFIA', 'المنوفية', 'Monufia', 200, true, '{"isUpperEgypt": false}'::jsonb),
    ('GOVERNORATE', 'DAMIETTA', 'دمياط', 'Damietta', 210, true, '{"isUpperEgypt": false}'::jsonb),
    ('GOVERNORATE', 'PORT_SAID', 'بورسعيد', 'Port Said', 220, true, '{"isUpperEgypt": false}'::jsonb),
    ('GOVERNORATE', 'ISMAILIA', 'الإسماعيلية', 'Ismailia', 230, true, '{"isUpperEgypt": false}'::jsonb),
    ('GOVERNORATE', 'SUEZ', 'السويس', 'Suez', 240, true, '{"isUpperEgypt": false}'::jsonb),
    ('GOVERNORATE', 'NORTH_SINAI', 'شمال سيناء', 'North Sinai', 250, true, '{"isUpperEgypt": false}'::jsonb),
    ('GOVERNORATE', 'SOUTH_SINAI', 'جنوب سيناء', 'South Sinai', 260, true, '{"isUpperEgypt": false}'::jsonb),
    ('GOVERNORATE', 'MATROUH', 'مطروح', 'Matrouh', 270, true, '{"isUpperEgypt": false}'::jsonb);

-- 6. بذر الإعدادات وسياسات المنصة الافتراضية
INSERT INTO platform_settings (key, value, value_type, category, description, is_public, version) VALUES
    ('retention.video_days', '30', 'INTEGER', 'RETENTION', 'Retention period in days for orphan or soft-deleted video assets before permanent purge', false, 0),
    ('retention.audit_log_days', '365', 'INTEGER', 'RETENTION', 'Retention period in days for platform append-only audit log records', false, 0),
    ('retention.export_voucher_minutes', '15', 'INTEGER', 'RETENTION', 'Validity duration in minutes for exported activation code sheets before zero-wipe deletion', false, 0),
    ('system.maintenance_mode', 'false', 'BOOLEAN', 'SYSTEM', 'Platform global maintenance mode flag', true, 0),
    ('system.announcement_text', '', 'STRING', 'GENERAL', 'Global broadcast announcement banner for students and teachers', true, 0),
    ('system.max_file_upload_mb', '25', 'INTEGER', 'GENERAL', 'Maximum allowed study attachment size in megabytes', true, 0);
