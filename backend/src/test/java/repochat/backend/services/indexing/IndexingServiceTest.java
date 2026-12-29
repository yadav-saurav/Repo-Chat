package repochat.backend.services.indexing;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.ai.document.Document;
import org.springframework.test.util.ReflectionTestUtils;

import repochat.backend.entity.IndexStatus;
import repochat.backend.entity.IndexingJob;
import repochat.backend.entity.IndexingJobStatus;
import repochat.backend.entity.Repository;
import repochat.backend.entity.User;
import repochat.backend.exceptions.BadRequestException;
import repochat.backend.repository.RepositoryRepository;
import repochat.backend.repository.IndexingJobRepository;
import repochat.backend.services.UserService;
import repochat.backend.services.github.GitHubRateLimiter;
import repochat.backend.services.github.GithubApiClient;

@ExtendWith(MockitoExtension.class)
class IndexingServiceTest {

    @Mock
    private RepositoryRepository repositoryRepository;

    @Mock
    private IndexingJobRepository indexingJobRepository;

    @Mock
    private UserService userService;

    @Mock
    private GithubApiClient gitHubApiClient;

    @Mock
    private CodeFileFilter fileFilter;

    @Mock
    private CodeChunker codeChunker;

    @Mock
    private GitHubRateLimiter rateLimiter;

    @Mock
    private IndexingActivityRegistry indexingActivityRegistry;

    @Mock
    private IndexingAttemptWriter indexingAttemptWriter;

    @InjectMocks
    private IndexingService indexingService;

    @BeforeEach
    void allowSuccessfulIndexAttemptOperations() {
        lenient().when(indexingActivityRegistry.start(any(), any())).thenReturn(true);
        lenient().when(indexingAttemptWriter.deleteExistingVectors(any(), any())).thenReturn(true);
        lenient().when(indexingAttemptWriter.addVectors(any(), any(), anyList())).thenReturn(true);
        lenient().when(indexingAttemptWriter.updateProgress(any(), any(), anyInt(), anyInt(), anyInt(), any()))
                .thenAnswer(invocation -> {
                    Repository repo = repositoryRepository.findById(invocation.getArgument(0)).orElseThrow();
                    repo.setFilesTotal(invocation.getArgument(2));
                    repo.setFilesProcessed(invocation.getArgument(3));
                    repo.setChunkCount(invocation.getArgument(4));
                    return true;
                });
        lenient().when(indexingAttemptWriter.markReady(
                any(), any(), anyInt(), anyInt(), anyInt(), any(), any(), anyInt()))
                .thenAnswer(invocation -> {
                    Repository repo = repositoryRepository.findById(invocation.getArgument(0)).orElseThrow();
                    repo.setIndexStatus(IndexStatus.READY);
                    repo.setFilesTotal(invocation.getArgument(2));
                    repo.setFilesProcessed(invocation.getArgument(3));
                    repo.setChunkCount(invocation.getArgument(4));
                    repo.setIndexedTreeSha(invocation.getArgument(5));
                    repo.setIndexedCommitSha(invocation.getArgument(6));
                    repo.setIndexVersion(invocation.getArgument(7));
                    repo.setRetryRequiresRebuild(false);
                    repo.setIndexAttemptId(null);
                    return true;
                });
        lenient().when(indexingAttemptWriter.markReadyUnchanged(any(), any()))
                .thenAnswer(invocation -> {
                    Repository repo = repositoryRepository.findById(invocation.getArgument(0)).orElseThrow();
                    repo.setIndexStatus(IndexStatus.READY);
                    repo.setRetryRequiresRebuild(false);
                    repo.setIndexAttemptId(null);
                    return true;
                });
        lenient().when(indexingAttemptWriter.markFailed(any(), any(), any()))
                .thenAnswer(invocation -> {
                    Repository repo = repositoryRepository.findById(invocation.getArgument(0)).orElseThrow();
                    repo.setIndexStatus(IndexStatus.FAILED);
                    repo.setIndexAttemptId(null);
                    repo.setErrorMessage(invocation.getArgument(2));
                    return true;
                });
    }

