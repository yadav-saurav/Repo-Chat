package repochat.backend.services.ai;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import reactor.core.publisher.SignalType;

import repochat.backend.dto.ChatMessageResponse;
import repochat.backend.dto.CitationDto;
import repochat.backend.entity.ChatMessage;
import repochat.backend.entity.MessageRole;
import repochat.backend.repository.ChatMessageRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * Generation step: call the configured Spring AI chat model and stream tokens over SSE.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class ChatStreamHandler {
    private static final String NO_RELEVANT_CODE_REPLY = """
            I couldn't find relevant code matching that question in this repository's index. \
            No chunks passed the relevance threshold, or no matching chunks are indexed. \
            Try a broader question or check that indexing completed and refresh the repository index. \
            You can also search more broadly to include weaker matches.
            """;

    private final ChatModel chatModel;
    private final ChatMessageRepository chatMessageRepository;
    private final CitationMapper citationMapper;
    private MeterRegistry meterRegistry;

    @Value("${spring.ai.model.chat:unknown}")
    private String providerName;

    @Autowired
    void setMeterRegistry(MeterRegistry meterRegistry) {
        this.meterRegistry = meterRegistry;
    }

    public SseEmitter stream(
            UUID sessionId,
            ChatMessageResponse savedUserMessage,
            List<CitationDto> citations,
            String systemPrompt,
            String userPrompt) {

        SseEmitter emitter = new SseEmitter(RagSettings.STREAM_TIMEOUT_MS);
        StringBuilder fullReply = new StringBuilder();

        try {
            emitter.send(SseEmitter.event()
                    .name("user_message")
                    .data(savedUserMessage));

            Timer.Sample providerTimer = meterRegistry == null ? null : Timer.start(meterRegistry);
            ChatClient.builder(chatModel)
                    .build()
                    .prompt()
                    .system(systemPrompt)
                    .user(userPrompt)
                    .stream()
                    .content()
                    .doFinally(signal -> recordProviderCall(providerTimer, signal))
                    .subscribe(
                            token -> appendToken(emitter, fullReply, token),
                            error -> sendError(emitter, error),
                            () -> completeStream(emitter, sessionId, fullReply, citations, false));
        } catch (Exception ex) {
            sendError(emitter, ex);
        }

        return emitter;
    }

    private void recordProviderCall(Timer.Sample sample, SignalType signal) {
        if (sample == null || meterRegistry == null) return;
        sample.stop(Timer.builder("repochat.ai.chat.request")
                .tag("provider", providerName)
                .tag("outcome", signal == SignalType.ON_COMPLETE ? "success" : "failure")
                .register(meterRegistry));
    }

    public SseEmitter streamNoRelevantCode(
            UUID sessionId,
            ChatMessageResponse savedUserMessage) {
        SseEmitter emitter = new SseEmitter(RagSettings.STREAM_TIMEOUT_MS);
        try {
            emitter.send(SseEmitter.event()
                    .name("user_message")
                    .data(savedUserMessage));
            completeStream(
                    emitter,
                    sessionId,
                    new StringBuilder(NO_RELEVANT_CODE_REPLY),
                    List.of(),
                    true);
        } catch (Exception ex) {
            sendError(emitter, ex);
        }
        return emitter;
    }

    private void appendToken(SseEmitter emitter, StringBuilder fullReply, String token) {
        fullReply.append(token);
        try {
            emitter.send(SseEmitter.event()
                    .name("token")
                    .data(token));
        } catch (Exception ex) {
            throw new IllegalStateException(ex);
        }
    }

    private void completeStream(
            SseEmitter emitter,
            UUID sessionId,
            StringBuilder fullReply,
            List<CitationDto> citations,
            boolean noRelevantCode) {
        try {
            emitter.send(SseEmitter.event().name("saving").data("[SAVE]"));
            ChatMessage assistant = chatMessageRepository.save(ChatMessage.builder()
                    .sessionId(sessionId)
                    .role(MessageRole.ASSISTANT)
                    .content(fullReply.toString())
                    .citations(citationMapper.toJson(citations))
                    .noRelevantCode(noRelevantCode)
                    .build());

            emitter.send(SseEmitter.event()
                    .name("assistant_message")
                    .data(toMessageResponse(assistant)));
            emitter.send(SseEmitter.event().name("done").data("[DONE]"));
            emitter.complete();
        } catch (Exception ex) {
            sendError(emitter, ex);
        }
    }

    private void sendError(SseEmitter emitter, Throwable error) {
        log.error("Chat stream error", error);
        try {
            emitter.send(SseEmitter.event()
                    .name("error")
                    .data(Map.of("message", userFacingError(error)),
                            MediaType.APPLICATION_JSON));
            emitter.complete();
        } catch (Exception sendFailure) {
            log.warn("Could not send chat stream error event", sendFailure);
            emitter.completeWithError(error);
        }
    }

    private String userFacingError(Throwable error) {
        StringBuilder messages = new StringBuilder();
        for (Throwable cause = error; cause != null; cause = cause.getCause()) {
            if (cause.getMessage() != null) {
                messages.append(' ').append(cause.getMessage().toLowerCase());
            }
        }
        String details = messages.toString();
        if (details.contains("429") || details.contains("rate limit") || details.contains("too many requests")) {
            return "The chat provider is rate-limited. Wait a little, then retry.";
        }
        if (details.contains("404") || details.contains("not found")) {
            return "The configured chat model or endpoint was not found. Check the provider settings.";
        }
        if (details.contains("401") || details.contains("403") || details.contains("unauthorized")) {
            return "Chat provider authentication failed. Check the API key in deployment settings.";
        }
        return "The chat response failed. Your message is saved; retry, or check the server logs if this continues.";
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
}
