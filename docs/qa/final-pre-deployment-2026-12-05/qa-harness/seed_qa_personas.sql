-- =============================================================================
-- QA_ONLY Synthetic Persona Fixture Seeder (Phase 2 — Wave B)
-- Strictly guarded: ABORTS immediately if not connected to taleb_qa_20261205
-- =============================================================================
DO $$
BEGIN
    IF current_database() <> 'taleb_qa_20261205' THEN
        RAISE EXCEPTION 'SAFETY ABORT: Expected database taleb_qa_20261205, got %', current_database();
    END IF;
END $$;

-- BCrypt hash of QA_TEST_PASSWORD (cost 10, supplied via .env.qa / environment) is injected via :qa_bcrypt_hash psql variable
-- 1. Super Admin, Support, Teacher A, Teacher B
INSERT INTO users (phone, email, password_hash, full_name, role, status, phone_verified_at)
VALUES
    ('+201099000001', 'qa_20261205_admin_a@qa.local',      :'qa_bcrypt_hash', 'QA_ONLY مدير الدار A',          'SUPER_ADMIN', 'ACTIVE', now()),
    ('+201099000050', 'qa_20261205_support_a@qa.local',    :'qa_bcrypt_hash', 'QA_ONLY مسؤول الدعم A',         'SUPPORT',     'ACTIVE', now()),
    ('+201099000010', 'qa_20261205_teacher_a@qa.local',    :'qa_bcrypt_hash', 'QA_ONLY أستاذ الفيزياء A',      'TEACHER',     'ACTIVE', now()),
    ('+201099000020', 'qa_20261205_teacher_b@qa.local',    :'qa_bcrypt_hash', 'QA_ONLY أستاذ الكيمياء B',      'TEACHER',     'ACTIVE', now()),
    -- 7 single-permission Moderators for Teacher A + 1 FULL-7 Moderator for Teacher A + 1 FULL-7 Moderator for Teacher B
    ('+201099000031', 'qa_20261205_mod_a_content@qa.local',:'qa_bcrypt_hash', 'QA_ONLY معاون محتوى A',         'MODERATOR',   'ACTIVE', now()),
    ('+201099000032', 'qa_20261205_mod_a_video@qa.local',  :'qa_bcrypt_hash', 'QA_ONLY معاون فيديو A',         'MODERATOR',   'ACTIVE', now()),
    ('+201099000033', 'qa_20261205_mod_a_essay@qa.local',  :'qa_bcrypt_hash', 'QA_ONLY معاون تصحيح A',         'MODERATOR',   'ACTIVE', now()),
    ('+201099000034', 'qa_20261205_mod_a_reports@qa.local',:'qa_bcrypt_hash', 'QA_ONLY معاون تقارير A',        'MODERATOR',   'ACTIVE', now()),
    ('+201099000035', 'qa_20261205_mod_a_question@qa.local',:'qa_bcrypt_hash','QA_ONLY معاون أسئلة A',         'MODERATOR',   'ACTIVE', now()),
    ('+201099000036', 'qa_20261205_mod_a_exam@qa.local',   :'qa_bcrypt_hash', 'QA_ONLY معاون امتحانات A',      'MODERATOR',   'ACTIVE', now()),
    ('+201099000037', 'qa_20261205_mod_a_students@qa.local',:'qa_bcrypt_hash','QA_ONLY معاون طلاب A',          'MODERATOR',   'ACTIVE', now()),
    ('+201099000038', 'qa_20261205_mod_a_full7@qa.local',  :'qa_bcrypt_hash', 'QA_ONLY معاون كامل A',          'MODERATOR',   'ACTIVE', now()),
    ('+201099000040', 'qa_20261205_mod_b_full7@qa.local',  :'qa_bcrypt_hash', 'QA_ONLY معاون كامل B',          'MODERATOR',   'ACTIVE', now())
ON CONFLICT (phone) DO NOTHING;

-- 2. Teacher Profiles (Tenant A & Tenant B)
INSERT INTO teacher_profiles (user_id, display_name, slug, subject, bio, status, max_students, max_staff)
SELECT id, 'QA_ONLY أستاذ الفيزياء A', 'qa-20261205-teacher-a', 'فيزياء', 'مساحة اختبار معزولة QA_ONLY للأستاذ A', 'ACTIVE', 5000, 15
FROM users WHERE phone = '+201099000010'
ON CONFLICT (user_id) DO NOTHING;

INSERT INTO teacher_profiles (user_id, display_name, slug, subject, bio, status, max_students, max_staff)
SELECT id, 'QA_ONLY أستاذ الكيمياء B', 'qa-20261205-teacher-b', 'كيمياء', 'مساحة اختبار معزولة QA_ONLY للأستاذ B', 'ACTIVE', 5000, 15
FROM users WHERE phone = '+201099000020'
ON CONFLICT (user_id) DO NOTHING;

-- 3. Bind Moderators to Teachers & assign exact canonical permissions
DO $$
DECLARE
    v_ta UUID := (SELECT id FROM users WHERE phone = '+201099000010');
    v_tb UUID := (SELECT id FROM users WHERE phone = '+201099000020');
    v_sid UUID;
    rec RECORD;
