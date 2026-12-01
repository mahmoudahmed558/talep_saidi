-- =====================================================================
-- V019: فصل سياسات التقييم (كشف الحلول + احتساب الدرجة الرسمية) وخلط الاختيارات
-- Repair Wave 05 (ISS-07A-2): Assessments, Exams, Homework & Official Scoring
-- =====================================================================

ALTER TABLE exams
    ADD COLUMN IF NOT EXISTS answer_reveal_policy VARCHAR(30) NOT NULL DEFAULT 'AFTER_ALL_ATTEMPTS',
    ADD COLUMN IF NOT EXISTS score_aggregation_policy VARCHAR(20) NOT NULL DEFAULT 'HIGHEST_SCORE',
    ADD COLUMN IF NOT EXISTS shuffle_options BOOLEAN NOT NULL DEFAULT FALSE;

-- Backfill existing rows safely based on kind & result_policy
UPDATE exams
SET answer_reveal_policy = CASE
        WHEN result_policy = 'MANUAL' THEN 'AFTER_RELEASE'
        WHEN result_policy = 'AFTER_CLOSE' THEN 'AFTER_CLOSE'
        ELSE 'AFTER_ALL_ATTEMPTS'
    END,
    score_aggregation_policy = CASE
        WHEN kind = 'EXAM' THEN 'FIRST_ATTEMPT'
        ELSE 'HIGHEST_SCORE'
    END;

DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint WHERE conname = 'ck_exam_answer_reveal_policy'
    ) THEN
        ALTER TABLE exams
            ADD CONSTRAINT ck_exam_answer_reveal_policy
            CHECK (answer_reveal_policy IN (
                'AFTER_EACH_ATTEMPT',
                'AFTER_ALL_ATTEMPTS',
                'AFTER_CLOSE',
                'AFTER_RELEASE',
                'NEVER'
            ));
    END IF;

    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint WHERE conname = 'ck_exam_score_aggregation_policy'
    ) THEN
        ALTER TABLE exams
            ADD CONSTRAINT ck_exam_score_aggregation_policy
            CHECK (score_aggregation_policy IN (
                'FIRST_ATTEMPT',
                'HIGHEST_SCORE',
                'LATEST_ATTEMPT'
            ));
    END IF;
END $$;
