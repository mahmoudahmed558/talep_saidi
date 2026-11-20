-- V009: Learning paths tuning, course ordering constraints, and public catalog search indexes (CAT-004, CAT-005)

-- 1. Ensure learning_paths has updated_at for optimistic locking and auditability
ALTER TABLE learning_paths
    ADD COLUMN IF NOT EXISTS updated_at TIMESTAMPTZ NOT NULL DEFAULT now();

-- 2. Enforce contiguous unique ordering for courses within a learning path at transaction commit
ALTER TABLE learning_path_courses
    ADD CONSTRAINT ux_path_course_order UNIQUE (path_id, sort_order) DEFERRABLE INITIALLY DEFERRED;

-- 3. Composite indexes to optimize public catalog filtering, sorting, and search
CREATE INDEX IF NOT EXISTS ix_courses_public_catalog
    ON courses (status, grade_level, teacher_id, created_at DESC)
    WHERE status = 'PUBLISHED';

CREATE INDEX IF NOT EXISTS ix_learning_paths_public_catalog
    ON learning_paths (status, teacher_id, created_at DESC)
    WHERE status = 'PUBLISHED';
