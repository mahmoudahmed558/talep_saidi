-- =============================================================================
-- DB-002: EXPLAIN (ANALYZE, BUFFERS) Verification Suite for Taleb Saidi LMS
-- Target: PostgreSQL 18 (after applying V001..V006 migrations + realistic seed)
-- Usage:  psql -U postgres -d taleb_saidi -f docs/sql/db002_explain_verification.sql
-- Goal:   Verify Index Scan / Index Only Scan / Bitmap Index Scan on all hot
--         queries and zero Seq Scan regressions on large tables.
-- =============================================================================

-- 0. Refresh planner statistics before running plans
ANALYZE;

-- 1. Published courses catalog listing by grade (Expected: Index Scan on ix_courses_listing, NO Sort)
EXPLAIN (ANALYZE, BUFFERS)
SELECT id, teacher_id, title, slug, price_minor, published_at
FROM courses
WHERE status = 'PUBLISHED'
  AND grade_level = 'SEC_3'
ORDER BY published_at DESC
LIMIT 20;

-- 2. Ordered course lessons tree (Expected: Index Scan on ix_lessons_course, NO Sort)
EXPLAIN (ANALYZE, BUFFERS)
SELECT id, section_id, title, sort_order, is_free_preview, status
FROM lessons
WHERE course_id = '00000000-0000-7000-8000-000000000001'::uuid
ORDER BY section_id, sort_order;

-- 3. Teacher pending review queue (Expected: Partial Index Scan on ix_lessons_review)
EXPLAIN (ANALYZE, BUFFERS)
SELECT id, title, created_by, updated_at
FROM lessons
WHERE course_id = '00000000-0000-7000-8000-000000000001'::uuid
  AND status = 'PENDING_REVIEW';

-- 4. Atomic activation code lookup/redemption predicate (Expected: Index Scan on ux_activation_code_hash)
-- Note: cast parameter to ::char(64) so PostgreSQL uses bpchareq on ux_activation_code_hash instead of casting code_hash::text
EXPLAIN (ANALYZE, BUFFERS)
SELECT ac.id, ac.batch_id, ac.status
FROM activation_codes ac
WHERE ac.code_hash = repeat('a', 64)::char(64)
  AND ac.status = 'NEW'
  AND ac.batch_id IN (
      SELECT id
      FROM activation_code_batches
      WHERE expires_at IS NULL OR expires_at > now()
  );

-- 5. Auto-submit scheduler batch selection with SKIP LOCKED (Expected: Partial Index Scan on ix_attempt_deadline)
EXPLAIN (ANALYZE, BUFFERS)
SELECT id
FROM exam_attempts
WHERE status = 'IN_PROGRESS'
  AND deadline_at < now()
ORDER BY deadline_at
LIMIT 100
FOR UPDATE SKIP LOCKED;

-- 6. Manual essay grading queue FIFO (Expected: Partial Index Scan on ix_attempt_grading)
EXPLAIN (ANALYZE, BUFFERS)
SELECT id, student_id, submitted_at
FROM exam_attempts
WHERE exam_id = '00000000-0000-7000-8000-000000000002'::uuid
  AND status = 'PENDING_MANUAL'
ORDER BY submitted_at ASC
LIMIT 50;

-- 7. Student "My Results" page (Expected: Index Scan on ix_attempt_student, NO Sort)
EXPLAIN (ANALYZE, BUFFERS)
SELECT id, exam_id, status, final_score, started_at, submitted_at
FROM exam_attempts
WHERE student_id = '00000000-0000-7000-8000-000000000003'::uuid
ORDER BY started_at DESC
LIMIT 20;

-- 8. Check remaining ungraded answers for an attempt (Expected: Partial Index Only Scan on ix_answers_ungraded)
EXPLAIN (ANALYZE, BUFFERS)
SELECT COUNT(*)
FROM attempt_answers
WHERE attempt_id = '00000000-0000-7000-8000-000000000004'::uuid
  AND score IS NULL;

-- 9. Unread notifications bell counter (Expected: Partial Index Only Scan on ix_notif_unread)
EXPLAIN (ANALYZE, BUFFERS)
SELECT COUNT(*)
FROM notifications
WHERE user_id = '00000000-0000-7000-8000-000000000003'::uuid
  AND read_at IS NULL;
