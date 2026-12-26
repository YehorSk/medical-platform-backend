-- Giving and revoking doctor access get their own actions and a reference to the doctor.
-- Before, both were UPDATE and the doctor was only named by ID in the detail text.
-- The guard keeps this safe on an empty database, where Hibernate creates the table afterwards.
DO $$
BEGIN
    IF to_regclass('audit_logs') IS NOT NULL THEN
        ALTER TABLE audit_logs ADD COLUMN IF NOT EXISTS target_user_id UUID REFERENCES users (id);

        ALTER TABLE audit_logs DROP CONSTRAINT IF EXISTS audit_logs_action_check;
        ALTER TABLE audit_logs ADD CONSTRAINT audit_logs_action_check CHECK (action IN (
            'CREATE', 'READ', 'UPDATE', 'DELETE',
            'ACCESS_GRANTED', 'ACCESS_REVOKED',
            'LOGIN', 'LOGOUT',
            'PASSWORD_RESET_REQUESTED', 'PASSWORD_RESET_CODE_CHECK', 'PASSWORD_RESET', 'PASSWORD_CHANGED',
            'PROFILE_UPDATED', 'TERMS_ACCEPTED',
            'REGISTERED', 'EMAIL_VERIFIED', 'SESSION_REFRESH',
            'NOTIFICATIONS_LIST', 'NOTIFICATION_READ', 'NOTIFICATIONS_READ_ALL',
            'EXPORT_REQUESTED', 'EXPORT_DOWNLOADED'
        ));

        -- The subject is set too: rows from before that column have none
        UPDATE audit_logs a
        SET action = CASE WHEN a.detail LIKE 'Gave%' THEN 'ACCESS_GRANTED' ELSE 'ACCESS_REVOKED' END,
            subject = 'DOCTOR_ACCESS',
            target_user_id = (SELECT u.id FROM users u WHERE u.id::text = right(a.detail, 36))
        WHERE a.action = 'UPDATE'
          AND a.detail ~ '^(Gave access to|Revoked access of) doctor [0-9a-f-]{36}$';

        UPDATE audit_logs
        SET action = 'ACCESS_REVOKED', subject = 'DOCTOR_ACCESS'
        WHERE action = 'UPDATE'
          AND detail ~ '^Attempted to revoke access [0-9a-f-]{36} of another patient$';
    END IF;
END $$;
