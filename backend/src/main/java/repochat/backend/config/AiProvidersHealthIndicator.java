package repochat.backend.config;

import org.springframework.core.env.Environment;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthIndicator;
import org.springframework.stereotype.Component;

import lombok.RequiredArgsConstructor;

@Component("aiProviders")
@RequiredArgsConstructor
public class AiProvidersHealthIndicator implements HealthIndicator {
    private final Environment environment;

    @Override
    public Health health() {
        String chatProvider = environment.getProperty("spring.ai.model.chat", "ollama");
        String embeddingProvider = environment.getProperty("spring.ai.model.embedding", "ollama");
        boolean chatConfigured = switch (chatProvider.toLowerCase()) {
            case "openai" -> has("spring.ai.openai.api-key");
            case "ollama" -> has("spring.ai.ollama.base-url");
            default -> false;
        };
        boolean embeddingsConfigured = switch (embeddingProvider.toLowerCase()) {
            case "cloudflare" -> has("CLOUDFLARE_ACCOUNT_ID") && has("CLOUDFLARE_API_TOKEN");
            case "ollama" -> has("spring.ai.ollama.base-url");
            default -> false;
        };
        if (!chatConfigured || !embeddingsConfigured) {
            return Health.down()
                    .withDetail("chatProviderConfigured", chatConfigured)
                    .withDetail("embeddingProviderConfigured", embeddingsConfigured)
                    .build();
        }
        return Health.up()
                .withDetail("chatProviderConfigured", true)
                .withDetail("embeddingProviderConfigured", true)
                .build();
    }

    private boolean has(String key) {
        String value = environment.getProperty(key);
        return value != null && !value.isBlank();
    }
}
