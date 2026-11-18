-- =====================================================================
-- V004: الأسئلة والامتحانات والمحاولات والتصحيح (assessment + grading)
-- المرجع: final.pdf (ص 139–141) + DATA_DICTIONARY.md + DB-002
-- فكرة أساسية: الامتحان يحتفظ بنسخة ثابتة Snapshot من الأسئلة (BR-07)
-- تجميد الامتحان المنشور بالـ Trigger يأتي في V006 (DB-009)، وليس هنا.
-- =====================================================================

-- مفاتيح فريدة مساعدة (إضافية فقط، لا تعدّل V002) تتيح مفاتيح أجنبية مركبة تمنع تداخل الأساتذة:
--   exams (course_id, teacher_id) -> courses (id, teacher_id)
--   exams (lesson_id, course_id)  -> lessons (id, course_id)
ALTER TABLE courses ADD CONSTRAINT ux_course_id_teacher UNIQUE (id, teacher_id);
ALTER TABLE lessons ADD CONSTRAINT ux_lesson_id_course  UNIQUE (id, course_id);


-- 1. بنك الأسئلة القابل للتعديل (مصدر نسخ الامتحانات)
CREATE TABLE questions (
    id              UUID            PRIMARY KEY DEFAULT uuidv7(),
    teacher_id      UUID            NOT NULL REFERENCES teacher_profiles (user_id),
    type            VARCHAR(20)     NOT NULL
        CONSTRAINT ck_question_type CHECK (type IN ('MCQ_SINGLE','MCQ_MULTI','TRUE_FALSE','ESSAY')),
    text            TEXT            NOT NULL,
    image_key       VARCHAR(300),
    marks           NUMERIC(6,2)    NOT NULL
        CONSTRAINT ck_question_marks CHECK (marks > 0),
    explanation     TEXT,
    topic           VARCHAR(100),
    status          VARCHAR(10)     NOT NULL DEFAULT 'ACTIVE'
        CONSTRAINT ck_question_status CHECK (status IN ('ACTIVE','ARCHIVED')),
    created_by      UUID            NOT NULL REFERENCES users (id),
    created_at      TIMESTAMPTZ     NOT NULL DEFAULT now(),
    updated_at      TIMESTAMPTZ     NOT NULL DEFAULT now()
);

CREATE INDEX ix_questions_teacher ON questions (teacher_id, topic) WHERE status = 'ACTIVE';


CREATE TABLE question_options (
    id              BIGINT          GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    question_id     UUID            NOT NULL REFERENCES questions (id) ON DELETE CASCADE,
    text            TEXT            NOT NULL,
    is_correct      BOOLEAN         NOT NULL DEFAULT FALSE,
    sort_order      INT             NOT NULL DEFAULT 0
);

CREATE INDEX ix_qoptions_question ON question_options (question_id, sort_order);


