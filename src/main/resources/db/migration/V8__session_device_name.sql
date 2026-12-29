-- Sessions are no longer limited; users see a list of them instead and need a name to tell their devices apart.
-- The guard keeps this safe on an empty database, where Hibernate creates the table afterwards.
DO $$
BEGIN
    IF to_regclass('user_sessions') IS NOT NULL THEN
        ALTER TABLE user_sessions ADD COLUMN device_name VARCHAR(100);
    END IF;
END $$;
