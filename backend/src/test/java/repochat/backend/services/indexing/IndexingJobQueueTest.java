package repochat.backend.services.indexing;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.Executor;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Pageable;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import repochat.backend.entity.IndexStatus;
import repochat.backend.entity.IndexingJob;
import repochat.backend.entity.IndexingJobStatus;
import repochat.backend.entity.Repository;
import repochat.backend.repository.IndexingJobRepository;
import repochat.backend.repository.RepositoryRepository;

@ExtendWith(MockitoExtension.class)
class IndexingJobQueueTest {
    @Mock private IndexingJobRepository jobRepository;
    @Mock private RepositoryRepository repositoryRepository;
    @Mock private IndexingService indexingService;
    @Mock private IndexingActivityRegistry activityRegistry;
    @Mock private Executor indexingExecutor;

    @AfterEach
    void clearTransactionSynchronization() {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    @Test
    void expiredWorkerGetsANewFencedAttemptAndAFullRebuildJob() {
        UUID oldAttemptId = UUID.randomUUID();
        UUID repositoryId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        Instant now = Instant.now();
        IndexingJob expiredJob = IndexingJob.builder()
                .id(oldAttemptId)
                .repositoryId(repositoryId)
                .userId(userId)
                .status(IndexingJobStatus.RUNNING)
                .workerId(UUID.randomUUID())
                .leaseUntil(now.minusSeconds(5))
                .createdAt(now.minusSeconds(600))
                .updatedAt(now.minusSeconds(600))
                .build();
        Repository repository = Repository.builder()
                .id(repositoryId)
                .userId(userId)
                .indexStatus(IndexStatus.INDEXING)
                .indexAttemptId(oldAttemptId)
                .filesTotal(20)
                .filesProcessed(12)
                .chunkCount(34)
                .build();
        when(jobRepository.lockExpiredLeases(eq(IndexingJobStatus.RUNNING), any(), any(Pageable.class)))
                .thenReturn(List.of(expiredJob));
        when(repositoryRepository.findByIdForUpdate(repositoryId)).thenReturn(Optional.of(repository));
        when(jobRepository.lockFirstByStatus(eq(IndexingJobStatus.QUEUED), any(Pageable.class)))
                .thenAnswer(invocation -> List.of(
                        IndexingJob.queued(repository.getIndexAttemptId(), repositoryId, userId, now)));
        when(activityRegistry.start(eq(repositoryId), any())).thenReturn(true);
        TransactionSynchronizationManager.initSynchronization();

        IndexingJobQueue queue = new IndexingJobQueue(
                jobRepository, repositoryRepository, indexingService, activityRegistry, indexingExecutor);
        queue.dispatchNext();

        assertEquals(IndexingJobStatus.FAILED, expiredJob.getStatus());
        assertNotEquals(oldAttemptId, repository.getIndexAttemptId());
        assertEquals(Boolean.TRUE, repository.getRetryRequiresRebuild());
        assertEquals(0, repository.getFilesProcessed());
        assertEquals(0, repository.getChunkCount());
        ArgumentCaptor<IndexingJob> queuedJob = ArgumentCaptor.forClass(IndexingJob.class);
        verify(jobRepository, org.mockito.Mockito.atLeastOnce()).save(queuedJob.capture());
        assertEquals(repository.getIndexAttemptId(), queuedJob.getAllValues().stream()
                .filter(job -> job.getStatus() == IndexingJobStatus.QUEUED)
                .findFirst().orElseThrow().getId());

        for (TransactionSynchronization synchronization : TransactionSynchronizationManager.getSynchronizations()) {
            synchronization.afterCommit();
        }
        verify(indexingExecutor).execute(any(Runnable.class));
    }
}
