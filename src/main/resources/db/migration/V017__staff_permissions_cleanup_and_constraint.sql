-- =====================================================================
-- V017: تنظيف مفاتيح صلاحيات المساعدين التاريخية + قيد التحقق الصارم + ضبط الامتحان التجريبي
-- المرجع: WAVE 01 Security & Data Integrity Repair (ISS-07B, ISS-10A, TEN-003)
-- المحرك: PostgreSQL 18
-- =====================================================================

-- 1. إزالة أي تعارض محتمل على المفتاح الأساسي (staff_id, permission) قبل تحويل الأسماء القديمة إلى القياسية
DELETE FROM staff_permissions legacy
USING staff_permissions canonical
WHERE legacy.staff_id = canonical.staff_id
  AND (
      (legacy.permission = 'QUESTION_BANK_WRITE' AND canonical.permission = 'QUESTION_WRITE')
   OR (legacy.permission = 'EXAM_CREATE'         AND canonical.permission = 'EXAM_DRAFT')
   OR (legacy.permission = 'ENROLLMENT_VIEW'     AND canonical.permission = 'STUDENTS_VIEW')
  );

-- 2. تحويل المفاتيح التاريخية غير المتوافقة مع StaffPermission Enum إلى المفاتيح السبع القياسية
UPDATE staff_permissions
   SET permission = 'QUESTION_WRITE'
 WHERE permission = 'QUESTION_BANK_WRITE';

UPDATE staff_permissions
   SET permission = 'EXAM_DRAFT'
 WHERE permission = 'EXAM_CREATE';

UPDATE staff_permissions
   SET permission = 'STUDENTS_VIEW'
 WHERE permission = 'ENROLLMENT_VIEW';

-- 3. تحقق دفاعي صريح قبل إضافة القيد لضمان عدم وجود أي مفتاح غريب متبقٍ
DO $$
DECLARE
    v_invalid_count BIGINT;
BEGIN
    SELECT COUNT(*)
      INTO v_invalid_count
      FROM staff_permissions
     WHERE permission NOT IN (
         'CONTENT_WRITE',
         'VIDEO_UPLOAD',
         'QUESTION_WRITE',
         'EXAM_DRAFT',
         'ESSAY_GRADE',
         'STUDENTS_VIEW',
         'REPORTS_VIEW'
     );

    IF v_invalid_count > 0 THEN
        RAISE EXCEPTION 'V017 migration aborted: % rows in staff_permissions contain unsupported keys', v_invalid_count
            USING ERRCODE = '23514';
    END IF;
END;
$$;

-- 4. قيد CHECK مطابق تماماً لقيم StaffPermission السبع في الكود لمنع تكرار الخطأ مستقبلاً
ALTER TABLE staff_permissions
    ADD CONSTRAINT ck_staff_permissions_valid
    CHECK (permission IN (
        'CONTENT_WRITE',
        'VIDEO_UPLOAD',
        'QUESTION_WRITE',
        'EXAM_DRAFT',
        'ESSAY_GRADE',
        'STUDENTS_VIEW',
        'REPORTS_VIEW'
    ));

-- 5. تصحيح آمن لسياسة الامتحان التجريبي الرسمي (إن لم يبدأ أي طالب محاولة عليه بعد) دون المساس بأي بيانات طالب
UPDATE exams e
   SET max_attempts  = 1,
       result_policy = 'AFTER_CLOSE',
       updated_at    = now()
 WHERE e.kind = 'EXAM'
   AND e.title = 'امتحان الباب الأول — التيار الكهربي وقانون أوم'
   AND e.max_attempts = 3
   AND e.result_policy = 'IMMEDIATE'
   AND NOT EXISTS (
       SELECT 1
         FROM exam_attempts a
        WHERE a.exam_id = e.id
   );
