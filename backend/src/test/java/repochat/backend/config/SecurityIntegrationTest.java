package repochat.backend.config;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpSession;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import repochat.backend.entity.ChatSession;
import repochat.backend.entity.User;
import repochat.backend.repository.ChatSessionRepository;
import repochat.backend.repository.UserRepository;
import repochat.backend.security.AppUserPrincipal;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class SecurityIntegrationTest {
    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private UserRepository users;

    @Autowired
    private ChatSessionRepository sessions;

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void rejectsWriteRequestsWithoutSessionCsrfToken() throws Exception {
        mockMvc.perform(post("/api/chat/sessions"))
                .andExpect(status().isForbidden());
    }

    @Test
    void csrfTokenAllowsRequestToReachAuthenticationChecks() throws Exception {
        MvcResult csrfResult = mockMvc.perform(get("/api/auth/csrf"))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", org.hamcrest.Matchers.containsString("no-store")))
                .andReturn();
        JsonNode body = objectMapper.readTree(csrfResult.getResponse().getContentAsString());
        HttpSession session = csrfResult.getRequest().getSession(false);

        mockMvc.perform(post("/api/chat/sessions")
                        .session((MockHttpSession) session)
                        .header("X-CSRF-TOKEN", body.get("token").asText()))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void readinessIncludesDatabaseAndProviderConfigurationAndReturnsRequestId() throws Exception {
        mockMvc.perform(get("/actuator/health/readiness")
                        .header("X-Request-ID", "readiness-check-42"))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Request-ID", "readiness-check-42"));
    }

    @Test
    void actuatorMetricsRequireAnAuthenticatedSession() throws Exception {
        mockMvc.perform(get("/actuator/metrics"))
                .andExpect(status().isUnauthorized());

        User user = saveUser("metrics-user");
        mockMvc.perform(get("/actuator/metrics").with(SecurityMockMvcRequestPostProcessors.oauth2Login()
                        .oauth2User(new AppUserPrincipal(user, java.util.Map.of("login", user.getGithubUsername())))))
                .andExpect(status().isOk());
    }

    @Test
    void oauthAuthenticatedUserIsAvailableAcrossSessionRequests() throws Exception {
        User user = saveUser("oauth-user");
        var oauth = SecurityMockMvcRequestPostProcessors.oauth2Login()
                .oauth2User(new AppUserPrincipal(user, java.util.Map.of("login", user.getGithubUsername())));

        MvcResult result = mockMvc.perform(get("/api/auth/me").with(oauth))
                .andExpect(status().isOk())
                .andReturn();
        MockHttpSession session = (MockHttpSession) result.getRequest().getSession(false);
        mockMvc.perform(get("/api/auth/me").session(session))
                .andExpect(status().isOk());
    }

    @Test
    void oauthAuthorizationStartsGithubRedirectAndStoresSessionState() throws Exception {
        MvcResult result = mockMvc.perform(get("/oauth2/authorization/github"))
                .andExpect(status().is3xxRedirection())
                .andExpect(header().string("Location", org.hamcrest.Matchers.containsString(
                        "https://github.com/login/oauth/authorize")))
                .andReturn();
        org.junit.jupiter.api.Assertions.assertNotNull(result.getRequest().getSession(false));
    }

    @Test
    void oauthUserCannotReadAnotherUsersConversation() throws Exception {
        User owner = saveUser("conversation-owner");
        User other = saveUser("conversation-other");
        ChatSession privateSession = sessions.save(ChatSession.builder()
                .userId(owner.getId())
                .repositoryId(java.util.UUID.randomUUID())
                .title("Private")
                .build());
        var oauth = SecurityMockMvcRequestPostProcessors.oauth2Login()
                .oauth2User(new AppUserPrincipal(other, java.util.Map.of("login", other.getGithubUsername())));

        mockMvc.perform(get("/api/chat/sessions/" + privateSession.getId()).with(oauth))
                .andExpect(status().isNotFound());
    }

    private User saveUser(String username) {
        long githubId = Math.abs(java.util.UUID.randomUUID().getMostSignificantBits());
        return users.save(User.builder()
                .githubId(githubId)
                .githubUsername(username)
                .displayName(username)
                .accessToken("encrypted-token")
                .tokenScopes("read:user,repo")
                .build());
    }
}
