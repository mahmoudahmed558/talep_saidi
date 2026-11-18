-- =====================================================================
-- V002: الكتالوج والوسائط (catalog + media)
-- المرجع: final.pdf (ص 136–138) + DATA_DICTIONARY.md (DB-001) + DB-002
-- المحرك: PostgreSQL 18 (DEFAULT uuidv7())
-- =====================================================================

-- 1. جدول الكورسات — وحدة الاشتراك الأساسية داخل مساحة الأستاذ (catalog)
CREATE TABLE courses (
    id              UUID            PRIMARY KEY DEFAULT uuidv7(),
    teacher_id      UUID            NOT NULL REFERENCES teacher_profiles (user_id),
    title           VARCHAR(200)    NOT NULL,
    slug            VARCHAR(120)    NOT NULL,
    description     TEXT,
    grade_level     VARCHAR(20)     NOT NULL
        CONSTRAINT ck_course_grade_level CHECK (grade_level IN ('SEC_1','SEC_2','SEC_3')),
    cover_key       VARCHAR(300),
    price_minor     INT             NOT NULL DEFAULT 0
        CONSTRAINT ck_course_price_non_negative CHECK (price_minor >= 0),      -- بالقروش
    currency        CHAR(3)         NOT NULL DEFAULT 'EGP',
    status          VARCHAR(20)     NOT NULL DEFAULT 'DRAFT'
        CONSTRAINT ck_course_status CHECK (status IN ('DRAFT','PENDING_REVIEW','REJECTED','PUBLISHED','ARCHIVED')),
    created_by      UUID            NOT NULL REFERENCES users (id),
    approved_by     UUID            REFERENCES users (id),
    review_note     TEXT,
    published_at    TIMESTAMPTZ,
    created_at      TIMESTAMPTZ     NOT NULL DEFAULT now(),
    updated_at      TIMESTAMPTZ     NOT NULL DEFAULT now(),
    version         BIGINT          NOT NULL DEFAULT 0,
    -- BR-02: لا يمكن نشر كورس بدون موافقة الأستاذ وتاريخ نشر
    CONSTRAINT ck_course_published CHECK (
        status <> 'PUBLISHED' OR (approved_by IS NOT NULL AND published_at IS NOT NULL)
    )
);

CREATE UNIQUE INDEX ux_course_slug            ON courses (teacher_id, slug);
CREATE INDEX        ix_courses_listing        ON courses (grade_level, published_at DESC) WHERE status = 'PUBLISHED';
CREATE INDEX        ix_courses_teacher_status ON courses (teacher_id, status);


-- 2. أقسام/وحدات الكورس المرتبة (catalog)
CREATE TABLE course_sections (
    id              UUID            PRIMARY KEY DEFAULT uuidv7(),
    course_id       UUID            NOT NULL REFERENCES courses (id),
    title           VARCHAR(200)    NOT NULL,
    sort_order      INT             NOT NULL DEFAULT 0,
    created_at      TIMESTAMPTZ     NOT NULL DEFAULT now(),
    -- يمكّن المفتاح الأجنبي المركب في lessons لضمان تطابق (section_id, course_id)
    CONSTRAINT ux_section_id_course UNIQUE (id, course_id)
);

CREATE INDEX ix_sections_course ON course_sections (course_id, sort_order);


-- 3. أصول الفيديو المفصولة عن الدروس لدعم تعدد المزودين وإعادة الاستخدام (media)
CREATE TABLE video_assets (
    id                  UUID            PRIMARY KEY DEFAULT uuidv7(),
    teacher_id          UUID            NOT NULL REFERENCES teacher_profiles (user_id),
    provider            VARCHAR(30)     NOT NULL,
    provider_video_id   VARCHAR(100)    NOT NULL,
    title               VARCHAR(200),
    duration_sec        INT
        CONSTRAINT ck_video_duration_non_negative CHECK (duration_sec IS NULL OR duration_sec >= 0),
    status              VARCHAR(20)     NOT NULL DEFAULT 'UPLOADING'
        CONSTRAINT ck_video_status CHECK (status IN ('UPLOADING','PROCESSING','READY','FAILED')),
    uploaded_by         UUID            NOT NULL REFERENCES users (id),
    created_at          TIMESTAMPTZ     NOT NULL DEFAULT now(),
    CONSTRAINT ux_video_provider_id UNIQUE (provider, provider_video_id)
);

CREATE INDEX ix_video_teacher ON video_assets (teacher_id, created_at DESC);


