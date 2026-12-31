DO $$
DECLARE
    old_constraint TEXT;
BEGIN
    IF to_regclass('appointments') IS NOT NULL THEN
        FOR old_constraint IN
            SELECT c.conname
            FROM pg_constraint c
            WHERE c.conrelid = to_regclass('appointments')
              AND c.contype = 'u'
              AND (
                  SELECT array_agg(a.attname::text ORDER BY a.attname::text)
                  FROM pg_attribute a
                  WHERE a.attrelid = c.conrelid AND a.attnum = ANY (c.conkey)
              ) = ARRAY ['date_time', 'doctor_id']
        LOOP
            EXECUTE format('ALTER TABLE appointments DROP CONSTRAINT %I', old_constraint);
        END LOOP;

        ALTER TABLE appointments
            ADD COLUMN holds_slot BOOLEAN GENERATED ALWAYS AS (
                CASE WHEN status IN ('CANCELLED', 'REJECTED') THEN NULL ELSE TRUE END
            ) STORED,
            ADD CONSTRAINT uk_appointments_held_slot UNIQUE (doctor_id, date_time, holds_slot);
    END IF;
END $$;
