package repochat.backend.services.ai;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.ai.chat.model.ChatModel;

import repochat.backend.dto.ChatMessageResponse;
import repochat.backend.entity.ChatMessage;
import repochat.backend.entity.MessageRole;
import repochat.backend.repository.ChatMessageRepository;

class ChatStreamHandlerTest {

    @Test
    void persistsNoMatchReasonAndMarksItForBroaderSearch() {
        ChatMessageRepository messages = mock(ChatMessageRepository.class);
        CitationMapper citations = mock(CitationMapper.class);
        ChatModel chatModel = mock(ChatModel.class);
        ChatStreamHandler handler = new ChatStreamHandler(chatModel, messages, citations);
        UUID sessionId = UUID.randomUUID();
        ChatMessageResponse userMessage = new ChatMessageResponse(
                UUID.randomUUID(),
                MessageRole.USER,
                "Question",
                List.of(),
                java.time.Instant.now(),
                false,
                UUID.randomUUID(),
                null,
                null);

        when(citations.toJson(anyList())).thenReturn("[]");
        when(messages.save(any(ChatMessage.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(citations.fromJson("[]")).thenReturn(List.of());

        handler.streamNoRelevantCode(sessionId, userMessage);

        var savedMessage = ArgumentCaptor.forClass(ChatMessage.class);
        verify(messages).save(savedMessage.capture());
        assertTrue(savedMessage.getValue().getContent().contains("No chunks passed the relevance threshold"));
        assertTrue(Boolean.TRUE.equals(savedMessage.getValue().getNoRelevantCode()));
    }
}
