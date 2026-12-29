package repochat.backend.services.indexing;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.ai.vectorstore.filter.Filter;

import repochat.backend.entity.IndexStatus;
import repochat.backend.entity.Repository;
import repochat.backend.repository.RepositoryRepository;

class IndexingAttemptWriterTest {
    private final RepositoryRepository repositoryRepository = mock(RepositoryRepository.class);
    private final VectorStore vectorStore = mock(VectorStore.class);
    private final IndexingAttemptWriter writer = new IndexingAttemptWriter(repositoryRepository, vectorStore);

    @Test
    void doesNotWriteVectorsForASupersededAttempt() {
        UUID repoId = UUID.randomUUID();
        UUID currentAttemptId = UUID.randomUUID();
        Repository repository = Repository.builder()
                .indexStatus(IndexStatus.INDEXING)
                .indexAttemptId(currentAttemptId)
                .build();
        when(repositoryRepository.findByIdForUpdate(repoId)).thenReturn(Optional.of(repository));

        assertFalse(writer.addVectors(repoId, UUID.randomUUID(), List.of()));

        verify(vectorStore, never()).add(anyList());
    }

    @Test
    void surfacesFailureToClearExistingChunks() {
        UUID repoId = UUID.randomUUID();
        UUID attemptId = UUID.randomUUID();
        Repository repository = Repository.builder()
                .indexStatus(IndexStatus.INDEXING)
                .indexAttemptId(attemptId)
                .build();
        when(repositoryRepository.findByIdForUpdate(repoId)).thenReturn(Optional.of(repository));
        doThrow(new IllegalStateException("vector store unavailable"))
                .when(vectorStore).delete(any(Filter.Expression.class));

        IllegalStateException exception = assertThrows(
                IllegalStateException.class,
                () -> writer.deleteExistingVectors(repoId, attemptId));

        assertTrue(exception.getMessage().contains("Could not clear existing repository chunks"));
        assertTrue(exception.getMessage().contains("vector store unavailable"));
    }
}
