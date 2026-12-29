package repochat.backend.services;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import repochat.backend.dto.CitationDto;
import repochat.backend.dto.CitationFeedbackDto;
import repochat.backend.dto.ChatMessageResponse;
import repochat.backend.dto.ChatMessagePageResponse;
import repochat.backend.dto.ChatAnswerFeedbackRequest;
import repochat.backend.dto.ChatSessionResponse;
import repochat.backend.dto.CreateChatSessionRequest;
import repochat.backend.entity.ChatMessage;
import repochat.backend.entity.ChatAnswerFeedbackRating;
import repochat.backend.entity.ChatSession;
import repochat.backend.entity.IndexStatus;
import repochat.backend.entity.MessageRole;
import repochat.backend.entity.Repository;
import repochat.backend.exceptions.BadRequestException;
import repochat.backend.exceptions.NotFoundException;
import repochat.backend.repository.ChatMessageRepository;
import repochat.backend.repository.ChatSessionRepository;
import repochat.backend.services.ai.ChatPromptBuilder;
import repochat.backend.services.ai.ChatStreamHandler;
import repochat.backend.services.ai.CitationMapper;
import repochat.backend.services.ai.CodeContextRetriever;
import lombok.RequiredArgsConstructor;

/**
 * Chat sessions and the RAG chat pipeline entry point.
 *
 * <p>{@link #streamReply} orchestrates the full flow:
 * validate → save user message → retrieve code context → build prompts → stream AI reply.
 * Each step is implemented in a dedicated class under {@code service.ai}.
 */
@Service
@RequiredArgsConstructor
public class ChatService {

    private final ChatSessionRepository chatSessionRepository;
    private final ChatMessageRepository chatMessageRepository;
    private final RepoService repoService;
    private final CodeContextRetriever codeContextRetriever;
    private final ChatPromptBuilder chatPromptBuilder;
    private final ChatStreamHandler chatStreamHandler;
    private final CitationMapper citationMapper;

    @Transactional
    public ChatSessionResponse createSession(UUID userId, CreateChatSessionRequest request) {
        Repository repo = repoService.requireOwned(request.repositoryId(), userId);
        if (repo.getIndexStatus() != IndexStatus.READY) {
            throw new BadRequestException("Repository must be indexed before chatting");
        }

        String title = request.title() != null && !request.title().isBlank()
                ? request.title()
                : "Chat with " + repo.getFullName();

        ChatSession session = ChatSession.builder()
                .userId(userId)
                .repositoryId(repo.getId())
                .title(title)
                .build();
        session = chatSessionRepository.save(session);
        return toSessionResponse(session);
    }

    @Transactional(readOnly = true)
    public List<ChatSessionResponse> listSessions(UUID userId, UUID repositoryId) {
        repoService.requireOwned(repositoryId, userId);
        return chatSessionRepository
                .findByUserIdAndRepositoryIdOrderByCreatedAtDesc(userId, repositoryId)
                .stream()
                .map(this::toSessionResponse)
                .toList();
    }

    @Transactional
    public ChatSessionResponse renameSession(UUID userId, UUID sessionId, String title) {
        ChatSession session = requireSession(userId, sessionId);
        session.setTitle(title.trim());
        return toSessionResponse(chatSessionRepository.save(session));
    }

    @Transactional
    public void deleteSession(UUID userId, UUID sessionId) {
        ChatSession session = requireSession(userId, sessionId);
        chatMessageRepository.deleteBySessionId(session.getId());
        chatSessionRepository.delete(session);
    }

