package repochat.backend;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.PageRequest;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.test.context.ActiveProfiles;

import repochat.backend.entity.ChatMessage;
import repochat.backend.entity.ChatSession;
import repochat.backend.entity.MessageRole;
import repochat.backend.entity.Repository;
import repochat.backend.entity.IndexingJob;
import repochat.backend.entity.IndexingJobStatus;
import repochat.backend.repository.ChatMessageRepository;
import repochat.backend.repository.ChatSessionRepository;
import repochat.backend.repository.IndexingJobRepository;
import repochat.backend.repository.RepositoryRepository;

@SpringBootTest
@ActiveProfiles("test")
class BackendApplicationTests {

	@Autowired
	private ChatMessageRepository chatMessageRepository;

	@Autowired
	private ChatSessionRepository chatSessionRepository;

	@Autowired
	private RepositoryRepository repositoryRepository;

	@Autowired
	private IndexingJobRepository indexingJobRepository;

	@Test
	void contextLoads() {
	}

	@Test
	void repositoryFeedbackQueryScopesAssistantMessagesToTheOwnerAndRepository() {
		UUID userId = UUID.randomUUID();
		UUID repositoryId = UUID.randomUUID();
		ChatSession ownedSession = chatSessionRepository.save(ChatSession.builder()
				.userId(userId)
				.repositoryId(repositoryId)
				.title("Owned session")
				.build());
		ChatSession otherSession = chatSessionRepository.save(ChatSession.builder()
				.userId(UUID.randomUUID())
				.repositoryId(repositoryId)
				.title("Other user's session")
				.build());
		ChatSession otherRepositorySession = chatSessionRepository.save(ChatSession.builder()
				.userId(userId)
				.repositoryId(UUID.randomUUID())
				.title("Other repository session")
				.build());

		ChatMessage expected = chatMessageRepository.save(ChatMessage.builder()
				.sessionId(ownedSession.getId())
				.role(MessageRole.ASSISTANT)
				.content("Answer with a flagged citation")
				.build());
		chatMessageRepository.save(ChatMessage.builder()
				.sessionId(ownedSession.getId())
				.role(MessageRole.USER)
				.content("Question")
				.build());
		chatMessageRepository.save(ChatMessage.builder()
				.sessionId(otherSession.getId())
				.role(MessageRole.ASSISTANT)
				.content("Another user's answer")
				.build());
		chatMessageRepository.save(ChatMessage.builder()
				.sessionId(otherRepositorySession.getId())
				.role(MessageRole.ASSISTANT)
				.content("Another repository's answer")
				.build());

		List<ChatMessage> results = chatMessageRepository.findRecentMessagesForRepository(
				userId,
				repositoryId,
				MessageRole.ASSISTANT,
				PageRequest.of(0, 10));

		assertEquals(List.of(expected.getId()), results.stream().map(ChatMessage::getId).toList());
	}

	@Test
	@Transactional
	void repositoryIndexAttemptQueriesLockTheOwnedRepository() {
		UUID userId = UUID.randomUUID();
		Repository repository = repositoryRepository.save(Repository.builder()
				.userId(userId)
				.githubRepoId(System.nanoTime())
				.owner("owner")
				.name("repo")
				.fullName("owner/repo")
				.defaultBranch("main")
				.build());

		assertEquals(
				repository.getId(),
				repositoryRepository.findByIdAndUserIdForUpdate(repository.getId(), userId)
						.orElseThrow()
						.getId());
		assertEquals(
				repository.getId(),
				repositoryRepository.findByIdForUpdate(repository.getId())
						.orElseThrow()
						.getId());
	}

	@Test
	@Transactional
	void repositoryAndChatLookupsDoNotReturnAnotherUsersRecords() {
		UUID ownerId = UUID.randomUUID();
		UUID otherUserId = UUID.randomUUID();
		Repository repository = repositoryRepository.save(Repository.builder()
				.userId(ownerId)
				.githubRepoId(System.nanoTime())
				.owner("owner")
				.name("private-repo")
				.fullName("owner/private-repo")
				.defaultBranch("main")
				.build());
		ChatSession session = chatSessionRepository.save(ChatSession.builder()
				.userId(ownerId)
				.repositoryId(repository.getId())
				.title("Private conversation")
				.build());

		assertEquals(repository.getId(), repositoryRepository
				.findByIdAndUserId(repository.getId(), ownerId).orElseThrow().getId());
		assertEquals(session.getId(), chatSessionRepository
				.findByIdAndUserId(session.getId(), ownerId).orElseThrow().getId());
		assertTrue(repositoryRepository.findByIdAndUserId(repository.getId(), otherUserId).isEmpty());
		assertTrue(chatSessionRepository.findByIdAndUserId(session.getId(), otherUserId).isEmpty());
	}

	@Test
	@Transactional
	void queuedIndexJobsSurviveRepositoryReloads() {
		UUID attemptId = UUID.randomUUID();
		UUID repositoryId = UUID.randomUUID();
		UUID userId = UUID.randomUUID();
		IndexingJob saved = indexingJobRepository.save(
				IndexingJob.queued(attemptId, repositoryId, userId, java.time.Instant.now()));

		IndexingJob reloaded = indexingJobRepository.findById(saved.getId()).orElseThrow();
		assertEquals(IndexingJobStatus.QUEUED, reloaded.getStatus());
		assertEquals(repositoryId, reloaded.getRepositoryId());
		assertEquals(userId, reloaded.getUserId());
	}

	@Test
	@Transactional
	void chatHistoryPagesNewestFirstAndCanDeleteExpiredMessages() {
		UUID sessionId = UUID.randomUUID();
		java.time.Instant old = java.time.Instant.now().minus(java.time.Duration.ofDays(40));
		ChatMessage expired = chatMessageRepository.save(ChatMessage.builder()
				.sessionId(sessionId).role(MessageRole.USER).content("old")
				.createdAt(old).build());
		ChatMessage recent = chatMessageRepository.save(ChatMessage.builder()
				.sessionId(sessionId).role(MessageRole.USER).content("new").build());

		List<ChatMessage> firstPage = chatMessageRepository.findBySessionId(
				sessionId, PageRequest.of(0, 1, org.springframework.data.domain.Sort.by(
						org.springframework.data.domain.Sort.Order.desc("createdAt"),
						org.springframework.data.domain.Sort.Order.desc("id")))).getContent();
		assertEquals(List.of(recent.getId()), firstPage.stream().map(ChatMessage::getId).toList());
		assertEquals(1, chatMessageRepository.deleteByCreatedAtBefore(java.time.Instant.now().minus(java.time.Duration.ofDays(30))));
		assertTrue(chatMessageRepository.findById(expired.getId()).isEmpty());
	}

}