    @Test
    void skipsEmbeddingWhenRepositoryTreeHasNotChanged() {
        UUID repoId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        Repository repo = Repository.builder()
                .id(repoId)
                .userId(userId)
                .owner("owner")
                .name("repo")
                .fullName("owner/repo")
                .defaultBranch("main")
                .indexedTreeSha("unchanged-tree")
                .indexVersion(2)
                .indexStatus(IndexStatus.READY)
                .filesTotal(4)
                .filesProcessed(4)
                .chunkCount(9)
                .build();
        User user = User.builder().accessToken("encrypted-token").build();

        when(repositoryRepository.findByIdAndUserIdForUpdate(repoId, userId)).thenReturn(Optional.of(repo));
        when(repositoryRepository.save(repo)).thenReturn(repo);
        when(repositoryRepository.findById(repoId)).thenReturn(Optional.of(repo));
        when(userService.requiredById(userId)).thenReturn(user);
        when(userService.decryptAccessToken(user)).thenReturn("github-token");
        when(gitHubApiClient.getCommit("github-token", "owner", "repo", "main"))
                .thenReturn(commit("commit-sha", "unchanged-tree"));
        when(gitHubApiClient.getRepoTree("github-token", "owner", "repo", "unchanged-tree"))
                .thenReturn(Map.of("sha", "unchanged-tree", "tree", List.of()));

        indexingService.startIndexing(repoId, userId);
        indexingService.processAttempt(repoId, userId, repo.getIndexAttemptId());

        assertEquals(IndexStatus.READY, repo.getIndexStatus());
        assertEquals(4, repo.getFilesTotal());
        assertEquals(4, repo.getFilesProcessed());
        assertEquals(9, repo.getChunkCount());
        assertNotNull(repo.getIndexStartedAt());
        assertNotNull(repo.getIndexProgressUpdatedAt());
        verify(indexingAttemptWriter, never()).deleteExistingVectors(any(), any());
    }

    @Test
    void fetchesAndStoresSourceAtTheIndexedCommit() {
        UUID repoId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        Repository repo = Repository.builder()
                .id(repoId)
                .userId(userId)
                .owner("owner")
                .name("repo")
                .fullName("owner/repo")
                .defaultBranch("main")
                .indexedTreeSha("old-tree")
                .indexVersion(1)
                .indexStatus(IndexStatus.READY)
                .build();
        User user = User.builder().accessToken("encrypted-token").build();
        String commitSha = "0123456789abcdef0123456789abcdef01234567";
        String treeSha = "abcdef0123456789abcdef0123456789abcdef01";
        String path = "src/Example.java";
        String source = "class Example {}";
        Document chunk = new Document(source, Map.of("commitSha", commitSha));

        ReflectionTestUtils.setField(indexingService, "maxFileBytes", 102400L);
        when(repositoryRepository.findByIdAndUserIdForUpdate(repoId, userId)).thenReturn(Optional.of(repo));
        when(repositoryRepository.save(repo)).thenReturn(repo);
        when(repositoryRepository.findById(repoId)).thenReturn(Optional.of(repo));
        when(userService.requiredById(userId)).thenReturn(user);
        when(userService.decryptAccessToken(user)).thenReturn("github-token");
        when(gitHubApiClient.getCommit("github-token", "owner", "repo", "main"))
                .thenReturn(commit(commitSha, treeSha));
        when(gitHubApiClient.getRepoTree("github-token", "owner", "repo", treeSha))
                .thenReturn(Map.of("sha", treeSha, "tree", List.of(
                        Map.of("type", "blob", "path", path, "size", source.length()))));
        when(fileFilter.isEligible(path, source.length(), 102400)).thenReturn(true);
        when(gitHubApiClient.getFileContent("github-token", "owner", "repo", path, commitSha))
                .thenReturn(source);
        when(codeChunker.chunkFile(repoId.toString(), path, source, commitSha))
                .thenReturn(List.of(chunk));

        indexingService.startIndexing(repoId, userId);
        UUID attemptId = repo.getIndexAttemptId();
        indexingService.processAttempt(repoId, userId, repo.getIndexAttemptId());

        assertEquals(IndexStatus.READY, repo.getIndexStatus());
        assertEquals(commitSha, repo.getIndexedCommitSha());
        assertEquals(2, repo.getIndexVersion());
        verify(gitHubApiClient).getFileContent("github-token", "owner", "repo", path, commitSha);
        verify(codeChunker).chunkFile(repoId.toString(), path, source, commitSha);
        verify(indexingAttemptWriter).addVectors(repoId, attemptId, List.of(chunk));
    }

