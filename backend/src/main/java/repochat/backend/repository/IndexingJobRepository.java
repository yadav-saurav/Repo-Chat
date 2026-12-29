package repochat.backend.repository;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import jakarta.persistence.LockModeType;
import repochat.backend.entity.IndexingJob;
import repochat.backend.entity.IndexingJobStatus;

public interface IndexingJobRepository extends JpaRepository<IndexingJob, UUID> {
    long countByStatus(IndexingJobStatus status);

    @Query("select min(job.createdAt) from IndexingJob job where job.status = :status")
    Instant oldestCreatedAt(@Param("status") IndexingJobStatus status);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select job from IndexingJob job where job.status = :status order by job.createdAt")
    List<IndexingJob> lockFirstByStatus(
            @Param("status") IndexingJobStatus status,
            Pageable pageable);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select job from IndexingJob job where job.status = :status and job.leaseUntil < :now order by job.leaseUntil")
    List<IndexingJob> lockExpiredLeases(
            @Param("status") IndexingJobStatus status,
            @Param("now") Instant now,
            Pageable pageable);

    @Modifying
    @Query("update IndexingJob job set job.leaseUntil = :leaseUntil, job.updatedAt = :now where job.status = :status and job.workerId = :workerId")
    int renewLeases(
            @Param("status") IndexingJobStatus status,
            @Param("workerId") UUID workerId,
            @Param("leaseUntil") Instant leaseUntil,
            @Param("now") Instant now);
}
