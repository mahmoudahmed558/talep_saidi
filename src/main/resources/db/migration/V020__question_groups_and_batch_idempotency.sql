-- =====================================================================
-- V020: مجموعات الأسئلة، الدفعات الذرية مع Idempotency-Key، وعزل الملكية المركب
-- Repair Wave 06 (ISS-06): Question Groups & Smart Question Import
-- =====================================================================

-- 1. مجموعات الأسئلة التابعة لديوان الأستاذ (Question Groups)
CREATE TABLE IF NOT EXISTS question_groups (
    id                  UUID            PRIMARY KEY DEFAULT uuidv7(),
    teacher_id          UUID            NOT NULL REFERENCES teacher_profiles (user_id),
    name                VARCHAR(200)    NOT NULL,
    tag                 VARCHAR(60),
    topic               VARCHAR(100),
    default_type        VARCHAR(20)     NOT NULL
        CONSTRAINT ck_qgroup_default_type CHECK (default_type IN ('MCQ_SINGLE','MCQ_MULTI','TRUE_FALSE','ESSAY')),
    default_difficulty  VARCHAR(10)     NOT NULL DEFAULT 'MEDIUM'
        CONSTRAINT ck_qgroup_default_difficulty CHECK (default_difficulty IN ('EASY','MEDIUM','HARD')),
    default_marks       NUMERIC(6,2)    NOT NULL DEFAULT 1.00
        CONSTRAINT ck_qgroup_default_marks CHECK (default_marks > 0),
    status              VARCHAR(10)     NOT NULL DEFAULT 'ACTIVE'
        CONSTRAINT ck_qgroup_status CHECK (status IN ('ACTIVE','ARCHIVED')),
    created_by          UUID            NOT NULL REFERENCES users (id),
    created_at          TIMESTAMPTZ     NOT NULL DEFAULT now(),
    updated_at          TIMESTAMPTZ     NOT NULL DEFAULT now(),
    version             BIGINT          NOT NULL DEFAULT 0,
    -- مفتاح فريد مركب يضمن عدم إمكانية ربط سؤال بمجموعة تابعة لأستاذ آخر على مستوى قاعدة البيانات
    CONSTRAINT ux_qgroup_id_teacher UNIQUE (id, teacher_id)
);

CREATE INDEX IF NOT EXISTS ix_qgroups_teacher_status
    ON question_groups (teacher_id, status, created_at DESC);

-- 2. ربط جدول الأسئلة بمجموعة الأسئلة اختياريًا مع قيد عزل المستأجر المركب (MATCH SIMPLE)
ALTER TABLE questions
    ADD COLUMN IF NOT EXISTS group_id UUID;

DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint WHERE conname = 'fk_question_group_teacher'
    ) THEN
        ALTER TABLE questions
            ADD CONSTRAINT fk_question_group_teacher
            FOREIGN KEY (group_id, teacher_id)
            REFERENCES question_groups (id, teacher_id);
    END IF;
END $$;

CREATE INDEX IF NOT EXISTS ix_questions_group
    ON questions (teacher_id, group_id)
    WHERE group_id IS NOT NULL;

-- 3. سجل مفاتيح عدم التكرار للإنشاء الجماعي الذري للأسئلة (Atomic Idempotent Batch Imports)
CREATE TABLE IF NOT EXISTS question_batch_imports (
    id                  UUID            PRIMARY KEY DEFAULT uuidv7(),
    teacher_id          UUID            NOT NULL REFERENCES teacher_profiles (user_id),
    idempotency_key     VARCHAR(120)    NOT NULL,
    group_id            UUID,
    question_ids        JSONB           NOT NULL DEFAULT '[]'::jsonb,
    created_by          UUID            NOT NULL REFERENCES users (id),
    created_at          TIMESTAMPTZ     NOT NULL DEFAULT now(),
    updated_at          TIMESTAMPTZ     NOT NULL DEFAULT now(),
    version             BIGINT          NOT NULL DEFAULT 0,
    CONSTRAINT ux_question_batch_idempotency UNIQUE (teacher_id, idempotency_key),
    CONSTRAINT fk_qbatch_group_teacher FOREIGN KEY (group_id, teacher_id)
        REFERENCES question_groups (id, teacher_id)
);