    @Test
    void retriesFailedIndexByRebuildingEvenWhenTheIndexedTreeIsUnchanged() {
        UUID repoId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        Repository repo = Repository.builder()
                .id(repoId)
                .userId(userId)
                .owner("owner")
                .name("repo")
                .fullName("owner/repo")
                .defaultBranch("main")
                .indexedTreeSha("unchanged-tree")
                .indexedCommitSha("previous-commit")
                .indexVersion(2)
                .indexStatus(IndexStatus.FAILED)
                .filesTotal(4)
                .filesProcessed(2)
                .chunkCount(5)
                .build();
        User user = User.builder().accessToken("encrypted-token").build();
        String commitSha = "0123456789abcdef0123456789abcdef01234567";
        String path = "src/Example.java";
        String source = "class Example {}";
        Document chunk = new Document(source, Map.of("commitSha", commitSha));

        ReflectionTestUtils.setField(indexingService, "maxFileBytes", 102400L);
        when(repositoryRepository.findByIdAndUserIdForUpdate(repoId, userId)).thenReturn(Optional.of(repo));
        when(repositoryRepository.save(repo)).thenReturn(repo);
        when(repositoryRepository.findById(repoId)).thenReturn(Optional.of(repo));
        when(userService.requiredById(userId)).thenReturn(user);
        when(userService.decryptAccessToken(user)).thenReturn("github-token");
        when(gitHubApiClient.getCommit("github-token", "owner", "repo", "main"))
                .thenReturn(commit(commitSha, "unchanged-tree"));
        when(gitHubApiClient.getRepoTree("github-token", "owner", "repo", "unchanged-tree"))
                .thenReturn(Map.of("sha", "unchanged-tree", "tree", List.of(
                        Map.of("type", "blob", "path", path, "size", source.length()))));
        when(fileFilter.isEligible(path, source.length(), 102400)).thenReturn(true);
        when(gitHubApiClient.getFileContent("github-token", "owner", "repo", path, commitSha))
                .thenReturn(source);
        when(codeChunker.chunkFile(repoId.toString(), path, source, commitSha))
                .thenReturn(List.of(chunk));

        indexingService.startIndexing(repoId, userId);
        UUID attemptId = repo.getIndexAttemptId();
        assertEquals(0, repo.getFilesProcessed());
        assertEquals(0, repo.getChunkCount());
        indexingService.processAttempt(repoId, userId, attemptId);

        assertEquals(IndexStatus.READY, repo.getIndexStatus());
        assertEquals(Boolean.FALSE, repo.getRetryRequiresRebuild());
        verify(indexingAttemptWriter).deleteExistingVectors(repoId, attemptId);
        verify(gitHubApiClient).getFileContent("github-token", "owner", "repo", path, commitSha);
        verify(indexingAttemptWriter).addVectors(repoId, attemptId, List.of(chunk));
    }

