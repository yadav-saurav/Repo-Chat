package repochat.backend.services;

import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.data.domain.Pageable;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import repochat.backend.dto.CitationDto;
import repochat.backend.entity.ChatMessage;
import repochat.backend.entity.ChatSession;
import repochat.backend.entity.IndexStatus;
import repochat.backend.entity.MessageRole;
import repochat.backend.entity.Repository;
import repochat.backend.exceptions.BadRequestException;
import repochat.backend.repository.ChatMessageRepository;
import repochat.backend.repository.ChatSessionRepository;
import repochat.backend.services.ai.ChatPromptBuilder;
import repochat.backend.services.ai.ChatStreamHandler;
import repochat.backend.services.ai.CitationMapper;
import repochat.backend.services.ai.CodeContextRetriever;
import repochat.backend.services.ai.RetrievedContext;

@ExtendWith(MockitoExtension.class)
class ChatServiceTest {

    @Mock
    private ChatSessionRepository chatSessionRepository;

    @Mock
    private ChatMessageRepository chatMessageRepository;

    @Mock
    private RepoService repoService;

    @Mock
    private CodeContextRetriever codeContextRetriever;

    @Mock
    private ChatPromptBuilder chatPromptBuilder;

    @Mock
    private ChatStreamHandler chatStreamHandler;

    @Mock
    private CitationMapper citationMapper;

    @InjectMocks
    private ChatService chatService;

    @Test
    void retryReusesTheExistingUserMessage() {
        UUID userId = UUID.randomUUID();
        UUID repositoryId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        UUID clientMessageId = UUID.randomUUID();
        String content = "What does this service do?";
        ChatSession session = ChatSession.builder()
                .id(sessionId)
                .userId(userId)
                .repositoryId(repositoryId)
                .build();
        Repository repository = Repository.builder()
                .id(repositoryId)
                .userId(userId)
                .fullName("owner/repo")
                .indexStatus(IndexStatus.READY)
                .build();
        ChatMessage existingMessage = ChatMessage.builder()
                .id(UUID.randomUUID())
                .sessionId(sessionId)
                .clientMessageId(clientMessageId)
                .role(MessageRole.USER)
                .content(content)
                .createdAt(Instant.now())
                .build();
        RetrievedContext context = new RetrievedContext(List.of(), "Relevant context", true);
        SseEmitter emitter = new SseEmitter();

        when(chatSessionRepository.findByIdAndUserId(sessionId, userId)).thenReturn(Optional.of(session));
        when(repoService.requireOwned(repositoryId, userId)).thenReturn(repository);
        when(chatMessageRepository.findByClientMessageId(clientMessageId))
                .thenReturn(Optional.of(existingMessage));
        when(codeContextRetriever.retrieve(repositoryId, content, true)).thenReturn(context);
        when(chatPromptBuilder.systemPrompt("owner/repo")).thenReturn("system prompt");
        when(chatPromptBuilder.userPrompt("Relevant context", content)).thenReturn("user prompt");
        when(citationMapper.fromJson(null)).thenReturn(List.of());
        when(chatStreamHandler.stream(
                eq(sessionId),
                any(),
                eq(context.citations()),
                eq("system prompt"),
                eq("user prompt")))
                .thenReturn(emitter);

        SseEmitter result = chatService.streamReply(userId, sessionId, content, clientMessageId, true);

        assertSame(emitter, result);
        verify(chatMessageRepository, never()).save(any(ChatMessage.class));
        verify(chatStreamHandler).stream(
                eq(sessionId),
                any(),
                eq(context.citations()),
                anyString(),
                anyString());
        verify(codeContextRetriever).retrieve(repositoryId, content, true);
    }

    @Test
    void returnsAnActionableReplyWhenRetrievalFindsNoRelevantCode() {
        UUID userId = UUID.randomUUID();
        UUID repositoryId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        UUID clientMessageId = UUID.randomUUID();
        String content = "Question with no matching code";
        ChatSession session = ChatSession.builder()
                .id(sessionId)
                .userId(userId)
                .repositoryId(repositoryId)
                .build();
        Repository repository = Repository.builder()
                .id(repositoryId)
                .userId(userId)
                .fullName("owner/repo")
                .indexStatus(IndexStatus.READY)
                .build();
        ChatMessage userMessage = ChatMessage.builder()
                .id(UUID.randomUUID())
                .sessionId(sessionId)
                .clientMessageId(clientMessageId)
                .role(MessageRole.USER)
                .content(content)
                .createdAt(Instant.now())
                .build();
        SseEmitter emitter = new SseEmitter();

        when(chatSessionRepository.findByIdAndUserId(sessionId, userId)).thenReturn(Optional.of(session));
        when(repoService.requireOwned(repositoryId, userId)).thenReturn(repository);
        when(chatMessageRepository.findByClientMessageId(clientMessageId))
                .thenReturn(Optional.of(userMessage));
        when(codeContextRetriever.retrieve(repositoryId, content, false))
                .thenReturn(new RetrievedContext(List.of(), "(no matching code chunks found)", false));
        when(citationMapper.fromJson(null)).thenReturn(List.of());
        when(chatStreamHandler.streamNoRelevantCode(eq(sessionId), any())).thenReturn(emitter);

        SseEmitter result = chatService.streamReply(userId, sessionId, content, clientMessageId);

        assertSame(emitter, result);
        verify(chatStreamHandler).streamNoRelevantCode(eq(sessionId), any());
        verifyNoInteractions(chatPromptBuilder);
    }