    @Transactional(readOnly = true)
    public ChatMessagePageResponse getMessages(UUID userId, UUID sessionId, int page, int requestedSize) {
        ChatSession session = requireSession(userId, sessionId);
        int pageSize = Math.max(1, Math.min(requestedSize, 100));
        var results = chatMessageRepository.findBySessionId(session.getId(), PageRequest.of(
                page, pageSize, Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("id"))));
        List<ChatMessageResponse> messages = results.getContent().stream()
                .map(this::toMessageResponse)
                .toList();
        List<ChatMessageResponse> chronological = new ArrayList<>(messages);
        java.util.Collections.reverse(chronological);
        return new ChatMessagePageResponse(chronological, page, pageSize, results.hasNext());
    }

    @Transactional(readOnly = true)
    public List<CitationFeedbackDto> listCitationFeedback(UUID userId, UUID repositoryId) {
        repoService.requireOwned(repositoryId, userId);
        return chatMessageRepository.findRecentMessagesForRepository(
                        userId,
                        repositoryId,
                        MessageRole.ASSISTANT,
                        PageRequest.of(0, 200))
                .stream()
                .flatMap(message -> citationMapper.fromJson(message.getCitations()).stream()
                        .filter(CitationDto::flaggedIrrelevant)
                        .map(citation -> new CitationFeedbackDto(
                                citation.filePath(),
                                citation.startLine(),
                                citation.endLine(),
                                citation.commitSha(),
                                message.getCreatedAt(),
                                answerExcerpt(message.getContent()))))
                .limit(50)
                .toList();
    }

    @Transactional
    public void flagCitationIrrelevant(UUID userId, UUID messageId, int citationIndex) {
        ChatMessage message = chatMessageRepository.findById(messageId)
                .orElseThrow(() -> new NotFoundException("Chat message not found"));
        requireSession(userId, message.getSessionId());
        if (message.getRole() != MessageRole.ASSISTANT) {
            throw new BadRequestException("Only assistant citations can be flagged");
        }

        List<CitationDto> citations = new ArrayList<>(citationMapper.fromJson(message.getCitations()));
        if (citationIndex < 0 || citationIndex >= citations.size()) {
            throw new BadRequestException("Citation not found in this message");
        }

        CitationDto citation = citations.get(citationIndex);
        if (citation.flaggedIrrelevant()) {
            return;
        }
        citations.set(citationIndex, new CitationDto(
                citation.filePath(),
                citation.startLine(),
                citation.endLine(),
                citation.language(),
                citation.code(),
                citation.commitSha(),
                true));
        message.setCitations(citationMapper.toJson(citations));
        chatMessageRepository.save(message);
    }

    @Transactional
    public ChatMessageResponse saveAnswerFeedback(
            UUID userId, UUID messageId, ChatAnswerFeedbackRequest request) {
        ChatMessage message = chatMessageRepository.findById(messageId)
                .orElseThrow(() -> new NotFoundException("Chat message not found"));
        requireSession(userId, message.getSessionId());
        if (message.getRole() != MessageRole.ASSISTANT) {
            throw new BadRequestException("Feedback can only be added to assistant answers");
        }
        if (request.rating() == ChatAnswerFeedbackRating.NOT_HELPFUL && request.reason() == null) {
            throw new BadRequestException("Choose a reason for negative feedback");
        }
        if (request.rating() == ChatAnswerFeedbackRating.HELPFUL && request.reason() != null) {
            throw new BadRequestException("Positive feedback cannot include a negative reason");
        }
        message.setAnswerFeedbackRating(request.rating());
        message.setAnswerFeedbackReason(request.reason());
        return toMessageResponse(chatMessageRepository.save(message));
    }

    @Transactional(readOnly = true)
    public ChatSession requireSession(UUID userId, UUID sessionId) {
        return chatSessionRepository.findByIdAndUserId(sessionId, userId)
                .orElseThrow(() -> new NotFoundException("Chat session not found"));
    }

    public SseEmitter streamReply(
            UUID userId,
            UUID sessionId,
            String userContent,
            UUID clientMessageId) {
        return streamReply(userId, sessionId, userContent, clientMessageId, false);
    }

    public SseEmitter streamReply(
            UUID userId,
            UUID sessionId,
            String userContent,
            UUID clientMessageId,
            boolean broaderSearch) {
        // 1. Ensure the session exists and the repo is indexed
        ChatSession session = requireSession(userId, sessionId);
        Repository repo = repoService.requireOwned(session.getRepositoryId(), userId);
        if (repo.getIndexStatus() != IndexStatus.READY) {
            throw new BadRequestException("Repository is not ready for chat");
        }

        // 2. Persist the user's message
        ChatMessage userMessage = getOrCreateUserMessage(session.getId(), userContent, clientMessageId);

        // 3. RAG retrieval — find code chunks similar to the question
        var retrievedContext = codeContextRetriever.retrieve(repo.getId(), userContent, broaderSearch);

        if (!retrievedContext.hasRelevantCode()) {
            return chatStreamHandler.streamNoRelevantCode(
                    session.getId(),
                    toMessageResponse(userMessage));
        }

        // 4. Build LLM prompts from retrieved context + question
        String systemPrompt = chatPromptBuilder.systemPrompt(repo.getFullName());
        String userPrompt = chatPromptBuilder.userPrompt(retrievedContext.contextText(), userContent);

        // 5. Stream the configured model response to the client (SSE)
        return chatStreamHandler.stream(
                session.getId(),
                toMessageResponse(userMessage),
                retrievedContext.citations(),
                systemPrompt,
                userPrompt);
    }

    private ChatMessage getOrCreateUserMessage(
            UUID sessionId,
            String userContent,
            UUID clientMessageId) {
        if (clientMessageId == null) {
            return saveUserMessage(sessionId, userContent, null);
        }

        return chatMessageRepository.findByClientMessageId(clientMessageId)
                .map(existing -> {
                    if (!sessionId.equals(existing.getSessionId())
                            || existing.getRole() != MessageRole.USER
                            || !userContent.equals(existing.getContent())) {
                        throw new BadRequestException("Message request ID has already been used");
                    }
                    return existing;
                })
                .orElseGet(() -> saveUserMessage(sessionId, userContent, clientMessageId));
    }

    private ChatMessage saveUserMessage(UUID sessionId, String userContent, UUID clientMessageId) {
        return chatMessageRepository.save(ChatMessage.builder()
                .sessionId(sessionId)
                .role(MessageRole.USER)
                .content(userContent)
                .clientMessageId(clientMessageId)
                .build());
    }

    private ChatSessionResponse toSessionResponse(ChatSession session) {
        return new ChatSessionResponse(
                session.getId(),
                session.getRepositoryId(),
                session.getTitle(),
                session.getCreatedAt());
    }

    private ChatMessageResponse toMessageResponse(ChatMessage message) {
        return new ChatMessageResponse(
                message.getId(),
                message.getRole(),
                message.getContent(),
                citationMapper.fromJson(message.getCitations()),
                message.getCreatedAt(),
                Boolean.TRUE.equals(message.getNoRelevantCode()),
                message.getClientMessageId(),
                message.getAnswerFeedbackRating(),
                message.getAnswerFeedbackReason());
    }

    private static String answerExcerpt(String content) {
        String excerpt = content == null ? "" : content.replaceAll("\\s+", " ").trim();
        return excerpt.length() <= 240 ? excerpt : excerpt.substring(0, 237) + "...";
    }
}
