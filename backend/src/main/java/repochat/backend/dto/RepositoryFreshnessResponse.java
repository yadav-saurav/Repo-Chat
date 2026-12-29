package repochat.backend.dto;

import java.time.Instant;

public record RepositoryFreshnessResponse(
        String indexedCommitSha,
        String currentCommitSha,
        boolean upToDate,
        Instant checkedAt) {
}
