ALTER TABLE repositories
    ADD COLUMN IF NOT EXISTS index_progress_updated_at TIMESTAMP WITH TIME ZONE;
