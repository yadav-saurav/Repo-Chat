package repochat.backend.services.indexing;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CancellationException;

import org.springframework.stereotype.Service;
import org.springframework.ai.document.Document;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.transaction.annotation.Transactional;

import repochat.backend.entity.IndexStatus;
import repochat.backend.entity.IndexingJob;
import repochat.backend.entity.IndexingJobStatus;
import repochat.backend.entity.Repository;
import repochat.backend.exceptions.BadRequestException;
import repochat.backend.exceptions.NotFoundException;
import repochat.backend.repository.RepositoryRepository;
import repochat.backend.repository.IndexingJobRepository;
import repochat.backend.services.UserService;
import repochat.backend.services.github.GitHubRateLimiter;
import repochat.backend.services.github.GithubApiClient;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;


@Service
@RequiredArgsConstructor
@Slf4j
public class IndexingService {
    private static final int INDEX_VERSION = 2;
    private static final int VECTOR_BATCH_SIZE = 32;
    private static final int PROGRESS_EVERY_N_FILES = 5;

    private final RepositoryRepository repositoryRepository;
    private final UserService userService;
    private final GithubApiClient gitHubApiClient;
    private final CodeFileFilter fileFilter;
    private final CodeChunker codeChunker;
    private final GitHubRateLimiter rateLimiter;
    private final IndexingActivityRegistry indexingActivityRegistry;
    private final IndexingAttemptWriter indexingAttemptWriter;
    private final IndexingJobRepository indexingJobRepository;

    @Value("${app.indexing.max-file-bytes:102400}")
    private long maxFileBytes;

    @Value("${app.indexing.stale-after-seconds:300}")
    private long indexingStaleAfterSeconds;

    @Transactional
    public Repository startIndexing(UUID repoId, UUID userId) {
        Repository repo = repositoryRepository.findByIdAndUserIdForUpdate(repoId, userId)
                .orElseThrow(() -> new NotFoundException("Repository not found"));

        if (indexingActivityRegistry.isActive(repoId) || hasPendingOrLeasedJob(repo.getIndexAttemptId(), Instant.now())) {
            throw new BadRequestException("Repository is already being indexed");
        }

        boolean retryingStaleIndex = repo.getIndexStatus() == IndexStatus.INDEXING;
        if (retryingStaleIndex && !isIndexingStale(repo, Instant.now())) {
            throw new BadRequestException("Repository is still making indexing progress");
        }

        boolean retryingFailedIndex = repo.getIndexStatus() == IndexStatus.FAILED;
        boolean retryingInterruptedIndex = retryingFailedIndex || retryingStaleIndex;
        Instant startedAt = Instant.now();
        if (retryingInterruptedIndex && repo.getIndexAttemptId() != null) {
            indexingJobRepository.findById(repo.getIndexAttemptId()).ifPresent(previousJob -> {
                previousJob.setStatus(IndexingJobStatus.FAILED);
                previousJob.setErrorMessage("Superseded by a new indexing attempt.");
                previousJob.setWorkerId(null);
                previousJob.setLeaseUntil(null);
                previousJob.setUpdatedAt(startedAt);
                indexingJobRepository.save(previousJob);
            });
        }
        UUID attemptId = UUID.randomUUID();
        repo.setIndexStatus(IndexStatus.INDEXING);
        repo.setRetryRequiresRebuild(retryingInterruptedIndex);
        repo.setIndexAttemptId(attemptId);
        repo.setErrorMessage(null);
        repo.setIndexStartedAt(startedAt);
        repo.setIndexProgressUpdatedAt(startedAt);
        if (retryingInterruptedIndex) {
            repo.setFilesTotal(0);
            repo.setFilesProcessed(0);
            repo.setChunkCount(0);
        }
        repo.setUpdatedAt(startedAt);
        Repository saved = repositoryRepository.save(repo);
        indexingJobRepository.save(IndexingJob.queued(attemptId, repoId, userId, startedAt));
        return saved;
    }

    public void processAttempt(UUID repoId, UUID userId, UUID attemptId) {
        try {
            doIndex(repoId, userId, attemptId);
        } catch (CancellationException ex) {
            log.info("Indexing attempt {} for repo {} was superseded", attemptId, repoId);
        } catch (RuntimeException ex) {
            log.error("Indexing failed for repo {}", repoId, ex);
            indexingActivityRegistry.finish(repoId, attemptId);
            markFailed(repoId, attemptId, ex.getMessage());
        } finally {
            indexingActivityRegistry.finish(repoId, attemptId);
        }
    }


