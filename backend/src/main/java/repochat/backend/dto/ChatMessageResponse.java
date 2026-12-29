package repochat.backend.dto;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import repochat.backend.entity.MessageRole;
import repochat.backend.entity.ChatAnswerFeedbackRating;
import repochat.backend.entity.ChatAnswerFeedbackReason;

public record ChatMessageResponse(
        UUID id,
        MessageRole role,
        String content,
        List<CitationDto> citations,
        Instant createdAt,
        boolean noRelevantCode,
        UUID clientMessageId,
        ChatAnswerFeedbackRating answerFeedbackRating,
        ChatAnswerFeedbackReason answerFeedbackReason) {
}
