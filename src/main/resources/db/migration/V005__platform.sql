-- =====================================================================
-- V005: مراجعة المحتوى والإشعارات والتدقيق وقفل المهام (review + notification + audit + shedlock)
-- المرجع: final.pdf (ص 44، ص 48، ص 141–142) + DATA_DICTIONARY.md (DB-001) + DB-002
-- المحرك: PostgreSQL 18 (BIGINT GENERATED ALWAYS AS IDENTITY + INET + JSONB)
-- =====================================================================

-- 1. سجل حركات مراجعة واعتماد المحتوى (review)
-- يسجل كل خطوة في دورة الموافقة (إرسال، موافقة، رفض، نشر، أرشفة، استعادة) لنمط Pull Request Review (BR-02)
CREATE TABLE content_reviews (
    id              BIGINT          GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    entity_type     VARCHAR(10)     NOT NULL
        CONSTRAINT ck_review_entity_type CHECK (entity_type IN ('COURSE','LESSON','EXAM','PATH')),
    entity_id       UUID            NOT NULL,
    action          VARCHAR(10)     NOT NULL
        CONSTRAINT ck_review_action CHECK (action IN ('SUBMIT','APPROVE','REJECT','PUBLISH','ARCHIVE','RESTORE')),
    actor_id        UUID            NOT NULL REFERENCES users (id),
    note            TEXT,
    created_at      TIMESTAMPTZ     NOT NULL DEFAULT now()
);

CREATE INDEX ix_reviews_entity ON content_reviews (entity_type, entity_id, created_at DESC);


-- 2. الإشعارات الداخلية للمستخدمين (notification)
-- ON DELETE CASCADE لدعم المسح الفوري عند حذف حساب الطالب (D-012)
CREATE TABLE notifications (
    id              BIGINT          GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    user_id         UUID            NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    type            VARCHAR(40)     NOT NULL,
    title           VARCHAR(200)    NOT NULL,
    body            TEXT,
    payload         JSONB           NOT NULL DEFAULT '{}'::jsonb,
    read_at         TIMESTAMPTZ,
    created_at      TIMESTAMPTZ     NOT NULL DEFAULT now()
);

CREATE INDEX ix_notif_user   ON notifications (user_id, created_at DESC);
CREATE INDEX ix_notif_unread ON notifications (user_id) WHERE read_at IS NULL;


-- 3. سجل التدقيق الأمني والإداري للأحداث الحساسة — Append-Only صارم (audit)
-- يسجل: تعديل درجة بعد النشر (BR-12)، إعادة تعيين جهاز، إيقاف حساب، توليد أكواد، قرارات الإدارة والدعم (A-03)
CREATE TABLE audit_log (
    id              BIGINT          GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    actor_id        UUID,
    actor_role      VARCHAR(20),
    action          VARCHAR(60)     NOT NULL,
    entity_type     VARCHAR(40),
    entity_id       VARCHAR(64),
    ip              INET,
    meta            JSONB           NOT NULL DEFAULT '{}'::jsonb,
    created_at      TIMESTAMPTZ     NOT NULL DEFAULT now()
);

CREATE INDEX ix_audit_actor  ON audit_log (actor_id, created_at DESC);
CREATE INDEX ix_audit_entity ON audit_log (entity_type, entity_id, created_at DESC);

-- حماية Append-Only على مستوى قاعدة البيانات (Defense in Depth) إلى جانب تقييد صلاحيات مستخدم التطبيق
CREATE FUNCTION forbid_audit_log_mutation() RETURNS trigger AS $$
BEGIN
    RAISE EXCEPTION 'audit_log is strictly append-only; % operation is forbidden', TG_OP
        USING ERRCODE = '42501';
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER trg_audit_log_append_only
    BEFORE UPDATE OR DELETE ON audit_log
    FOR EACH ROW EXECUTE FUNCTION forbid_audit_log_mutation();


-- 4. جدول ShedLock لمنع تشغيل المهام المجدولة (التسليم الآلي، التنظيف) في أكثر من نسخة تطبيق بالتزامن
CREATE TABLE shedlock (
    name            VARCHAR(64)     NOT NULL PRIMARY KEY,
    lock_until      TIMESTAMP(3)    NOT NULL,
    locked_at       TIMESTAMP(3)    NOT NULL,
    locked_by       VARCHAR(255)    NOT NULL
);
