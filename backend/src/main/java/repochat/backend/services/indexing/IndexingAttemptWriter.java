package repochat.backend.services.indexing;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.ai.vectorstore.filter.FilterExpressionBuilder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import lombok.RequiredArgsConstructor;
import repochat.backend.entity.IndexStatus;
import repochat.backend.entity.Repository;
import repochat.backend.exceptions.NotFoundException;
import repochat.backend.repository.RepositoryRepository;
import repochat.backend.services.ai.RagSettings;

@Service
@RequiredArgsConstructor
public class IndexingAttemptWriter {
    private final RepositoryRepository repositoryRepository;
    private final VectorStore vectorStore;

    @Transactional
    public boolean deleteExistingVectors(UUID repoId, UUID attemptId) {
        if (!isCurrentAttempt(lockRepository(repoId), attemptId)) {
            return false;
        }
        try {
            var filter = new FilterExpressionBuilder()
                    .eq(RagSettings.METADATA_REPO_ID, repoId.toString())
                    .build();
            vectorStore.delete(filter);
        } catch (RuntimeException ex) {
            String detail = ex.getMessage();
            String message = detail == null || detail.isBlank()
                    ? "Could not clear existing repository chunks; the index was not rebuilt."
                    : "Could not clear existing repository chunks; the index was not rebuilt: " + detail;
            throw new IllegalStateException(message, ex);
        }
        return true;
    }

    @Transactional
    public boolean addVectors(UUID repoId, UUID attemptId, List<Document> documents) {
        if (!isCurrentAttempt(lockRepository(repoId), attemptId)) {
            return false;
        }
        vectorStore.add(documents);
        return true;
    }

    @Transactional
    public boolean updateProgress(
            UUID repoId,
            UUID attemptId,
            int total,
            int processed,
            int chunks,
            String error) {
        Repository repo = lockRepository(repoId);
        if (!isCurrentAttempt(repo, attemptId)) {
            return false;
        }
        repo.setFilesTotal(total);
        repo.setFilesProcessed(processed);
        repo.setChunkCount(chunks);
        repo.setErrorMessage(error);
        repo.setIndexProgressUpdatedAt(Instant.now());
        repo.setUpdatedAt(Instant.now());
        repositoryRepository.save(repo);
        return true;
    }

    @Transactional
    public boolean markReady(
            UUID repoId,
            UUID attemptId,
            int totalFiles,
            int processedFiles,
            int totalChunks,
            String treeSha,
            String commitSha,
            int indexVersion) {
        Repository repo = lockRepository(repoId);
        if (!isCurrentAttempt(repo, attemptId)) {
            return false;
        }
        repo.setIndexStatus(IndexStatus.READY);
        repo.setFilesTotal(totalFiles);
        repo.setFilesProcessed(processedFiles);
        repo.setChunkCount(totalChunks);
        repo.setIndexedAt(Instant.now());
        repo.setIndexedTreeSha(treeSha);
        repo.setIndexedCommitSha(commitSha);
        repo.setIndexVersion(indexVersion);
        repo.setRetryRequiresRebuild(false);
        repo.setIndexAttemptId(null);
        repo.setErrorMessage(null);
        repo.setIndexProgressUpdatedAt(Instant.now());
        repo.setUpdatedAt(Instant.now());
        repositoryRepository.save(repo);
        return true;
    }

    @Transactional
    public boolean markReadyUnchanged(UUID repoId, UUID attemptId) {
        Repository repo = lockRepository(repoId);
        if (!isCurrentAttempt(repo, attemptId)) {
            return false;
        }
        repo.setIndexStatus(IndexStatus.READY);
        repo.setRetryRequiresRebuild(false);
        repo.setIndexAttemptId(null);
        repo.setErrorMessage(null);
        repo.setIndexProgressUpdatedAt(Instant.now());
        repo.setUpdatedAt(Instant.now());
        repositoryRepository.save(repo);
        return true;
    }

    @Transactional
    public boolean markFailed(UUID repoId, UUID attemptId, String message) {
        Repository repo = lockRepository(repoId);
        if (!isCurrentAttempt(repo, attemptId)) {
            return false;
        }
        repo.setIndexStatus(IndexStatus.FAILED);
        repo.setIndexAttemptId(null);
        String reason = message == null || message.isBlank()
                ? "Indexing failed unexpectedly. Please retry."
                : message;
        repo.setErrorMessage(reason.length() > 2000 ? reason.substring(0, 2000) : reason);
        repo.setIndexProgressUpdatedAt(Instant.now());
        repo.setUpdatedAt(Instant.now());
        repositoryRepository.save(repo);
        return true;
    }

    private Repository lockRepository(UUID repoId) {
        return repositoryRepository.findByIdForUpdate(repoId)
                .orElseThrow(() -> new NotFoundException("Repository not found"));
    }

    private boolean isCurrentAttempt(Repository repo, UUID attemptId) {
        return repo.getIndexStatus() == IndexStatus.INDEXING
                && attemptId.equals(repo.getIndexAttemptId());
    }
}
