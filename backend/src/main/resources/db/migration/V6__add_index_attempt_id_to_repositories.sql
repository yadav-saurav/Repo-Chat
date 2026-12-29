ALTER TABLE repositories
    ADD COLUMN IF NOT EXISTS index_attempt_id UUID;
