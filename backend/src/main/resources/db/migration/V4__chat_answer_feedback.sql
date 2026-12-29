ALTER TABLE chat_messages
    ADD COLUMN answer_feedback_rating VARCHAR(20),
    ADD COLUMN answer_feedback_reason VARCHAR(40);
