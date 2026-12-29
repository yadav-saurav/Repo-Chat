package repochat.backend.services.github;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;

class GithubApiClientTest {
    @Test
    void mapsExpiredTokenResponseToActionableReconnectMessage() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo("https://api.github.com/repos/owner/repo/commits/main"))
                .andRespond(withStatus(HttpStatus.UNAUTHORIZED)
                        .contentType(MediaType.APPLICATION_JSON)
                        .body("{\"message\":\"Bad credentials\"}"));
        GithubApiClient client = new GithubApiClient(builder);

        GitHubApiException failure = assertThrows(
                GitHubApiException.class,
                () -> client.getCommit("expired-token", "owner", "repo", "main"));

        assertEquals(401, failure.getStatusCode());
        org.junit.jupiter.api.Assertions.assertTrue(failure.getMessage().contains("Reconnect"));
        server.verify();
    }

    @Test
    void mapsRateLimitedResponsesToRetryGuidance() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo("https://api.github.com/repos/owner/repo/commits/main"))
                .andRespond(withStatus(HttpStatus.FORBIDDEN)
                        .header("X-RateLimit-Remaining", "0")
                        .body("rate limited"));

        GitHubApiException failure = assertThrows(
                GitHubApiException.class,
                () -> new GithubApiClient(builder).getCommit("token", "owner", "repo", "main"));

        org.junit.jupiter.api.Assertions.assertTrue(failure.getMessage().contains("rate limit"));
        server.verify();
    }
}
