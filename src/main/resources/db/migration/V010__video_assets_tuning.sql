-- V010: Video assets lifecycle tuning, stale reconciliation index, and failure tracking (MED-003, MED-004)

-- 1. Track update timestamp for video assets reconciliation and auditing
ALTER TABLE video_assets
    ADD COLUMN IF NOT EXISTS updated_at TIMESTAMPTZ NOT NULL DEFAULT now();

-- 2. Track optional failure reason when transcode fails
ALTER TABLE video_assets
    ADD COLUMN IF NOT EXISTS failure_reason TEXT;

-- 3. Optimized index for safety net reconciliation of pending transcode jobs
CREATE INDEX IF NOT EXISTS ix_video_assets_stale_reconciliation
    ON video_assets (status, created_at)
    WHERE status IN ('UPLOADING', 'PROCESSING');

-- 4. Direct index on provider_video_id for fast webhook callback routing
CREATE INDEX IF NOT EXISTS ix_video_assets_provider_video_id
    ON video_assets (provider_video_id);
