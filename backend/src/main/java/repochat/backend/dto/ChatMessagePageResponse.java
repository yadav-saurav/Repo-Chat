package repochat.backend.dto;

import java.util.List;

public record ChatMessagePageResponse(
        List<ChatMessageResponse> messages,
        int page,
        int pageSize,
        boolean hasMore) {
}
