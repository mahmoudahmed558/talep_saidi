-- =====================================================================
-- V006: حماية الامتحانات المنشورة (تجميد Snapshot) + ضبط جدول المحاولات للأحمال
-- المرجع: final.pdf (ص 44، ص 142–143) + DATA_DICTIONARY.md (DB-001) + DB-002
-- المحرك: PostgreSQL 18 (PL/pgSQL Triggers + Storage Parameters fillfactor/autovacuum)
-- =====================================================================

-- 1. BR-07: أسئلة الامتحان المنشور أو المؤرشف مجمّدة بالكامل على مستوى القاعدة (خط دفاع أخير)
CREATE FUNCTION forbid_frozen_exam_change() RETURNS trigger AS $$
DECLARE
    eid uuid;
    st  text;
BEGIN
    IF TG_TABLE_NAME = 'exam_questions' THEN
        eid := COALESCE(NEW.exam_id, OLD.exam_id);
    ELSE -- exam_question_options
        SELECT q.exam_id INTO eid FROM exam_questions q
         WHERE q.id = COALESCE(NEW.exam_question_id, OLD.exam_question_id);
    END IF;

    SELECT status INTO st FROM exams WHERE id = eid;
    IF st IN ('PUBLISHED', 'ARCHIVED') THEN
        RAISE EXCEPTION 'exam % is frozen (status=%)', eid, st
            USING ERRCODE = '23514';
    END IF;

    RETURN COALESCE(NEW, OLD);
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER trg_exam_questions_frozen
    BEFORE INSERT OR UPDATE OR DELETE ON exam_questions
    FOR EACH ROW EXECUTE FUNCTION forbid_frozen_exam_change();

CREATE TRIGGER trg_exam_options_frozen
    BEFORE INSERT OR UPDATE OR DELETE ON exam_question_options
    FOR EACH ROW EXECUTE FUNCTION forbid_frozen_exam_change();


-- 2. BR-07: منع الالتفاف على التجميد بإرجاع الامتحان المنشور/المؤرشف إلى مسودة أو تغيير مجموع درجاته
CREATE FUNCTION forbid_published_exam_unfreeze() RETURNS trigger AS $$
BEGIN
    IF OLD.status IN ('PUBLISHED', 'ARCHIVED') THEN
        IF NEW.status NOT IN ('PUBLISHED', 'ARCHIVED') THEN
            RAISE EXCEPTION 'published/archived exam % cannot be reverted to status %', OLD.id, NEW.status
                USING ERRCODE = '23514';
        END IF;
        IF NEW.total_marks IS DISTINCT FROM OLD.total_marks THEN
            RAISE EXCEPTION 'published/archived exam % total_marks is frozen', OLD.id
                USING ERRCODE = '23514';
        END IF;
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER trg_exam_unfreeze_forbidden
    BEFORE UPDATE ON exams
    FOR EACH ROW EXECUTE FUNCTION forbid_published_exam_unfreeze();


-- 3. ضبط جدول المحاولات لكثافة التحديثات أثناء الامتحان (الحفظ التلقائي JSONB)
-- fillfactor = 80 يترك 20% مساحة في كل صفحة لتنفيذ HOT Updates دون لمس الفهارس وتقليل الـ Bloat
-- autovacuum_vacuum_scale_factor = 0.02 يشغّل التنظيف التلقائي مبكراً عند 2% صفوف ميتة
ALTER TABLE exam_attempts SET (fillfactor = 80);
ALTER TABLE exam_attempts SET (autovacuum_vacuum_scale_factor = 0.02);