    @Test
    void reportsFailureAndStopsWhenExistingChunksCannotBeCleared() {
        UUID repoId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        Repository repo = Repository.builder()
                .id(repoId)
                .userId(userId)
                .owner("owner")
                .name("repo")
                .fullName("owner/repo")
                .defaultBranch("main")
                .indexStatus(IndexStatus.FAILED)
                .build();
        User user = User.builder().accessToken("encrypted-token").build();

        when(repositoryRepository.findByIdAndUserIdForUpdate(repoId, userId)).thenReturn(Optional.of(repo));
        when(repositoryRepository.save(repo)).thenReturn(repo);
        when(repositoryRepository.findById(repoId)).thenReturn(Optional.of(repo));
        when(userService.requiredById(userId)).thenReturn(user);
        when(userService.decryptAccessToken(user)).thenReturn("github-token");
        when(gitHubApiClient.getCommit("github-token", "owner", "repo", "main"))
                .thenReturn(commit("commit-sha", "tree-sha"));
        when(gitHubApiClient.getRepoTree("github-token", "owner", "repo", "tree-sha"))
                .thenReturn(Map.of("sha", "tree-sha", "tree", List.of()));
        doAnswer(invocation -> {
            throw new IllegalStateException("Could not clear existing repository chunks");
        }).when(indexingAttemptWriter).deleteExistingVectors(eq(repoId), any());

        indexingService.startIndexing(repoId, userId);
        indexingService.processAttempt(repoId, userId, repo.getIndexAttemptId());

        assertEquals(IndexStatus.FAILED, repo.getIndexStatus());
        org.junit.jupiter.api.Assertions.assertTrue(
                repo.getErrorMessage().contains("Could not clear existing repository chunks"));
        verify(indexingAttemptWriter, never()).addVectors(any(), any(), anyList());
    }

    @Test
    void marksTheIndexFailedInsteadOfSkippingAFileFetchError() {
        UUID repoId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        Repository repo = Repository.builder()
                .id(repoId)
                .userId(userId)
                .owner("owner")
                .name("repo")
                .fullName("owner/repo")
                .defaultBranch("main")
                .indexedTreeSha("previous-tree")
                .indexStatus(IndexStatus.READY)
                .build();
        User user = User.builder().accessToken("encrypted-token").build();
        String path = "src/Example.java";
        String commitSha = "0123456789abcdef0123456789abcdef01234567";

        ReflectionTestUtils.setField(indexingService, "maxFileBytes", 102400L);
        when(repositoryRepository.findByIdAndUserIdForUpdate(repoId, userId)).thenReturn(Optional.of(repo));
        when(repositoryRepository.save(repo)).thenReturn(repo);
        when(repositoryRepository.findById(repoId)).thenReturn(Optional.of(repo));
        when(userService.requiredById(userId)).thenReturn(user);
        when(userService.decryptAccessToken(user)).thenReturn("github-token");
        when(gitHubApiClient.getCommit("github-token", "owner", "repo", "main"))
                .thenReturn(commit(commitSha, "current-tree"));
        when(gitHubApiClient.getRepoTree("github-token", "owner", "repo", "current-tree"))
                .thenReturn(Map.of("sha", "current-tree", "tree", List.of(
                        Map.of("type", "blob", "path", path, "size", 20))));
        when(fileFilter.isEligible(path, 20, 102400)).thenReturn(true);
        when(gitHubApiClient.getFileContent("github-token", "owner", "repo", path, commitSha))
                .thenThrow(new IllegalStateException("GitHub API unavailable"));

        indexingService.startIndexing(repoId, userId);
        indexingService.processAttempt(repoId, userId, repo.getIndexAttemptId());

        assertEquals(IndexStatus.FAILED, repo.getIndexStatus());
        org.junit.jupiter.api.Assertions.assertTrue(
                repo.getErrorMessage().contains(path)
                        && repo.getErrorMessage().contains("GitHub API unavailable"));
        verify(indexingAttemptWriter, never()).addVectors(any(), any(), anyList());
    }

    @Test
    void allowsAStaleInterruptedIndexToRestartWithAFullRebuild() {
        UUID repoId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        Instant lastProgress = Instant.now().minusSeconds(600);
        Repository repo = Repository.builder()
                .id(repoId)
                .userId(userId)
                .indexStatus(IndexStatus.INDEXING)
                .indexStartedAt(lastProgress)
                .indexProgressUpdatedAt(lastProgress)
                .filesTotal(12)
                .filesProcessed(7)
                .chunkCount(20)
                .build();
        ReflectionTestUtils.setField(indexingService, "indexingStaleAfterSeconds", 300L);
        when(repositoryRepository.findByIdAndUserIdForUpdate(repoId, userId)).thenReturn(Optional.of(repo));
        when(repositoryRepository.save(repo)).thenReturn(repo);

        Repository restarted = indexingService.startIndexing(repoId, userId);

        assertEquals(IndexStatus.INDEXING, restarted.getIndexStatus());
        assertEquals(Boolean.TRUE, restarted.getRetryRequiresRebuild());
        assertEquals(0, restarted.getFilesProcessed());
        assertEquals(0, restarted.getChunkCount());
        assertNotNull(restarted.getIndexAttemptId());
        verify(indexingJobRepository).save(any());
    }

