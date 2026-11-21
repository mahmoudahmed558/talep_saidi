-- =====================================================================
-- V011: إدارة الدروس والموارد وآلة حالات نشر المحتوى (CAT-003 + CAT-006)
-- المرجع: final.pdf (ص 12، 19-20، 41-44، 61-68) + BR-02 + BR-13 + D-028
-- المحرك: PostgreSQL 18
-- =====================================================================

-- 1. توسيع حالات النشر لتشمل APPROVED (فصل الاعتماد APPROVE عن النشر PUBLISH وفق CAT-006)
ALTER TABLE courses
    DROP CONSTRAINT ck_course_status,
    ADD CONSTRAINT ck_course_status CHECK (status IN ('DRAFT','PENDING_REVIEW','APPROVED','REJECTED','PUBLISHED','ARCHIVED')),
    ADD COLUMN submitted_by UUID REFERENCES users (id),
    ADD COLUMN submitted_at TIMESTAMPTZ,
    ADD COLUMN approved_at  TIMESTAMPTZ,
    ADD COLUMN published_by UUID REFERENCES users (id),
    ADD COLUMN rejected_by  UUID REFERENCES users (id),
    ADD COLUMN rejected_at  TIMESTAMPTZ,
    ADD COLUMN archived_by  UUID REFERENCES users (id),
    ADD COLUMN archived_at  TIMESTAMPTZ;

ALTER TABLE courses
    ADD CONSTRAINT ck_course_approved CHECK (
        status NOT IN ('APPROVED', 'PUBLISHED') OR (approved_by IS NOT NULL AND approved_at IS NOT NULL)
    );

-- 2. استكمال تتبع حالات النشر والحذف المنطقي وترتيب الدروس الذري (CAT-003 + CAT-006)
ALTER TABLE lessons
    DROP CONSTRAINT ck_lesson_status,
    ADD CONSTRAINT ck_lesson_status CHECK (status IN ('DRAFT','PENDING_REVIEW','APPROVED','REJECTED','PUBLISHED','ARCHIVED')),
    ADD COLUMN submitted_by UUID REFERENCES users (id),
    ADD COLUMN submitted_at TIMESTAMPTZ,
    ADD COLUMN approved_by  UUID REFERENCES users (id),
    ADD COLUMN approved_at  TIMESTAMPTZ,
    ADD COLUMN published_by UUID REFERENCES users (id),
    ADD COLUMN archived_by  UUID REFERENCES users (id),
    ADD COLUMN archived_at  TIMESTAMPTZ,
    ADD COLUMN deleted_at   TIMESTAMPTZ;

ALTER TABLE lessons
    ADD CONSTRAINT ck_lesson_approved CHECK (
        status NOT IN ('APPROVED', 'PUBLISHED') OR (approved_by IS NOT NULL AND approved_at IS NOT NULL)
    ),
    ADD CONSTRAINT ux_lesson_section_order UNIQUE (section_id, sort_order) DEFERRABLE INITIALLY DEFERRED;

CREATE INDEX ix_lessons_video_asset ON lessons (video_asset_id) WHERE video_asset_id IS NOT NULL;
CREATE INDEX ix_lessons_published   ON lessons (course_id, section_id, sort_order) WHERE status = 'PUBLISHED' AND deleted_at IS NULL;

-- 3. استكمال تتبع حالات النشر لمسارات التعلم (CAT-006)
ALTER TABLE learning_paths
    DROP CONSTRAINT ck_path_status,
    ADD CONSTRAINT ck_path_status CHECK (status IN ('DRAFT','PENDING_REVIEW','APPROVED','REJECTED','PUBLISHED','ARCHIVED')),
    ADD COLUMN submitted_by UUID REFERENCES users (id),
    ADD COLUMN submitted_at TIMESTAMPTZ,
    ADD COLUMN approved_by  UUID REFERENCES users (id),
    ADD COLUMN approved_at  TIMESTAMPTZ,
    ADD COLUMN published_by UUID REFERENCES users (id),
    ADD COLUMN published_at TIMESTAMPTZ,
    ADD COLUMN review_note  TEXT,
    ADD COLUMN archived_by  UUID REFERENCES users (id),
    ADD COLUMN archived_at  TIMESTAMPTZ;

ALTER TABLE learning_paths
    ADD CONSTRAINT ck_path_approved CHECK (
        status NOT IN ('APPROVED', 'PUBLISHED') OR (approved_by IS NOT NULL AND approved_at IS NOT NULL)
    ),
    ADD CONSTRAINT ck_path_published CHECK (
        status <> 'PUBLISHED' OR (approved_by IS NOT NULL AND published_by IS NOT NULL AND published_at IS NOT NULL)
    );
