ALTER TABLE IF EXISTS export_jobs DROP CONSTRAINT IF EXISTS export_jobs_status_check;
ALTER TABLE IF EXISTS export_jobs ADD CONSTRAINT export_jobs_status_check CHECK (status IN (
    'PENDING', 'READY', 'FAILED', 'EXPIRED', 'REPLACED', 'DELETED'
));