    @Test
    void persistsNewIndexAttemptsAsQueuedJobs() {
        UUID repoId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        Repository repo = Repository.builder()
                .id(repoId)
                .userId(userId)
                .indexStatus(IndexStatus.PENDING)
                .build();
        when(repositoryRepository.findByIdAndUserIdForUpdate(repoId, userId)).thenReturn(Optional.of(repo));
        when(repositoryRepository.save(repo)).thenReturn(repo);

        Repository started = indexingService.startIndexing(repoId, userId);

        org.mockito.ArgumentCaptor<IndexingJob> job = org.mockito.ArgumentCaptor.forClass(IndexingJob.class);
        verify(indexingJobRepository).save(job.capture());
        assertEquals(started.getIndexAttemptId(), job.getValue().getId());
        assertEquals(repoId, job.getValue().getRepositoryId());
        assertEquals(userId, job.getValue().getUserId());
        assertEquals(IndexingJobStatus.QUEUED, job.getValue().getStatus());
    }

    @Test
    void doesNotAllowRestartingAStaleIndexWhileItsWorkerIsStillActive() {
        UUID repoId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        Instant lastProgress = Instant.now().minusSeconds(600);
        Repository repo = Repository.builder()
                .id(repoId)
                .userId(userId)
                .indexStatus(IndexStatus.INDEXING)
                .indexStartedAt(lastProgress)
                .indexProgressUpdatedAt(lastProgress)
                .build();
        ReflectionTestUtils.setField(indexingService, "indexingStaleAfterSeconds", 300L);
        when(repositoryRepository.findByIdAndUserIdForUpdate(repoId, userId)).thenReturn(Optional.of(repo));
        when(indexingActivityRegistry.isActive(repoId)).thenReturn(true);

        assertThrows(BadRequestException.class, () -> indexingService.startIndexing(repoId, userId));

        verify(indexingActivityRegistry, never()).start(any(), any());
    }

    @Test
    void reindexesAnUnchangedRepositoryWhenCitationMetadataIsOutdated() {
        UUID repoId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        Repository repo = Repository.builder()
                .id(repoId)
                .userId(userId)
                .owner("owner")
                .name("repo")
                .fullName("owner/repo")
                .defaultBranch("main")
                .indexedTreeSha("unchanged-tree")
                .indexStatus(IndexStatus.READY)
                .build();
        User user = User.builder().accessToken("encrypted-token").build();

        when(repositoryRepository.findByIdAndUserIdForUpdate(repoId, userId)).thenReturn(Optional.of(repo));
        when(repositoryRepository.save(repo)).thenReturn(repo);
        when(repositoryRepository.findById(repoId)).thenReturn(Optional.of(repo));
        when(userService.requiredById(userId)).thenReturn(user);
        when(userService.decryptAccessToken(user)).thenReturn("github-token");
        when(gitHubApiClient.getCommit("github-token", "owner", "repo", "main"))
                .thenReturn(commit("commit-sha", "unchanged-tree"));
        when(gitHubApiClient.getRepoTree("github-token", "owner", "repo", "unchanged-tree"))
                .thenReturn(Map.of("sha", "unchanged-tree", "tree", List.of()));

        indexingService.startIndexing(repoId, userId);
        indexingService.processAttempt(repoId, userId, repo.getIndexAttemptId());

        assertEquals(2, repo.getIndexVersion());
        assertEquals("commit-sha", repo.getIndexedCommitSha());
        assertEquals(IndexStatus.READY, repo.getIndexStatus());
    }

    private static Map<String, Object> commit(String commitSha, String treeSha) {
        return Map.of(
                "sha", commitSha,
                "commit", Map.of("tree", Map.of("sha", treeSha)));
    }
}
