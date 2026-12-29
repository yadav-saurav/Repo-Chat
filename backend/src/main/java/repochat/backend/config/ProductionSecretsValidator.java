package repochat.backend.config;

import java.util.List;
import java.util.Locale;

import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

import lombok.RequiredArgsConstructor;

@Component
@Profile("production")
@RequiredArgsConstructor
public class ProductionSecretsValidator implements ApplicationRunner {
    private static final List<String> REQUIRED_VALUES = List.of(
            "DB_PASSWORD",
            "GITHUB_CLIENT_ID",
            "GITHUB_CLIENT_SECRET",
            "TOKEN_ENCRYPTOR_PASSWORD",
            "TOKEN_ENCRYPTOR_SALT");

    private final Environment environment;

    @Override
    public void run(ApplicationArguments args) {
        for (String key : REQUIRED_VALUES) {
            String value = environment.getProperty(key);
            if (value == null || value.isBlank() || isPlaceholder(value)) {
                throw new IllegalStateException("Production requires a non-placeholder value for " + key);
            }
        }

        String password = environment.getProperty("TOKEN_ENCRYPTOR_PASSWORD", "");
        if (password.length() < 32) {
            throw new IllegalStateException("TOKEN_ENCRYPTOR_PASSWORD must contain at least 32 characters in production");
        }
        String salt = environment.getProperty("TOKEN_ENCRYPTOR_SALT", "");
        if (!salt.matches("(?i)([0-9a-f]{2}){8,}")) {
            throw new IllegalStateException("TOKEN_ENCRYPTOR_SALT must be at least 16 hexadecimal characters in production");
        }
        if ("postgres".equalsIgnoreCase(environment.getProperty("DB_PASSWORD"))) {
            throw new IllegalStateException("DB_PASSWORD must not use the local development default in production");
        }

        String chatProvider = environment.getProperty("CHAT_PROVIDER", "ollama").toLowerCase(Locale.ROOT);
        if ("openai".equals(chatProvider)) {
            require("OPENROUTER_API_KEY");
        } else if ("ollama".equals(chatProvider)) {
            require("OLLAMA_BASE_URL");
        } else {
            throw new IllegalStateException("Unsupported CHAT_PROVIDER in production: " + chatProvider);
        }

        String embeddingProvider = environment.getProperty("EMBEDDING_PROVIDER", "ollama")
                .toLowerCase(Locale.ROOT);
        if ("cloudflare".equals(embeddingProvider)) {
            require("CLOUDFLARE_ACCOUNT_ID");
            require("CLOUDFLARE_API_TOKEN");
        } else if ("ollama".equals(embeddingProvider)) {
            require("OLLAMA_BASE_URL");
        } else {
            throw new IllegalStateException("Unsupported EMBEDDING_PROVIDER in production: " + embeddingProvider);
        }
    }

    private boolean isPlaceholder(String value) {
        String normalized = value.trim().toLowerCase(Locale.ROOT);
        return normalized.contains("replace-with")
                || normalized.contains("change-me")
                || normalized.contains("disabled")
                || normalized.equals("deadbeefcafebabe")
                || normalized.equals("postgres");
    }

    private void require(String key) {
        String value = environment.getProperty(key);
        if (value == null || value.isBlank() || isPlaceholder(value)) {
            throw new IllegalStateException("Production requires a non-placeholder value for " + key);
        }
    }
}
