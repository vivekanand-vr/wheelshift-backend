package com.wheelshiftpro.config;

import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Set;

/**
 * Refuses to start with an unsafe JWT signing key.
 *
 * <p>{@code application.properties} ships a public default for {@code jwt.secret} (marked
 * {@code CHANGE_IN_PRODUCTION}) so that development works without setup. Anyone who knows it can forge a
 * token for any employee, so outside the {@code dev} and {@code test} profiles startup fails until
 * {@code JWT_SECRET} is set. In every profile the key must be at least 256 bits (32 bytes), the minimum
 * for HS256.
 */
@Component
@Slf4j
public class JwtSecretGuard {

    static final String DEFAULT_SECRET_MARKER = "CHANGE_IN_PRODUCTION";
    static final int MIN_SECRET_BYTES = 32;
    private static final Set<String> PROFILES_ALLOWING_DEFAULT = Set.of("dev", "test");

    private final Environment environment;
    private final String jwtSecret;

    public JwtSecretGuard(Environment environment, @Value("${jwt.secret:}") String jwtSecret) {
        this.environment = environment;
        this.jwtSecret = jwtSecret;
    }

    @PostConstruct
    void verify() {
        check(jwtSecret, environment.getActiveProfiles());
    }

    /**
     * @throws IllegalStateException when the secret is too short, or is the shipped default and no
     *                               profile that allows it is active
     */
    static void check(String secret, String[] activeProfiles) {
        if (secret == null || secret.getBytes(StandardCharsets.UTF_8).length < MIN_SECRET_BYTES) {
            throw new IllegalStateException("jwt.secret (JWT_SECRET) must be at least " + MIN_SECRET_BYTES
                    + " bytes. Generate one with: openssl rand -hex 32");
        }
        if (secret.contains(DEFAULT_SECRET_MARKER)) {
            boolean allowed = Arrays.stream(activeProfiles).anyMatch(PROFILES_ALLOWING_DEFAULT::contains);
            if (!allowed) {
                throw new IllegalStateException("jwt.secret is the public default from application.properties. "
                        + "Set JWT_SECRET (openssl rand -hex 32), or run with the dev profile for local development. "
                        + "Active profiles: " + Arrays.toString(activeProfiles));
            }
            log.warn("Using the default development JWT secret (profiles {}). Never use it in production.",
                    Arrays.toString(activeProfiles));
        }
    }
}
