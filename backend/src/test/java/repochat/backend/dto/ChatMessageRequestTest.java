package repochat.backend.dto;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.json.JsonMapper;
import org.junit.jupiter.api.Test;

class ChatMessageRequestTest {

    private final JsonMapper objectMapper = JsonMapper.builder()
            .enable(DeserializationFeature.FAIL_ON_NULL_FOR_PRIMITIVES)
            .build();

    @Test
    void treatsNullAndMissingBroaderSearchAsDisabled() throws JsonProcessingException {
        ChatMessageRequest nullValue = objectMapper.readValue(
                """
                        {"content":"Question?","broaderSearch":null}
                        """,
                ChatMessageRequest.class);
        ChatMessageRequest missingValue = objectMapper.readValue(
                """
                        {"content":"Question?"}
                        """,
                ChatMessageRequest.class);

        assertFalse(nullValue.isBroaderSearch());
        assertFalse(missingValue.isBroaderSearch());
    }

    @Test
    void enablesBroaderSearchOnlyWhenRequested() throws JsonProcessingException {
        ChatMessageRequest request = objectMapper.readValue(
                """
                        {"content":"Question?","broaderSearch":true}
                        """,
                ChatMessageRequest.class);

        assertTrue(request.isBroaderSearch());
    }
}
