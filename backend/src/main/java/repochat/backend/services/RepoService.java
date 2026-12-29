package repochat.backend.services;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import repochat.backend.dto.IndexStatusResponse;
import repochat.backend.dto.RepositoryFreshnessResponse;
import repochat.backend.dto.RepositoryResponse;
import repochat.backend.entity.IndexStatus;
import repochat.backend.entity.Repository;
import repochat.backend.entity.User;
import repochat.backend.exceptions.BadRequestException;
import repochat.backend.exceptions.NotFoundException;
import repochat.backend.repository.RepositoryRepository;
import repochat.backend.repository.IndexingJobRepository;
import repochat.backend.entity.IndexingJobStatus;
import repochat.backend.services.github.GithubApiClient;
import repochat.backend.services.indexing.IndexingActivityRegistry;
import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class RepoService {
    private final RepositoryRepository repositoryRepository;
    private final IndexingJobRepository indexingJobRepository;
    private final UserService userService;
    private final GithubApiClient gitHubApiClient;
    private final IndexingActivityRegistry indexingActivityRegistry;

    @Value("${app.indexing.stale-after-seconds:300}")
    private long indexingStaleAfterSeconds;

    @Transactional
    public List<RepositoryResponse> syncAndListRepos(UUID userId) {
        User user = userService.requiredById(userId);
        String token = userService.decryptAccessToken(user);
        List<Map<String, Object>> remoteRepos = gitHubApiClient.listUserRepos(token);

        List<Repository> saved = new ArrayList<>();

          for (Map<String, Object> remote : remoteRepos) {
            Long githubRepoId = toLong(remote.get("id"));
            Repository repo = repositoryRepository
                    .findByUserIdAndGithubRepoId(userId, githubRepoId)
                    .orElseGet(Repository::new);

            String fullName = String.valueOf(remote.get("full_name"));
            String[] parts = fullName.split("/", 2);

            repo.setUserId(userId);
            repo.setGithubRepoId(githubRepoId);
            repo.setOwner(parts.length > 0 ? parts[0] : String.valueOf(remote.get("owner")));
            repo.setName(parts.length > 1 ? parts[1] : String.valueOf(remote.get("name")));
            repo.setFullName(fullName);
            repo.setPrivate(Boolean.TRUE.equals(remote.get("private")));
            repo.setDefaultBranch(remote.get("default_branch") != null
                    ? String.valueOf(remote.get("default_branch"))
                    : "main");
            repo.setLanguage(remote.get("language") != null ? String.valueOf(remote.get("language")) : null);
            repo.setHtmlUrl(remote.get("html_url") != null ? String.valueOf(remote.get("html_url")) : null);
            repo.setDescription(remote.get("description") != null ? String.valueOf(remote.get("description")) : null);
            repo.setUpdatedAt(Instant.now());
            if (repo.getOwner() == null || repo.getOwner().isBlank()) {
                Object ownerObj = remote.get("owner");
                if (ownerObj instanceof Map<?, ?> ownerMap && ownerMap.get("login") != null) {
                    repo.setOwner(String.valueOf(ownerMap.get("login")));
                }
            }
            saved.add(repositoryRepository.save(repo));
        }
    
         return saved.stream()
                .sorted((a, b) -> a.getFullName().compareToIgnoreCase(b.getFullName()))
                .map(this::toResponse)
                .toList();
    }

    
    @Transactional(readOnly = true)
    public List<RepositoryResponse> listStored(UUID userId) {
        return repositoryRepository.findByUserIdOrderByFullNameAsc(userId).stream()
                .map(this::toResponse)
                .toList();
    }
    
    @Transactional(readOnly = true)
    public Repository requireOwned(UUID repoId, UUID userId) {
        return repositoryRepository.findByIdAndUserId(repoId, userId)
                .orElseThrow(() -> new NotFoundException("Repository not found"));
    }

    
    @Transactional(readOnly = true)
    public IndexStatusResponse status(UUID repoId, UUID userId) {
        Repository repo = requireOwned(repoId, userId);
        return new IndexStatusResponse(
                repo.getId(),
                repo.getIndexStatus(),
                repo.getFilesTotal(),
                repo.getFilesProcessed(),
                repo.getChunkCount(),
                repo.getIndexedAt(),
                repo.getIndexStartedAt(),
                repo.getIndexProgressUpdatedAt(),
                repo.getErrorMessage());
    }

    public RepositoryFreshnessResponse checkFreshness(UUID repoId, UUID userId) {
        Repository repo = requireOwned(repoId, userId);
        if (repo.getIndexedCommitSha() == null || repo.getIndexedCommitSha().isBlank()) {
            throw new BadRequestException("Repository has no completed index to compare.");
        }

        User user = userService.requiredById(userId);
        String token = userService.decryptAccessToken(user);
        Map<String, Object> commit = gitHubApiClient.getCommit(
                token, repo.getOwner(), repo.getName(), repo.getDefaultBranch());
        Object commitShaValue = commit == null ? null : commit.get("sha");
        if (!(commitShaValue instanceof String currentCommitSha) || currentCommitSha.isBlank()) {
            throw new IllegalStateException("GitHub did not return the current default-branch commit SHA.");
        }

        return new RepositoryFreshnessResponse(
                repo.getIndexedCommitSha(),
                currentCommitSha,
                repo.getIndexedCommitSha().equalsIgnoreCase(currentCommitSha),
                Instant.now());
    }

     public RepositoryResponse toResponse(Repository repo) {
        return new RepositoryResponse(
                repo.getId(),
                repo.getGithubRepoId(),
                repo.getOwner(),
                repo.getName(),
                repo.getFullName(),
                repo.isPrivate(),
                repo.getDefaultBranch(),
                repo.getLanguage(),
                repo.getHtmlUrl(),
                repo.getDescription(),
                repo.getIndexStatus(),
                repo.getIndexedAt(),
                repo.getIndexedCommitSha(),
                repo.getIndexStartedAt(),
                repo.getIndexProgressUpdatedAt(),
                repo.getChunkCount(),
                repo.getFilesTotal(),
                repo.getFilesProcessed(),
                repo.getErrorMessage(),
                repo.getIndexStatus() == IndexStatus.INDEXING
                        && Boolean.TRUE.equals(repo.getRetryRequiresRebuild()),
                isRetryAvailable(repo));
    }

    private boolean isRetryAvailable(Repository repo) {
        if (repo.getIndexStatus() == IndexStatus.FAILED) {
            return true;
        }
        if (repo.getIndexStatus() != IndexStatus.INDEXING) {
            return false;
        }
        if (indexingActivityRegistry.isActive(repo.getId())) {
            return false;
        }
        if (repo.getIndexAttemptId() != null) {
            var job = indexingJobRepository.findById(repo.getIndexAttemptId()).orElse(null);
            if (job != null && (job.getStatus() == IndexingJobStatus.QUEUED
                    || (job.getStatus() == IndexingJobStatus.RUNNING
                            && job.getLeaseUntil() != null
                            && job.getLeaseUntil().isAfter(Instant.now())))) {
                return false;
            }
        }
        Instant lastProgress = repo.getIndexProgressUpdatedAt() != null
                ? repo.getIndexProgressUpdatedAt()
                : repo.getIndexStartedAt();
        return lastProgress == null
                || !lastProgress.plusSeconds(Math.max(1, indexingStaleAfterSeconds)).isAfter(Instant.now());
    }

    private static Long toLong(Object value) {
        if (value instanceof Number number) {
            return number.longValue();
        }
        return Long.parseLong(String.valueOf(value));
    }
}
