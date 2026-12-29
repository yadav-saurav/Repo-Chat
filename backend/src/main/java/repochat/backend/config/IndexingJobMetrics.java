package repochat.backend.config;

import java.time.Duration;
import java.time.Instant;

import org.springframework.stereotype.Component;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.binder.MeterBinder;
import lombok.RequiredArgsConstructor;
import repochat.backend.entity.IndexingJobStatus;
import repochat.backend.repository.IndexingJobRepository;

@Component
@RequiredArgsConstructor
public class IndexingJobMetrics implements MeterBinder {
    private final IndexingJobRepository jobs;

    @Override
    public void bindTo(MeterRegistry registry) {
        for (IndexingJobStatus status : IndexingJobStatus.values()) {
            Gauge.builder("repochat.indexing.jobs", jobs, repository -> repository.countByStatus(status))
                    .tag("status", status.name().toLowerCase())
                    .register(registry);
        }
        Gauge.builder("repochat.indexing.queue.oldest.seconds", jobs, repository -> {
            Instant oldest = repository.oldestCreatedAt(IndexingJobStatus.QUEUED);
            return oldest == null ? 0 : Math.max(0, Duration.between(oldest, Instant.now()).toSeconds());
        }).register(registry);
    }
}
