-- =====================================================================
-- V014: توسيع بنك الأسئلة بإصدار النسخ والوسوم ومستوى الصعوبة وسياسة الشرح (ASM-001, ASM-002)
-- المرجع: ASM-001 (ص 19-21، 73-77) + ASM-002 (ص 19-20، 62-63)
-- =====================================================================

ALTER TABLE questions
    ADD COLUMN IF NOT EXISTS version BIGINT NOT NULL DEFAULT 0,
    ADD COLUMN IF NOT EXISTS difficulty VARCHAR(10) NOT NULL DEFAULT 'MEDIUM',
    ADD COLUMN IF NOT EXISTS explanation_policy VARCHAR(25) NOT NULL DEFAULT 'AFTER_RESULTS_RELEASE',
    ADD COLUMN IF NOT EXISTS subject VARCHAR(100),
    ADD COLUMN IF NOT EXISTS tags JSONB NOT NULL DEFAULT '[]'::jsonb;

ALTER TABLE questions
    DROP CONSTRAINT IF EXISTS ck_question_difficulty;
ALTER TABLE questions
    ADD CONSTRAINT ck_question_difficulty CHECK (difficulty IN ('EASY', 'MEDIUM', 'HARD'));

ALTER TABLE questions
    DROP CONSTRAINT IF EXISTS ck_question_explanation_policy;
ALTER TABLE questions
    ADD CONSTRAINT ck_question_explanation_policy CHECK (explanation_policy IN ('AFTER_SUBMISSION', 'AFTER_RESULTS_RELEASE', 'NEVER'));

-- فهارس البحث والتصفية المعزول بمساحة المدرس في بنك الأسئلة
CREATE INDEX IF NOT EXISTS ix_questions_teacher_status_created
    ON questions (teacher_id, status, created_at DESC);

CREATE INDEX IF NOT EXISTS ix_questions_teacher_type_diff
    ON questions (teacher_id, type, difficulty) WHERE status = 'ACTIVE';

CREATE INDEX IF NOT EXISTS ix_questions_tags_gin
    ON questions USING GIN (tags);
