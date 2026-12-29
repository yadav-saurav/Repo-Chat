package repochat.backend.config;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.HashMap;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;

class ProductionSecretsValidatorTest {
    @Test
    void acceptsStrongProductionSecrets() {
        ProductionSecretsValidator validator = validator(validValues());

        assertDoesNotThrow(() -> validator.run(new DefaultApplicationArguments()));
    }

    @Test
    void rejectsMissingAndKnownPlaceholderValues() {
        Map<String, Object> values = validValues();
        values.put("TOKEN_ENCRYPTOR_PASSWORD", "repochat-local-encrypt-key-change-me");
        ProductionSecretsValidator validator = validator(values);

        assertThrows(IllegalStateException.class,
                () -> validator.run(new DefaultApplicationArguments()));
    }

    @Test
    void requiresAProductionStrengthPasswordAndHexSalt() {
        Map<String, Object> values = validValues();
        values.put("TOKEN_ENCRYPTOR_PASSWORD", "short-password");
        ProductionSecretsValidator validator = validator(values);

        assertThrows(IllegalStateException.class,
                () -> validator.run(new DefaultApplicationArguments()));
    }

    private static ProductionSecretsValidator validator(Map<String, Object> values) {
        StandardEnvironment environment = new StandardEnvironment();
        environment.getPropertySources().addFirst(new MapPropertySource("test", values));
        return new ProductionSecretsValidator(environment);
    }

    private static Map<String, Object> validValues() {
        Map<String, Object> values = new HashMap<>();
        values.put("DB_PASSWORD", "test-db-password-not-default");
        values.put("GITHUB_CLIENT_ID", "github-client-id");
        values.put("GITHUB_CLIENT_SECRET", "github-client-secret");
        values.put("TOKEN_ENCRYPTOR_PASSWORD", "0123456789abcdef0123456789abcdef");
        values.put("TOKEN_ENCRYPTOR_SALT", "0123456789abcdef");
        values.put("OPENROUTER_API_KEY", "provider-key");
        values.put("CLOUDFLARE_ACCOUNT_ID", "cloudflare-account");
        values.put("CLOUDFLARE_API_TOKEN", "cloudflare-token");
        values.put("CHAT_PROVIDER", "openai");
        values.put("EMBEDDING_PROVIDER", "cloudflare");
        return values;
    }
}
