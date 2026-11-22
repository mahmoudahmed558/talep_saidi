-- =====================================================================
-- V015: دعم Idempotency-Key لبدء محاولات الامتحان (ASM-008, ASM-009, DB-010)
-- المرجع: ص 20-21، ص 77-86 + TRANSACTIONS_AND_CONCURRENCY_POLICY.md
-- الهدف: منع إنشاء محاولتين عند إعادة محاولة الشبكة أو النقر المزدوج
--       مع الحفاظ على فهرس حصرية المحاولة النشطة ux_attempt_one_active (BR-08)
-- =====================================================================

ALTER TABLE exam_attempts
    ADD COLUMN idempotency_key VARCHAR(128);

-- فهرس فريد جزئي على (exam_id, student_id, idempotency_key) عند وجود مفتاح إعادة المحاولة
CREATE UNIQUE INDEX ux_attempt_idempotency_key
    ON exam_attempts (exam_id, student_id, idempotency_key)
    WHERE idempotency_key IS NOT NULL;