-- 2. الامتحانات والواجبات
-- D-008: القيمة الافتراضية لسياسة عرض النتيجة في MVP هي IMMEDIATE (المرجع كان AFTER_CLOSE) - راجع DECISION_LOG D-015
CREATE TABLE exams (
    id                  UUID            PRIMARY KEY DEFAULT uuidv7(),
    teacher_id          UUID            NOT NULL REFERENCES teacher_profiles (user_id),
    course_id           UUID            NOT NULL,
    lesson_id           UUID,
    kind                VARCHAR(10)     NOT NULL
        CONSTRAINT ck_exam_kind CHECK (kind IN ('HOMEWORK','EXAM')),
    title               VARCHAR(200)    NOT NULL,
    instructions        TEXT,
    starts_at           TIMESTAMPTZ,
    ends_at             TIMESTAMPTZ,
    duration_min        INT
        CONSTRAINT ck_exam_duration CHECK (duration_min IS NULL OR duration_min > 0),
    max_attempts        INT             NOT NULL DEFAULT 1
        CONSTRAINT ck_exam_max_attempts CHECK (max_attempts BETWEEN 1 AND 20),
    result_policy       VARCHAR(15)     NOT NULL DEFAULT 'IMMEDIATE'
        CONSTRAINT ck_exam_result_policy CHECK (result_policy IN ('IMMEDIATE','AFTER_CLOSE','MANUAL')),
    shuffle_questions   BOOLEAN         NOT NULL DEFAULT FALSE,
    total_marks         NUMERIC(7,2)    NOT NULL DEFAULT 0
        CONSTRAINT ck_exam_total_marks CHECK (total_marks >= 0),
    status              VARCHAR(20)     NOT NULL DEFAULT 'DRAFT'
        CONSTRAINT ck_exam_status CHECK (status IN ('DRAFT','PENDING_REVIEW','REJECTED','PUBLISHED','ARCHIVED')),
    results_released_at TIMESTAMPTZ,
    created_by          UUID            NOT NULL REFERENCES users (id),
    approved_by         UUID            REFERENCES users (id),
    review_note         TEXT,
    created_at          TIMESTAMPTZ     NOT NULL DEFAULT now(),
    updated_at          TIMESTAMPTZ     NOT NULL DEFAULT now(),
    version             BIGINT          NOT NULL DEFAULT 0,
    CONSTRAINT ck_exam_window CHECK (starts_at IS NULL OR ends_at IS NULL OR ends_at > starts_at),
    -- BR-06: الامتحان يحتاج نافذة ومدة
    CONSTRAINT ck_exam_needs_window CHECK (
        kind <> 'EXAM' OR (starts_at IS NOT NULL AND ends_at IS NOT NULL AND duration_min IS NOT NULL)
    ),
    -- BR-02: لا نشر بدون موافق
    CONSTRAINT ck_exam_published CHECK (status <> 'PUBLISHED' OR approved_by IS NOT NULL),
    -- عزل الأستاذ: الكورس يجب أن يكون مملوكاً لنفس أستاذ الامتحان
    CONSTRAINT fk_exam_course_teacher FOREIGN KEY (course_id, teacher_id)
        REFERENCES courses (id, teacher_id),
    -- الدرس (إن وُجد) يجب أن يتبع نفس الكورس
    CONSTRAINT fk_exam_lesson_course FOREIGN KEY (lesson_id, course_id)
        REFERENCES lessons (id, course_id)
);

CREATE INDEX ix_exams_course ON exams (course_id, status);
CREATE INDEX ix_exams_lesson ON exams (lesson_id) WHERE lesson_id IS NOT NULL;
CREATE INDEX ix_exams_window ON exams (starts_at, ends_at) WHERE status = 'PUBLISHED';


-- 3. النسخة الثابتة لأسئلة الامتحان (BR-07)
-- source_question_id مرجع بلا FK عمداً حتى لا يمنع تعديل/أرشفة سؤال البنك
CREATE TABLE exam_questions (
    id                  BIGINT          GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    exam_id             UUID            NOT NULL REFERENCES exams (id) ON DELETE CASCADE,
    source_question_id  UUID,
    type                VARCHAR(20)     NOT NULL
        CONSTRAINT ck_examq_type CHECK (type IN ('MCQ_SINGLE','MCQ_MULTI','TRUE_FALSE','ESSAY')),
    text                TEXT            NOT NULL,
    image_key           VARCHAR(300),
    marks               NUMERIC(6,2)    NOT NULL
        CONSTRAINT ck_examq_marks CHECK (marks > 0),
    explanation         TEXT,
    sort_order          INT             NOT NULL DEFAULT 0
);

CREATE INDEX ix_examq_exam ON exam_questions (exam_id, sort_order);


CREATE TABLE exam_question_options (
    id                  BIGINT          GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    exam_question_id    BIGINT          NOT NULL REFERENCES exam_questions (id) ON DELETE CASCADE,
    text                TEXT            NOT NULL,
    is_correct          BOOLEAN         NOT NULL DEFAULT FALSE,
    sort_order          INT             NOT NULL DEFAULT 0
);

