package repochat.backend.repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Page;
import java.time.Instant;

import repochat.backend.entity.ChatMessage;
import repochat.backend.entity.MessageRole;

public interface ChatMessageRepository extends JpaRepository<ChatMessage, UUID> {
    Page<ChatMessage> findBySessionId(UUID sessionId, Pageable pageable);

    long deleteByCreatedAtBefore(Instant cutoff);

    Optional<ChatMessage> findByClientMessageId(UUID clientMessageId);

    void deleteBySessionId(UUID sessionId);

    @Query("""
            select message
            from ChatMessage message, ChatSession session
            where message.sessionId = session.id
              and session.userId = :userId
              and session.repositoryId = :repositoryId
              and message.role = :role
            order by message.createdAt desc
            """)
    List<ChatMessage> findRecentMessagesForRepository(
            @Param("userId") UUID userId,
            @Param("repositoryId") UUID repositoryId,
            @Param("role") MessageRole role,
            Pageable pageable);
}
