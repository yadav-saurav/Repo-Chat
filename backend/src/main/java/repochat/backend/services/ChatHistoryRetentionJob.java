package repochat.backend.services;

import java.time.Instant;
import java.time.temporal.ChronoUnit;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import repochat.backend.repository.ChatMessageRepository;

@Component
@RequiredArgsConstructor
@Slf4j
public class ChatHistoryRetentionJob {
    private final ChatMessageRepository messages;

    @Value("${app.chat.history.retention-days:0}")
    private int retentionDays;

    @Scheduled(cron = "${app.chat.history.retention-cron:0 20 3 * * *}")
    @Transactional
    public void deleteExpiredMessages() {
        if (retentionDays <= 0) return;
        long deleted = messages.deleteByCreatedAtBefore(Instant.now().minus(retentionDays, ChronoUnit.DAYS));
        if (deleted > 0) log.info("Deleted {} chat messages older than {} days", deleted, retentionDays);
    }
}