-- 4. الدروس التعليمية داخل الأقسام والكورسات (catalog)
CREATE TABLE lessons (
    id              UUID            PRIMARY KEY DEFAULT uuidv7(),
    course_id       UUID            NOT NULL REFERENCES courses (id),
    section_id      UUID            NOT NULL REFERENCES course_sections (id),
    title           VARCHAR(200)    NOT NULL,
    description     TEXT,
    sort_order      INT             NOT NULL DEFAULT 0,
    is_free_preview BOOLEAN         NOT NULL DEFAULT FALSE,
    max_views       INT
        CONSTRAINT ck_lesson_max_views CHECK (max_views IS NULL OR max_views > 0), -- NULL = بلا سقف (BR-15)
    video_asset_id  UUID            REFERENCES video_assets (id),
    status          VARCHAR(20)     NOT NULL DEFAULT 'DRAFT'
        CONSTRAINT ck_lesson_status CHECK (status IN ('DRAFT','PENDING_REVIEW','REJECTED','PUBLISHED','ARCHIVED')),
    created_by      UUID            NOT NULL REFERENCES users (id),
    reviewed_by     UUID            REFERENCES users (id),
    reviewed_at     TIMESTAMPTZ,
    review_note     TEXT,
    published_at    TIMESTAMPTZ,
    created_at      TIMESTAMPTZ     NOT NULL DEFAULT now(),
    updated_at      TIMESTAMPTZ     NOT NULL DEFAULT now(),
    version         BIGINT          NOT NULL DEFAULT 0,
    -- BR-02: لا يمكن نشر درس بدون مراجع معتمد وتاريخ نشر
    CONSTRAINT ck_lesson_published CHECK (
        status <> 'PUBLISHED' OR (reviewed_by IS NOT NULL AND published_at IS NOT NULL)
    ),
    -- يضمن على مستوى القاعدة أن القسم التابع له الدرس ينتمي لنفس الكورس ونفس الأستاذ
    CONSTRAINT fk_lesson_section_course FOREIGN KEY (section_id, course_id)
        REFERENCES course_sections (id, course_id)
);

CREATE INDEX ix_lessons_course ON lessons (course_id, section_id, sort_order);
CREATE INDEX ix_lessons_review ON lessons (course_id) WHERE status = 'PENDING_REVIEW';


-- 5. المرفقات والملفات الخاصة بكل درس (media)
CREATE TABLE lesson_attachments (
    id              UUID            PRIMARY KEY DEFAULT uuidv7(),
    lesson_id       UUID            NOT NULL REFERENCES lessons (id) ON DELETE CASCADE,
    file_key        VARCHAR(300)    NOT NULL,
    file_name       VARCHAR(200)    NOT NULL,
    content_type    VARCHAR(100)    NOT NULL,
    size_bytes      BIGINT          NOT NULL
        CONSTRAINT ck_attachment_size_non_negative CHECK (size_bytes >= 0),
    created_at      TIMESTAMPTZ     NOT NULL DEFAULT now()
);

CREATE INDEX ix_attach_lesson ON lesson_attachments (lesson_id);


-- 6. المسارات التعليمية المجمّعة لكورسات الأستاذ (catalog)
CREATE TABLE learning_paths (
    id              UUID            PRIMARY KEY DEFAULT uuidv7(),
    teacher_id      UUID            NOT NULL REFERENCES teacher_profiles (user_id),
    title           VARCHAR(200)    NOT NULL,
    description     TEXT,
    status          VARCHAR(20)     NOT NULL DEFAULT 'DRAFT'
        CONSTRAINT ck_path_status CHECK (status IN ('DRAFT','PENDING_REVIEW','REJECTED','PUBLISHED','ARCHIVED')),
    created_by      UUID            NOT NULL REFERENCES users (id),
    created_at      TIMESTAMPTZ     NOT NULL DEFAULT now(),
    version         BIGINT          NOT NULL DEFAULT 0
);

CREATE INDEX ix_paths_teacher ON learning_paths (teacher_id, status);


-- 7. ربط الكورسات داخل المسار التعليمي بالترتيب (catalog)
CREATE TABLE learning_path_courses (
    path_id         UUID            NOT NULL REFERENCES learning_paths (id) ON DELETE CASCADE,
    course_id       UUID            NOT NULL REFERENCES courses (id),
    sort_order      INT             NOT NULL DEFAULT 0,
    PRIMARY KEY (path_id, course_id)
);
