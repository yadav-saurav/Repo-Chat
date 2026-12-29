package repochat.backend.dto;

import java.time.Instant;

public record CitationFeedbackDto(
        String filePath,
        Integer startLine,
        Integer endLine,
        String commitSha,
        Instant flaggedAt,
        String answerExcerpt) {
}
