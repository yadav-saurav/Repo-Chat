package repochat.backend.controllers;

import java.util.List;
import java.util.UUID;

import org.springframework.http.MediaType;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import repochat.backend.dto.ChatMessageRequest;
import repochat.backend.dto.ChatAnswerFeedbackRequest;
import repochat.backend.dto.ChatMessageResponse;
import repochat.backend.dto.ChatMessagePageResponse;
import repochat.backend.dto.CitationFeedbackDto;
import repochat.backend.dto.ChatSessionResponse;
import repochat.backend.dto.CreateChatSessionRequest;
import repochat.backend.dto.RenameChatSessionRequest;
import repochat.backend.security.CurrentUser;
import repochat.backend.services.ChatService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

@RestController
@RequestMapping("/api/chat")
@RequiredArgsConstructor
public class ChatController {

    private final CurrentUser currentUser;
    private final ChatService chatService;

    @Value("${app.chat.history.page-size:50}")
    private int defaultHistoryPageSize;

    @PostMapping("/sessions")
    public ResponseEntity<ChatSessionResponse> createSession(
            @Valid @RequestBody CreateChatSessionRequest request) {
        UUID userId = currentUser.require().getId();
        return ResponseEntity.ok(chatService.createSession(userId, request));
    }

    @GetMapping("/sessions")
    public List<ChatSessionResponse> listSessions(@RequestParam UUID repositoryId) {
        UUID userId = currentUser.require().getId();
        return chatService.listSessions(userId, repositoryId);
    }

    @GetMapping("/repositories/{repositoryId}/citation-feedback")
    public List<CitationFeedbackDto> listCitationFeedback(@PathVariable UUID repositoryId) {
        UUID userId = currentUser.require().getId();
        return chatService.listCitationFeedback(userId, repositoryId);
    }

    @GetMapping("/sessions/{id}")
    public ChatMessagePageResponse getMessages(
            @PathVariable UUID id,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "0") int size) {
        if (page < 0) throw new repochat.backend.exceptions.BadRequestException("Page must not be negative");
        UUID userId = currentUser.require().getId();
        return chatService.getMessages(userId, id, page, size <= 0 ? defaultHistoryPageSize : size);
    }

    @PatchMapping("/sessions/{id}")
    public ChatSessionResponse renameSession(
            @PathVariable UUID id,
            @Valid @RequestBody RenameChatSessionRequest request) {
        UUID userId = currentUser.require().getId();
        return chatService.renameSession(userId, id, request.title());
    }

    @DeleteMapping("/sessions/{id}")
    public ResponseEntity<Void> deleteSession(@PathVariable UUID id) {
        UUID userId = currentUser.require().getId();
        chatService.deleteSession(userId, id);
        return ResponseEntity.noContent().build();
    }

    @PostMapping(value = "/sessions/{id}/messages", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter sendMessage(
            @PathVariable UUID id,
            @Valid @RequestBody ChatMessageRequest request) {
        UUID userId = currentUser.require().getId();
            return chatService.streamReply(
                    userId,
                    id,
                    request.content(),
                    request.clientMessageId(),
                    request.isBroaderSearch());
    }

    @PostMapping("/messages/{messageId}/citations/{citationIndex}/irrelevant")
    public ResponseEntity<Void> flagCitationIrrelevant(
            @PathVariable UUID messageId,
            @PathVariable int citationIndex) {
        UUID userId = currentUser.require().getId();
        chatService.flagCitationIrrelevant(userId, messageId, citationIndex);
        return ResponseEntity.noContent().build();
    }

    @PutMapping("/messages/{messageId}/feedback")
    public ChatMessageResponse saveAnswerFeedback(
            @PathVariable UUID messageId,
            @Valid @RequestBody ChatAnswerFeedbackRequest request) {
        UUID userId = currentUser.require().getId();
        return chatService.saveAnswerFeedback(userId, messageId, request);
    }
}