    private void doIndex(UUID repoId, UUID userId, UUID attemptId) {
        Repository repo = repositoryRepository.findById(repoId)
                .orElseThrow(() -> new NotFoundException("Repository not found"));
        ensureCurrentAttempt(repoId, attemptId);
        String token = userService.decryptAccessToken(userService.requiredById(userId));

        Map<String, Object> commit = gitHubApiClient.getCommit(
                token, repo.getOwner(), repo.getName(), repo.getDefaultBranch());
        String commitSha = nestedString(commit, "sha");
        String treeShaFromCommit = nestedString(commit, "commit", "tree", "sha");
        if (commitSha == null || treeShaFromCommit == null) {
            throw new IllegalStateException("GitHub did not return a commit and tree SHA for the default branch");
        }

        Map<String, Object> tree = gitHubApiClient.getRepoTree(
                token, repo.getOwner(), repo.getName(), treeShaFromCommit);
        String treeSha = tree != null && tree.get("sha") instanceof String sha && !sha.isBlank()
                ? sha
                : null;
        if (treeSha != null
                && treeSha.equals(repo.getIndexedTreeSha())
                && Integer.valueOf(INDEX_VERSION).equals(repo.getIndexVersion())
                && !Boolean.TRUE.equals(repo.getRetryRequiresRebuild())) {
            markReadyUnchanged(repoId, attemptId);
            log.info("Repository {} is unchanged; skipping re-indexing", repo.getFullName());
            return;
        }

        List<String> filePaths = listIndexableFiles(tree);

        updateProgress(repoId, attemptId, filePaths.size(), 0, 0, null);
        if (!indexingAttemptWriter.deleteExistingVectors(repoId, attemptId)) {
            throw new CancellationException("This indexing attempt has been superseded.");
        }

        List<Document> batch = new ArrayList<>();
        int processed = 0;
        int totalChunks = 0;

        for (String path : filePaths) {
            List<Document> chunks;
            try {
                String content = gitHubApiClient.getFileContent(
                        token, repo.getOwner(), repo.getName(), path, commitSha);
                chunks = codeChunker.chunkFile(repoId.toString(), path, content, commitSha);
            } catch (RuntimeException ex) {
                String detail = ex.getMessage();
                String message = detail == null || detail.isBlank()
                        ? "Could not index file " + path + "."
                        : "Could not index file " + path + ": " + detail;
                throw new IllegalStateException(message, ex);
            }

            batch.addAll(chunks);
            totalChunks += chunks.size();
            if (batch.size() >= VECTOR_BATCH_SIZE) {
                addVectors(repoId, attemptId, batch);
                batch.clear();
            }

            processed++;
            if (processed % PROGRESS_EVERY_N_FILES == 0 || processed == filePaths.size()) {
                updateProgress(
                        repoId, attemptId, filePaths.size(), processed, totalChunks, null);
            }
            rateLimiter.pause();
        }

        if (!batch.isEmpty()) {
            addVectors(repoId, attemptId, batch);
        }

        if (!indexingAttemptWriter.markReady(
                repoId, attemptId, filePaths.size(), processed, totalChunks, treeSha, commitSha, INDEX_VERSION)) {
            throw new CancellationException("This indexing attempt has been superseded.");
        }
        log.info("Indexed {} files ({} chunks) for {}", processed, totalChunks, repo.getFullName());
    }


    @SuppressWarnings("unchecked")
    private List<String> listIndexableFiles(Map<String, Object> tree) {
        if (tree == null || tree.get("tree") == null) {
            return List.of();
        }

        List<Map<String, Object>> entries = (List<Map<String, Object>>) tree.get("tree");
        return entries.stream()
                .filter(entry -> "blob".equals(String.valueOf(entry.get("type"))))
                .filter(entry -> {
                    String path = String.valueOf(entry.get("path"));
                    long size = entry.get("size") instanceof Number n ? n.longValue() : 0L;
                    return fileFilter.isEligible(path, size, maxFileBytes);
                })
                .map(entry -> String.valueOf(entry.get("path")))
                .toList();
    }

    private void updateProgress(
            UUID repoId,
            UUID attemptId,
            int total,
            int processed,
            int chunks,
            String error) {
        if (!indexingAttemptWriter.updateProgress(repoId, attemptId, total, processed, chunks, error)) {
            throw new CancellationException("This indexing attempt has been superseded.");
        }
    }

    private void addVectors(UUID repoId, UUID attemptId, List<Document> documents) {
        if (!indexingAttemptWriter.addVectors(repoId, attemptId, documents)) {
            throw new CancellationException("This indexing attempt has been superseded.");
        }
    }

    private static String nestedString(Map<String, Object> source, String... path) {
        Object value = source;
        for (String key : path) {
            if (!(value instanceof Map<?, ?> map)) {
                return null;
            }
            value = map.get(key);
        }
        return value instanceof String text && !text.isBlank() ? text : null;
    }

    private void markReadyUnchanged(UUID repoId, UUID attemptId) {
        if (!indexingAttemptWriter.markReadyUnchanged(repoId, attemptId)) {
            throw new CancellationException("This indexing attempt has been superseded.");
        }
    }

    private void markFailed(UUID repoId, UUID attemptId, String message) {
        indexingAttemptWriter.markFailed(repoId, attemptId, message);
    }

    private void ensureCurrentAttempt(UUID repoId, UUID attemptId) {
        requireCurrentAttempt(repoId, attemptId);
    }

    private Repository requireCurrentAttempt(UUID repoId, UUID attemptId) {
        Repository repo = repositoryRepository.findById(repoId)
                .orElseThrow(() -> new NotFoundException("Repository not found"));
        if (repo.getIndexStatus() != IndexStatus.INDEXING
                || !attemptId.equals(repo.getIndexAttemptId())) {
            throw new CancellationException("This indexing attempt has been superseded.");
        }
        return repo;
    }

    private boolean isIndexingStale(Repository repo, Instant now) {
        Instant lastProgress = repo.getIndexProgressUpdatedAt() != null
                ? repo.getIndexProgressUpdatedAt()
                : repo.getIndexStartedAt();
        return lastProgress == null
                || !lastProgress.plusSeconds(Math.max(1, indexingStaleAfterSeconds)).isAfter(now);
    }

    private boolean hasPendingOrLeasedJob(UUID attemptId, Instant now) {
        if (attemptId == null) return false;
        return indexingJobRepository.findById(attemptId)
                .map(job -> job.getStatus() == IndexingJobStatus.QUEUED
                        || (job.getStatus() == IndexingJobStatus.RUNNING
                                && job.getLeaseUntil() != null
                                && job.getLeaseUntil().isAfter(now)))
                .orElse(false);
    }

}
