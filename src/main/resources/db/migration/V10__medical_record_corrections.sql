-- Medical records can be corrected (old versions are kept) or marked as entered in error, never overwritten or deleted.
-- The guard keeps this safe on an empty database, where Hibernate creates the tables afterwards.
DO $$
BEGIN
    IF to_regclass('medical_records') IS NOT NULL THEN
        ALTER TABLE medical_records
            ADD COLUMN version_number          INTEGER     NOT NULL DEFAULT 1,
            ADD COLUMN status                  VARCHAR(30) NOT NULL DEFAULT 'ACTIVE',
            ADD COLUMN corrected_at            TIMESTAMP WITH TIME ZONE,
            ADD COLUMN entered_in_error_at     TIMESTAMP WITH TIME ZONE,
            ADD COLUMN error_reason            VARCHAR(500),
            ADD COLUMN original_appointment_id UUID REFERENCES appointments (id),
            ADD CONSTRAINT medical_records_status_check CHECK (status IN ('ACTIVE', 'ENTERED_IN_ERROR'));

        CREATE TABLE medical_record_versions (
            id                UUID PRIMARY KEY,
            medical_record_id UUID                     NOT NULL REFERENCES medical_records (id),
            version_number    INTEGER                  NOT NULL,
            title             VARCHAR(255)             NOT NULL,
            type              VARCHAR(30)              NOT NULL,
            diagnosis         TEXT                     NOT NULL,
            description       TEXT                     NOT NULL,
            recommendations   TEXT                     NOT NULL,
            body_parts        JSONB                    NOT NULL,
            replaced_by       UUID                     NOT NULL REFERENCES users (id),
            replaced_at       TIMESTAMP WITH TIME ZONE NOT NULL,
            reason            VARCHAR(500)             NOT NULL,
            CONSTRAINT uk_medical_record_versions_number UNIQUE (medical_record_id, version_number),
            CONSTRAINT medical_record_versions_type_check CHECK (type IN (
                'VISIT', 'LAB_RESULT', 'PRESCRIPTION', 'VACCINATION', 'PROCEDURE', 'DIAGNOSIS', 'CLINICAL_NOTE'
            ))
        );
    END IF;
END $$;

ALTER TABLE IF EXISTS notifications DROP CONSTRAINT IF EXISTS notifications_notification_type_check;
ALTER TABLE IF EXISTS notifications ADD CONSTRAINT notifications_notification_type_check CHECK (notification_type IN (
    'NEW_MESSAGE',
    'APPOINTMENT_REQUESTED', 'APPOINTMENT_RESCHEDULED', 'APPOINTMENT_RESCHEDULED_BY_DOCTOR', 'APPOINTMENT_CONFIRMED',
    'APPOINTMENT_REJECTED', 'APPOINTMENT_CANCELLED', 'APPOINTMENT_REMINDER',
    'ATTACHMENT_SCAN_FAILED', 'MEDICAL_EXPORT_READY', 'MEDICAL_EXPORT_FAILED',
    'NEW_SIGN_IN',
    'MEDICAL_RECORD_CORRECTED', 'MEDICAL_RECORD_ENTERED_IN_ERROR'
));
