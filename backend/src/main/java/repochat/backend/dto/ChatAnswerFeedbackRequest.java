package repochat.backend.dto;

import jakarta.validation.constraints.NotNull;
import repochat.backend.entity.ChatAnswerFeedbackRating;
import repochat.backend.entity.ChatAnswerFeedbackReason;

public record ChatAnswerFeedbackRequest(
        @NotNull ChatAnswerFeedbackRating rating,
        ChatAnswerFeedbackReason reason) {
}
