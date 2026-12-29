-- Sessions replace the plain list of refresh tokens, so they can be limited, checked and ended on the server.
-- Old tokens name no session and stop working: everyone signs in again once and registers their device again.
-- The guard keeps this safe on an empty database, where Hibernate creates the tables afterwards.
DO $$
BEGIN
    IF to_regclass('users') IS NOT NULL THEN
        CREATE TABLE user_sessions (
            id                  UUID PRIMARY KEY,
            user_id             UUID                     NOT NULL REFERENCES users (id),
            refresh_token_hash  VARCHAR(64)              NOT NULL,
            previous_token_hash VARCHAR(64),
            device_id           UUID,
            created_at          TIMESTAMP WITH TIME ZONE NOT NULL,
            refreshed_at        TIMESTAMP WITH TIME ZONE NOT NULL,
            expires_at          TIMESTAMP WITH TIME ZONE NOT NULL,
            ended_at            TIMESTAMP WITH TIME ZONE,
            end_reason          VARCHAR(40),
            CONSTRAINT user_sessions_end_reason_check CHECK (end_reason IN (
                'LOGOUT', 'SAME_DEVICE_LOGIN', 'SESSION_LIMIT', 'TOKEN_REUSED', 'PASSWORD_CHANGED', 'APPROVAL_WITHDRAWN'
            ))
        );
        CREATE INDEX idx_user_sessions_user ON user_sessions (user_id);
        DROP TABLE IF EXISTS refresh_tokens;
    END IF;

    IF to_regclass('device_tokens') IS NOT NULL THEN
        DELETE FROM device_tokens;
        ALTER TABLE device_tokens ADD COLUMN session_id UUID NOT NULL;
        CREATE INDEX idx_device_tokens_session ON device_tokens (session_id);
    END IF;

    IF to_regclass('audit_logs') IS NOT NULL THEN
        ALTER TABLE audit_logs DROP CONSTRAINT IF EXISTS audit_logs_action_check;
        ALTER TABLE audit_logs ADD CONSTRAINT audit_logs_action_check CHECK (action IN (
            'CREATE', 'READ', 'UPDATE', 'DELETE',
            'ACCESS_GRANTED', 'ACCESS_REVOKED',
            'LOGIN', 'LOGOUT',
            'PASSWORD_RESET_REQUESTED', 'PASSWORD_RESET_CODE_CHECK', 'PASSWORD_RESET', 'PASSWORD_CHANGED',
            'PROFILE_UPDATED', 'TERMS_ACCEPTED',
            'REGISTERED', 'EMAIL_VERIFIED', 'SESSION_REFRESH', 'SESSION_REVOKED',
            'NOTIFICATIONS_LIST', 'NOTIFICATION_READ', 'NOTIFICATIONS_READ_ALL',
            'EXPORT_REQUESTED', 'EXPORT_DOWNLOADED'
        ));
    END IF;
END $$;