CREATE INDEX ix_examopt_question ON exam_question_options (exam_question_id, sort_order);


-- 4. محاولات الامتحان - قلب النظام
-- D-014: submit_reason يدعم DISCONNECT_TIMEOUT، و last_seen_at لحساب مهلة الانقطاع 60 ثانية - راجع DECISION_LOG D-016
CREATE TABLE exam_attempts (
    id              UUID            PRIMARY KEY DEFAULT uuidv7(),
    exam_id         UUID            NOT NULL REFERENCES exams (id),
    student_id      UUID            NOT NULL REFERENCES users (id),
    attempt_no      INT             NOT NULL
        CONSTRAINT ck_attempt_no_positive CHECK (attempt_no >= 1),
    status          VARCHAR(20)     NOT NULL DEFAULT 'IN_PROGRESS'
        CONSTRAINT ck_attempt_status CHECK (status IN ('IN_PROGRESS','PENDING_MANUAL','GRADED')),
    submit_reason   VARCHAR(20)
        CONSTRAINT ck_attempt_submit_reason CHECK (submit_reason IN ('STUDENT','TIMEOUT','DISCONNECT_TIMEOUT')),
    started_at      TIMESTAMPTZ     NOT NULL DEFAULT now(),
    deadline_at     TIMESTAMPTZ     NOT NULL,
    last_seen_at    TIMESTAMPTZ     NOT NULL DEFAULT now(),
    submitted_at    TIMESTAMPTZ,
    answers_draft   JSONB           NOT NULL DEFAULT '{}'::jsonb,   -- {"<examQuestionId>": {"o":[..],"t":"..."}}
    auto_score      NUMERIC(7,2),
    manual_score    NUMERIC(7,2),
    final_score     NUMERIC(7,2),
    version         BIGINT          NOT NULL DEFAULT 0,
    CONSTRAINT ux_attempt_no UNIQUE (exam_id, student_id, attempt_no),
    CONSTRAINT ck_attempt_submitted CHECK (
        status = 'IN_PROGRESS' OR (submitted_at IS NOT NULL AND submit_reason IS NOT NULL)
    )
);

-- BR-08: محاولة جارية واحدة فقط لكل طالب في كل امتحان - على مستوى القاعدة
CREATE UNIQUE INDEX ux_attempt_one_active ON exam_attempts (exam_id, student_id) WHERE status = 'IN_PROGRESS';
-- لمهمة التسليم الآلي (تفحص الجارية فقط)
CREATE INDEX ix_attempt_deadline ON exam_attempts (deadline_at) WHERE status = 'IN_PROGRESS';
-- لقائمة التصحيح اليدوي
CREATE INDEX ix_attempt_grading ON exam_attempts (exam_id, submitted_at) WHERE status = 'PENDING_MANUAL';
CREATE INDEX ix_attempt_student ON exam_attempts (student_id, started_at DESC);


-- 5. إجابات منظمة تُنشأ عند التسليم فقط
CREATE TABLE attempt_answers (
    id                  BIGINT          GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    attempt_id          UUID            NOT NULL REFERENCES exam_attempts (id) ON DELETE CASCADE,
    exam_question_id    BIGINT          NOT NULL REFERENCES exam_questions (id),
    selected_option_ids BIGINT[]        NOT NULL DEFAULT '{}',
    answer_text         TEXT,
    answer_image_key    VARCHAR(300),
    is_correct          BOOLEAN,                                    -- NULL للمقالي حتى يُصحَّح
    score               NUMERIC(6,2),
    graded_by           UUID            REFERENCES users (id),
    graded_at           TIMESTAMPTZ,
    feedback            TEXT,
    CONSTRAINT ux_answer UNIQUE (attempt_id, exam_question_id),
    CONSTRAINT ck_answer_score CHECK (score IS NULL OR score >= 0)
);

CREATE INDEX ix_answers_ungraded ON attempt_answers (attempt_id) WHERE score IS NULL;
