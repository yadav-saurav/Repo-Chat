package repochat.backend.services;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import repochat.backend.entity.IndexStatus;
import repochat.backend.entity.Repository;
import repochat.backend.entity.User;
import repochat.backend.repository.RepositoryRepository;
import repochat.backend.repository.IndexingJobRepository;
import repochat.backend.services.github.GithubApiClient;
import repochat.backend.services.indexing.IndexingActivityRegistry;

@ExtendWith(MockitoExtension.class)
class RepoServiceTest {

    @Mock
    private RepositoryRepository repositoryRepository;

    @Mock
    private IndexingJobRepository indexingJobRepository;

    @Mock
    private UserService userService;

    @Mock
    private GithubApiClient gitHubApiClient;

    @Mock
    private IndexingActivityRegistry indexingActivityRegistry;

    @InjectMocks
    private RepoService repoService;

    @Test
    void reportsWhenDefaultBranchHasMovedSinceIndexing() {
        UUID repositoryId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        String indexedCommitSha = "0123456789abcdef0123456789abcdef01234567";
        String currentCommitSha = "abcdef0123456789abcdef0123456789abcdef01";
        Repository repository = repository(repositoryId, userId, indexedCommitSha);
        User user = User.builder().accessToken("encrypted-token").build();
        when(repositoryRepository.findByIdAndUserId(repositoryId, userId))
                .thenReturn(Optional.of(repository));
        when(userService.requiredById(userId)).thenReturn(user);
        when(userService.decryptAccessToken(user)).thenReturn("github-token");
        when(gitHubApiClient.getCommit("github-token", "owner", "repo", "main"))
                .thenReturn(Map.of("sha", currentCommitSha));

        var result = repoService.checkFreshness(repositoryId, userId);

        assertEquals(indexedCommitSha, result.indexedCommitSha());
        assertEquals(currentCommitSha, result.currentCommitSha());
        assertFalse(result.upToDate());
        assertNotNull(result.checkedAt());
        verify(gitHubApiClient).getCommit("github-token", "owner", "repo", "main");
    }

    @Test
    void reportsWhenDefaultBranchStillMatchesTheIndexedCommit() {
        UUID repositoryId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        String indexedCommitSha = "0123456789abcdef0123456789abcdef01234567";
        Repository repository = repository(repositoryId, userId, indexedCommitSha);
        User user = User.builder().accessToken("encrypted-token").build();
        when(repositoryRepository.findByIdAndUserId(repositoryId, userId))
                .thenReturn(Optional.of(repository));
        when(userService.requiredById(userId)).thenReturn(user);
        when(userService.decryptAccessToken(user)).thenReturn("github-token");
        when(gitHubApiClient.getCommit("github-token", "owner", "repo", "main"))
                .thenReturn(Map.of("sha", indexedCommitSha.toUpperCase()));

        var result = repoService.checkFreshness(repositoryId, userId);

        assertTrue(result.upToDate());
    }

    @Test
    void offersRetryForStaleIndexingOnlyWhenNoWorkerIsActive() {
        UUID repositoryId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        Repository repository = Repository.builder()
                .id(repositoryId)
                .userId(userId)
                .indexStatus(IndexStatus.INDEXING)
                .indexProgressUpdatedAt(Instant.now().minusSeconds(301))
                .build();
        ReflectionTestUtils.setField(repoService, "indexingStaleAfterSeconds", 300L);
        when(indexingActivityRegistry.isActive(repositoryId)).thenReturn(false, true);

        assertTrue(repoService.toResponse(repository).indexRetryAvailable());
        assertFalse(repoService.toResponse(repository).indexRetryAvailable());
    }

    private static Repository repository(UUID repositoryId, UUID userId, String indexedCommitSha) {
        return Repository.builder()
                .id(repositoryId)
                .userId(userId)
                .owner("owner")
                .name("repo")
                .defaultBranch("main")
                .indexedCommitSha(indexedCommitSha)
                .build();
    }
}
