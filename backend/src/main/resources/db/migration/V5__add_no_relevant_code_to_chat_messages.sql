ALTER TABLE chat_messages
    ADD COLUMN IF NOT EXISTS no_relevant_code BOOLEAN;
