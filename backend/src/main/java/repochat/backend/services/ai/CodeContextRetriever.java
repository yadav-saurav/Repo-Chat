package repochat.backend.services.ai;

import org.springframework.stereotype.Service;

import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.ai.vectorstore.filter.FilterExpressionBuilder;
import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class CodeContextRetriever {
    private static final String NO_MATCHES = "(no matching code chunks passed the relevance threshold)";

    private final VectorStore vectorStore;
    private final CitationMapper citationMapper; 

    public RetrievedContext retrieve(UUID repositoryId, String question) {
        return retrieve(repositoryId, question, false);
    }

    public RetrievedContext retrieve(UUID repositoryId, String question, boolean broaderSearch) {
        var filter = new FilterExpressionBuilder()
                .eq(RagSettings.METADATA_REPO_ID, repositoryId.toString())
                .build();

        var search = SearchRequest.builder()
                .query(question)
                .topK(RagSettings.TOP_K_CHUNKS)
                .similarityThreshold(broaderSearch
                        ? RagSettings.BROADER_SEARCH_SIMILARITY_THRESHOLD
                        : RagSettings.MIN_SIMILARITY_THRESHOLD)
                .filterExpression(filter)
                .build();

        var documents = vectorStore.similaritySearch(search);

        var citations = documents.stream()
                .map(citationMapper::fromDocument)
                .distinct()
                .toList();

        var contextText = documents.stream()
                .map(Document::getText)
                .collect(Collectors.joining("\n\n---\n\n"));

        if (contextText.isBlank()) {
            contextText = NO_MATCHES;
        }

        return new RetrievedContext(citations, contextText, !documents.isEmpty());
    }
}