BEGIN
    FOR rec IN (
        SELECT * FROM (VALUES
            ('+201099000031', v_ta, ARRAY['CONTENT_WRITE']),
            ('+201099000032', v_ta, ARRAY['VIDEO_UPLOAD']),
            ('+201099000033', v_ta, ARRAY['ESSAY_GRADE']),
            ('+201099000034', v_ta, ARRAY['REPORTS_VIEW']),
            ('+201099000035', v_ta, ARRAY['QUESTION_WRITE']),
            ('+201099000036', v_ta, ARRAY['EXAM_DRAFT']),
            ('+201099000037', v_ta, ARRAY['STUDENTS_VIEW']),
            ('+201099000038', v_ta, ARRAY['CONTENT_WRITE','VIDEO_UPLOAD','ESSAY_GRADE','REPORTS_VIEW','QUESTION_WRITE','EXAM_DRAFT','STUDENTS_VIEW']),
            ('+201099000040', v_tb, ARRAY['CONTENT_WRITE','VIDEO_UPLOAD','ESSAY_GRADE','REPORTS_VIEW','QUESTION_WRITE','EXAM_DRAFT','STUDENTS_VIEW'])
        ) AS t(phone, tid, perms)
    ) LOOP
        INSERT INTO teacher_staff (teacher_id, staff_user_id, status)
        SELECT rec.tid, u.id, 'ACTIVE'
        FROM users u WHERE u.phone = rec.phone
        ON CONFLICT (staff_user_id) DO NOTHING;

        SELECT ts.id INTO v_sid
        FROM teacher_staff ts JOIN users u ON u.id = ts.staff_user_id
        WHERE u.phone = rec.phone;

        INSERT INTO staff_permissions (staff_id, permission)
        SELECT v_sid, unnest(rec.perms)
        ON CONFLICT DO NOTHING;
    END LOOP;
END $$;

-- 4. Seed STUDENT_A01..A25, STUDENT_B01..B05, and 5 special-state students (all QA_ONLY)
DO $$
DECLARE
    i INT;
    v_phone TEXT;
    v_email TEXT;
    v_name TEXT;
    v_uid UUID;
    v_hash TEXT := (SELECT password_hash FROM users WHERE phone = '+201099000001');
BEGIN
    -- 25 Students for Cohort A
    FOR i IN 1..25 LOOP
        v_phone := '+201199000' || lpad((100 + i)::TEXT, 3, '0');
        v_email := 'qa_20261205_student_a' || lpad(i::TEXT, 2, '0') || '@qa.local';
        v_name  := 'QA_ONLY طالب A' || lpad(i::TEXT, 2, '0');
        INSERT INTO users (phone, email, password_hash, full_name, role, status, phone_verified_at)
        VALUES (v_phone, v_email, v_hash, v_name, 'STUDENT', 'ACTIVE', now())
        ON CONFLICT (phone) DO NOTHING;
        SELECT id INTO v_uid FROM users WHERE phone = v_phone;
        INSERT INTO student_profiles (user_id, grade_level, governorate, parent_phone)
        VALUES (v_uid, 'SEC_3', 'أسيوط', '+201099900' || lpad((100 + i)::TEXT, 3, '0'))
        ON CONFLICT (user_id) DO NOTHING;
    END LOOP;

    -- 5 Students for Cohort B
    FOR i IN 1..5 LOOP
        v_phone := '+201199000' || lpad((200 + i)::TEXT, 3, '0');
        v_email := 'qa_20261205_student_b' || lpad(i::TEXT, 2, '0') || '@qa.local';
        v_name  := 'QA_ONLY طالب B' || lpad(i::TEXT, 2, '0');
        INSERT INTO users (phone, email, password_hash, full_name, role, status, phone_verified_at)
        VALUES (v_phone, v_email, v_hash, v_name, 'STUDENT', 'ACTIVE', now())
        ON CONFLICT (phone) DO NOTHING;
        SELECT id INTO v_uid FROM users WHERE phone = v_phone;
        INSERT INTO student_profiles (user_id, grade_level, governorate, parent_phone)
        VALUES (v_uid, 'SEC_3', 'قنا', '+201099900' || lpad((200 + i)::TEXT, 3, '0'))
        ON CONFLICT (user_id) DO NOTHING;
    END LOOP;

    -- 5 Special-state students (301..305)
    INSERT INTO users (phone, email, password_hash, full_name, role, status, phone_verified_at, failed_login_count, locked_until)
    VALUES
        ('+201199000301', 'qa_20261205_student_noenroll@qa.local', v_hash, 'QA_ONLY طالب غير مشترك',   'STUDENT', 'ACTIVE', now(), 0, NULL),
        ('+201199000302', 'qa_20261205_student_revoked@qa.local',  v_hash, 'QA_ONLY طالب مسحوب',       'STUDENT', 'ACTIVE', now(), 0, NULL),
        ('+201199000303', 'qa_20261205_student_locked@qa.local',   v_hash, 'QA_ONLY طالب مقفول للدعم', 'STUDENT', 'ACTIVE', now(), 5, now() + interval '30 minutes'),
        ('+201199000304', 'qa_20261205_student_delete@qa.local',   v_hash, 'QA_ONLY طالب حذف ذاتي',    'STUDENT', 'ACTIVE', now(), 0, NULL),
        ('+201199000305', 'qa_20261205_student_multi@qa.local',    v_hash, 'QA_ONLY طالب محاولات',     'STUDENT', 'ACTIVE', now(), 0, NULL)
    ON CONFLICT (phone) DO NOTHING;

    INSERT INTO student_profiles (user_id, grade_level, governorate, parent_phone)
    SELECT id, 'SEC_3', 'سوهاج', '+201099900399'
    FROM users WHERE phone IN ('+201199000301','+201199000302','+201199000303','+201199000304','+201199000305')
    ON CONFLICT (user_id) DO NOTHING;
END $$;

SELECT role, COUNT(*) AS cnt FROM users WHERE email LIKE 'qa_20261205_%' GROUP BY role ORDER BY role;