    @Test
    void rejectsReusingAClientMessageIdForDifferentContent() {
        UUID userId = UUID.randomUUID();
        UUID repositoryId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        UUID clientMessageId = UUID.randomUUID();
        ChatSession session = ChatSession.builder()
                .id(sessionId)
                .userId(userId)
                .repositoryId(repositoryId)
                .build();
        Repository repository = Repository.builder()
                .id(repositoryId)
                .userId(userId)
                .fullName("owner/repo")
                .indexStatus(IndexStatus.READY)
                .build();
        ChatMessage existingMessage = ChatMessage.builder()
                .id(UUID.randomUUID())
                .sessionId(sessionId)
                .clientMessageId(clientMessageId)
                .role(MessageRole.USER)
                .content("original content")
                .build();

        when(chatSessionRepository.findByIdAndUserId(sessionId, userId)).thenReturn(Optional.of(session));
        when(repoService.requireOwned(repositoryId, userId)).thenReturn(repository);
        when(chatMessageRepository.findByClientMessageId(clientMessageId))
                .thenReturn(Optional.of(existingMessage));

        assertThrows(
                BadRequestException.class,
                () -> chatService.streamReply(userId, sessionId, "different content", clientMessageId));

        verify(chatMessageRepository, never()).save(any(ChatMessage.class));
        verifyNoInteractions(codeContextRetriever, chatStreamHandler);
    }

    @Test
    void persistsIrrelevantCitationFeedbackForTheOwningSession() {
        UUID userId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        UUID messageId = UUID.randomUUID();
        ChatSession session = ChatSession.builder()
                .id(sessionId)
                .userId(userId)
                .build();
        ChatMessage assistantMessage = ChatMessage.builder()
                .id(messageId)
                .sessionId(sessionId)
                .role(MessageRole.ASSISTANT)
                .citations("saved-citations")
                .build();
        CitationDto citation = new CitationDto(
                "src/Router.java", 12, 20, "java", "class Router {}", "commit-1", false);

        when(chatMessageRepository.findById(messageId)).thenReturn(Optional.of(assistantMessage));
        when(chatSessionRepository.findByIdAndUserId(sessionId, userId)).thenReturn(Optional.of(session));
        when(citationMapper.fromJson("saved-citations")).thenReturn(List.of(citation));
        when(citationMapper.toJson(anyList())).thenReturn("updated-citations");

        chatService.flagCitationIrrelevant(userId, messageId, 0);

        verify(citationMapper).toJson(argThat(citations ->
                citations.size() == 1
                        && citations.get(0).flaggedIrrelevant()
                        && citations.get(0).commitSha().equals("commit-1")));
        verify(chatMessageRepository).save(assistantMessage);
        assertEquals("updated-citations", assistantMessage.getCitations());
    }

    @Test
    void listsRecentFlaggedCitationsForAnOwnedRepository() {
        UUID userId = UUID.randomUUID();
        UUID repositoryId = UUID.randomUUID();
        Instant flaggedAt = Instant.now();
        ChatMessage assistantMessage = ChatMessage.builder()
                .id(UUID.randomUUID())
                .sessionId(UUID.randomUUID())
                .role(MessageRole.ASSISTANT)
                .content("  The answer uses this source.\nCheck this implementation.  ")
                .citations("saved-citations")
                .createdAt(flaggedAt)
                .build();
        CitationDto flaggedCitation = new CitationDto(
                "src/Router.java", 12, 20, "java", "class Router {}", "commit-1", true);
        CitationDto relevantCitation = new CitationDto(
                "src/Config.java", 4, 8, "java", "class Config {}", "commit-1", false);

        when(repoService.requireOwned(repositoryId, userId))
                .thenReturn(Repository.builder().id(repositoryId).userId(userId).build());
        when(chatMessageRepository.findRecentMessagesForRepository(
                eq(userId),
                eq(repositoryId),
                eq(MessageRole.ASSISTANT),
                any(Pageable.class)))
                .thenReturn(List.of(assistantMessage));
        when(citationMapper.fromJson("saved-citations"))
                .thenReturn(List.of(flaggedCitation, relevantCitation));

        var feedback = chatService.listCitationFeedback(userId, repositoryId);

        assertEquals(1, feedback.size());
        assertEquals("src/Router.java", feedback.get(0).filePath());
        assertEquals("commit-1", feedback.get(0).commitSha());
        assertEquals("The answer uses this source. Check this implementation.", feedback.get(0).answerExcerpt());
        assertEquals(flaggedAt, feedback.get(0).flaggedAt());
    }

    @Test
    void renamesAnOwnedConversation() {
        UUID userId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        ChatSession session = ChatSession.builder()
                .id(sessionId)
                .userId(userId)
                .title("Original")
                .build();
        when(chatSessionRepository.findByIdAndUserId(sessionId, userId)).thenReturn(Optional.of(session));
        when(chatSessionRepository.save(session)).thenReturn(session);

        var result = chatService.renameSession(userId, sessionId, "  New title  ");

        assertEquals("New title", result.title());
        verify(chatSessionRepository).save(session);
    }

    @Test
    void deletesAnOwnedConversationAndItsMessages() {
        UUID userId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        ChatSession session = ChatSession.builder()
                .id(sessionId)
                .userId(userId)
                .build();
        when(chatSessionRepository.findByIdAndUserId(sessionId, userId)).thenReturn(Optional.of(session));

        chatService.deleteSession(userId, sessionId);

        verify(chatMessageRepository).deleteBySessionId(sessionId);
        verify(chatSessionRepository).delete(session);
    }
}
