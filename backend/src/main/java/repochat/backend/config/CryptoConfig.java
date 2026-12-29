package repochat.backend.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.crypto.encrypt.Encryptors;
import org.springframework.security.crypto.encrypt.TextEncryptor;

@Configuration
public class CryptoConfig {

    @Bean
    TextEncryptor tokenEncryptor(
            @Value("${app.token-encryptor-password}") String password,
            @Value("${app.token-encryptor-salt}") String salt) {
        if (password == null || password.isBlank()) {
            throw new IllegalStateException("TOKEN_ENCRYPTOR_PASSWORD must be configured.");
        }
        if (salt == null || salt.isBlank()) {
            throw new IllegalStateException("TOKEN_ENCRYPTOR_SALT must be configured.");
        }
        return Encryptors.text(password, salt);
    }
}
