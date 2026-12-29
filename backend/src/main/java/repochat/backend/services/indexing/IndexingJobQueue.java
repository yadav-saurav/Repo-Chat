package repochat.backend.services.indexing;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import lombok.extern.slf4j.Slf4j;
import repochat.backend.entity.IndexStatus;
import repochat.backend.entity.IndexingJob;
import repochat.backend.entity.IndexingJobStatus;
import repochat.backend.repository.IndexingJobRepository;
import repochat.backend.repository.RepositoryRepository;

@Component
@ConditionalOnProperty(name = "app.indexing.worker.enabled", havingValue = "true")
@Slf4j
public class IndexingJobQueue {
    private static final int CLAIM_BATCH_SIZE = 1;
    private final UUID workerId = UUID.randomUUID();

    private final IndexingJobRepository jobRepository;
    private final RepositoryRepository repositoryRepository;
    private final IndexingService indexingService;
    private final IndexingActivityRegistry activityRegistry;
    private final Executor indexingExecutor;

    public IndexingJobQueue(
            IndexingJobRepository jobRepository,
            RepositoryRepository repositoryRepository,
            IndexingService indexingService,
            IndexingActivityRegistry activityRegistry,
            @Qualifier("indexingExecutor") Executor indexingExecutor) {
        this.jobRepository = jobRepository;
        this.repositoryRepository = repositoryRepository;
        this.indexingService = indexingService;
        this.activityRegistry = activityRegistry;
        this.indexingExecutor = indexingExecutor;
    }

    @Value("${app.indexing.lease-seconds:120}")
    private long leaseSeconds;

    @Scheduled(fixedDelayString = "${app.indexing.queue-poll-ms:1000}")
    @Transactional
    public void dispatchNext() {
        Instant now = Instant.now();
        Instant leaseUntil = now.plus(Duration.ofSeconds(Math.max(30, leaseSeconds)));
        jobRepository.renewLeases(IndexingJobStatus.RUNNING, workerId, leaseUntil, now);

        jobRepository.lockExpiredLeases(IndexingJobStatus.RUNNING, now, PageRequest.of(0, 25))
                .forEach(job -> requeueExpired(job, now));

        var jobs = jobRepository.lockFirstByStatus(
                IndexingJobStatus.QUEUED, PageRequest.of(0, CLAIM_BATCH_SIZE));
        if (jobs.isEmpty()) {
            return;
        }

        IndexingJob job = jobs.get(0);
        job.setStatus(IndexingJobStatus.RUNNING);
        job.setWorkerId(workerId);
        job.setLeaseUntil(leaseUntil);
        job.setUpdatedAt(now);
        jobRepository.save(job);

        UUID jobId = job.getId();
        UUID repositoryId = job.getRepositoryId();
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                if (!activityRegistry.start(repositoryId, jobId)) {
                    release(jobId);
                    return;
                }
                try {
                    indexingExecutor.execute(() -> run(jobId));
                } catch (RejectedExecutionException ex) {
                    activityRegistry.finish(repositoryId, jobId);
                    release(jobId);
                    log.warn("Indexing queue is full; attempt {} remains queued", jobId);
                }
            }
        });
    }

    private void run(UUID jobId) {
        IndexingJob job = jobRepository.findById(jobId).orElse(null);
        if (job == null) {
            return;
        }
        try {
            indexingService.processAttempt(job.getRepositoryId(), job.getUserId(), job.getId());
        } catch (RuntimeException ex) {
            log.error("Indexing job {} failed unexpectedly", jobId, ex);
        } finally {
            activityRegistry.finish(job.getRepositoryId(), job.getId());
            finish(jobId);
        }
    }

    private void finish(UUID jobId) {
        IndexingJob job = jobRepository.findById(jobId).orElse(null);
        if (job == null || job.getStatus() != IndexingJobStatus.RUNNING) return;

        var repository = repositoryRepository.findById(job.getRepositoryId()).orElse(null);
        if (repository != null && repository.getIndexStatus() == IndexStatus.READY) {
            job.setStatus(IndexingJobStatus.COMPLETED);
            job.setErrorMessage(null);
        } else {
            job.setStatus(IndexingJobStatus.FAILED);
            job.setErrorMessage(repository == null
                    ? "Repository no longer exists."
                    : repository.getErrorMessage() == null
                            ? "Index attempt was superseded or stopped before completion."
                            : repository.getErrorMessage());
        }
        job.setWorkerId(null);
        job.setLeaseUntil(null);
        job.setUpdatedAt(Instant.now());
        jobRepository.save(job);
    }

    private void requeueExpired(IndexingJob job, Instant now) {
        job.setStatus(IndexingJobStatus.FAILED);
        job.setErrorMessage("Worker lease expired; attempt was restarted with a fresh fence.");
        job.setWorkerId(null);
        job.setLeaseUntil(null);
        job.setUpdatedAt(now);
        jobRepository.save(job);

        var repository = repositoryRepository.findByIdForUpdate(job.getRepositoryId()).orElse(null);
        if (repository == null
                || repository.getIndexStatus() != IndexStatus.INDEXING
                || !job.getId().equals(repository.getIndexAttemptId())) {
            return;
        }

        UUID nextAttemptId = UUID.randomUUID();
        repository.setIndexAttemptId(nextAttemptId);
        repository.setRetryRequiresRebuild(true);
        repository.setFilesTotal(0);
        repository.setFilesProcessed(0);
        repository.setChunkCount(0);
        repository.setIndexProgressUpdatedAt(now);
        repository.setUpdatedAt(now);
        repositoryRepository.save(repository);
        jobRepository.save(IndexingJob.queued(
                nextAttemptId, job.getRepositoryId(), job.getUserId(), now));
        log.warn("Indexing attempt {} expired and was requeued as {}", job.getId(), nextAttemptId);
    }

    private void release(UUID jobId) {
        jobRepository.findById(jobId).ifPresent(job -> {
            job.setStatus(IndexingJobStatus.QUEUED);
            job.setWorkerId(null);
            job.setLeaseUntil(null);
            job.setUpdatedAt(Instant.now());
            jobRepository.save(job);
        });
    }
}
