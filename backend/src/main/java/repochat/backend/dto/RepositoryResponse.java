package repochat.backend.dto;

import java.time.Instant;
import java.util.UUID;

import com.fasterxml.jackson.annotation.JsonProperty;

import repochat.backend.entity.IndexStatus;

public record RepositoryResponse(
        UUID id,
        Long githubRepoId,
        String owner,
        String name,
        String fullName,
        @JsonProperty("isPrivate") boolean isPrivate,
        String defaultBranch,
        String language,
        String htmlUrl,
        String description,
        IndexStatus indexStatus,
        Instant indexedAt,
        String indexedCommitSha,
        Instant indexStartedAt,
        Instant indexProgressUpdatedAt,
        int chunkCount,
        int filesTotal,
        int filesProcessed,
        String errorMessage,
        boolean rebuildingIndex,
        boolean indexRetryAvailable) {
}