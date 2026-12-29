CREATE INDEX IF NOT EXISTS idx_chat_messages_session_created_id
    ON chat_messages (session_id, created_at DESC, id DESC);

CREATE INDEX IF NOT EXISTS idx_chat_messages_created_at
    ON chat_messages (created_at);
