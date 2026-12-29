package repochat.backend.services.ai;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;

@ExtendWith(MockitoExtension.class)
class CodeContextRetrieverTest {

    @Mock
    private VectorStore vectorStore;

    @Mock
    private CitationMapper citationMapper;

    @InjectMocks
    private CodeContextRetriever codeContextRetriever;

    @Test
    void marksEmptySearchResultsAsMissingRelevantCode() {
        UUID repositoryId = UUID.randomUUID();
        when(vectorStore.similaritySearch(any(SearchRequest.class))).thenReturn(List.of());

        RetrievedContext result = codeContextRetriever.retrieve(repositoryId, "How does routing work?");

        assertFalse(result.hasRelevantCode());
        assertEquals(
                "(no matching code chunks passed the relevance threshold)",
                result.contextText());
        ArgumentCaptor<SearchRequest> request = ArgumentCaptor.forClass(SearchRequest.class);
        verify(vectorStore).similaritySearch(request.capture());
        assertEquals(RagSettings.MIN_SIMILARITY_THRESHOLD, request.getValue().getSimilarityThreshold());
        verifyNoInteractions(citationMapper);
    }

    @Test
    void lowersTheSimilarityThresholdOnlyWhenBroadSearchIsRequested() {
        UUID repositoryId = UUID.randomUUID();
        when(vectorStore.similaritySearch(any(SearchRequest.class))).thenReturn(List.of());

        codeContextRetriever.retrieve(repositoryId, "How does routing work?", true);

        ArgumentCaptor<SearchRequest> request = ArgumentCaptor.forClass(SearchRequest.class);
        verify(vectorStore).similaritySearch(request.capture());
        assertEquals(
                RagSettings.BROADER_SEARCH_SIMILARITY_THRESHOLD,
                request.getValue().getSimilarityThreshold());
    }
}
