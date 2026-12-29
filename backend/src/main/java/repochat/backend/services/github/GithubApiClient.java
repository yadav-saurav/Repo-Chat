package repochat.backend.services.github;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.client.ResourceAccessException;

import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class GithubApiClient {

    private static final String API_BASE = "https://api.github.com";

    private static final ParameterizedTypeReference<List<Map<String, Object>>> LIST_MAP = new ParameterizedTypeReference<>() {
    };
    private static final ParameterizedTypeReference<Map<String, Object>> MAP = new ParameterizedTypeReference<>() {
    };

    private final RestClient.Builder restClientBuilder;

     public List<Map<String, Object>> listUserRepos(String accessToken) {
        List<Map<String, Object>> all = new ArrayList<>();
        int page = 1;
        while (page <= 10) {
            final int currentPage = page;
            List<Map<String, Object>> pageRepos = callGitHub(() -> client(accessToken)
                    .get()
                    .uri(uriBuilder -> uriBuilder
                            .path("/user/repos")
                            .queryParam("affiliation", "owner,collaborator,organization_member")
                            .queryParam("sort", "updated")
                            .queryParam("per_page", 100)
                            .queryParam("page", currentPage)
                            .build())
                    .retrieve()
                    .body(LIST_MAP));
            if (pageRepos == null || pageRepos.isEmpty()) {
                break;
            }
            all.addAll(pageRepos);
            if (pageRepos.size() < 100) {
                break;
            }
            page++;
        }
        return all;
    }

    public Map<String, Object> getRepoTree(String accessToken, String owner, String repo, String treeSha) {
        return callGitHub(() -> client(accessToken)
                .get()
                .uri("/repos/{owner}/{repo}/git/trees/{treeSha}?recursive=1", owner, repo, treeSha)
                .retrieve()
                .body(MAP));
    }

    public Map<String, Object> getCommit(String accessToken, String owner, String repo, String ref) {
        return callGitHub(() -> client(accessToken)
                .get()
                .uri("/repos/{owner}/{repo}/commits/{ref}", owner, repo, ref)
                .retrieve()
                .body(MAP));
    }

    public String getFileContent(String accessToken, String owner, String repo, String path, String ref) {
        Map<String, Object> body = callGitHub(() -> client(accessToken)
                .get()
                .uri(uriBuilder -> uriBuilder
                        .path("/repos/{owner}/{repo}/contents/{path}")
                        .queryParam("ref", ref)
                        .build(owner, repo, path))
                .retrieve()
                .body(MAP));
        if (body == null) {
            return null;
        }
        Object encoding = body.get("encoding");
        Object content = body.get("content");
        if (content == null) {
            return null;
        }
        if ("base64".equals(String.valueOf(encoding))) {
            String raw = String.valueOf(content).replaceAll("\\s", "");
            return new String(Base64.getDecoder().decode(raw), StandardCharsets.UTF_8);
        }
        return String.valueOf(content);
    }

    private <T> T callGitHub(Supplier<T> request) {
        try {
            return request.get();
        } catch (RestClientResponseException ex) {
            int status = ex.getStatusCode().value();
            String message = switch (status) {
                case 401 -> "GitHub rejected the saved access token. Reconnect your GitHub account and retry.";
                case 403, 429 -> ex.getResponseHeaders() != null
                        && "0".equals(ex.getResponseHeaders().getFirst("X-RateLimit-Remaining"))
                        ? "GitHub API rate limit reached. Wait for the rate limit reset, then retry indexing."
                        : "GitHub denied this request. Confirm repository access and retry.";
                case 404 -> "GitHub could not find this repository or revision. Confirm access and retry indexing.";
                case 500, 502, 503, 504 -> "GitHub is temporarily unavailable. Retry indexing after GitHub recovers.";
                default -> "GitHub API request failed (HTTP " + status + "). Retry, and contact support if it continues.";
            };
            throw new GitHubApiException(status, message, ex);
        } catch (ResourceAccessException ex) {
            throw new GitHubApiException(0,
                    "GitHub could not be reached before the configured timeout. Check network access and retry indexing.",
                    ex);
        }
    }
    
    private RestClient client(String accessToken){
          return restClientBuilder
                .baseUrl(API_BASE)
                .defaultHeader(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken)
                .defaultHeader(HttpHeaders.ACCEPT, "application/vnd.github+json")
                .defaultHeader("X-GitHub-Api-Version", "2022-11-28")
                .defaultHeader(HttpHeaders.USER_AGENT, "RepoChat")
                .build();
    }
}
