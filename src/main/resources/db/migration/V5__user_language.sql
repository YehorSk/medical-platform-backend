-- The Ukrainian language was stored as AU by mistake; the code is now UA.
-- The guard keeps this safe on an empty database, where Hibernate creates the table afterwards.
DO $$
BEGIN
    IF EXISTS (
        SELECT 1 FROM information_schema.columns
        WHERE table_schema = current_schema() AND table_name = 'users' AND column_name = 'lang'
    ) THEN
        ALTER TABLE users DROP CONSTRAINT IF EXISTS users_lang_check;
        UPDATE users SET lang = 'UA' WHERE lang = 'AU';
        UPDATE users SET lang = 'EN' WHERE lang IS NULL;
        ALTER TABLE users ALTER COLUMN lang SET NOT NULL;
        ALTER TABLE users ADD CONSTRAINT users_lang_check CHECK (lang IN ('EN', 'SK', 'UA', 'RU'));
    END IF;
END $$;
