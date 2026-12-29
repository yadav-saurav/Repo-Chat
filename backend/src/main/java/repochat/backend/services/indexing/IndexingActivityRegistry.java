package repochat.backend.services.indexing;

import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

import org.springframework.stereotype.Component;

@Component
public class IndexingActivityRegistry {
    private final ConcurrentMap<UUID, UUID> activeAttempts = new ConcurrentHashMap<>();

    public boolean isActive(UUID repositoryId) {
        return activeAttempts.containsKey(repositoryId);
    }

    public boolean start(UUID repositoryId, UUID attemptId) {
        return activeAttempts.putIfAbsent(repositoryId, attemptId) == null;
    }

    public void finish(UUID repositoryId, UUID attemptId) {
        activeAttempts.remove(repositoryId, attemptId);
    }
}
