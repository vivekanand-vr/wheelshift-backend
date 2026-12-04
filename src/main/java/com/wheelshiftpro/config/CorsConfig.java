package com.wheelshiftpro.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import java.util.Arrays;
import java.util.List;

/**
 * CORS configuration.
 *
 * <p>Allowed origins come from {@code cors.allowed-origins} (env {@code CORS_ALLOWED_ORIGINS}),
 * a comma-separated list. Entries may be exact origins ({@code https://app.wheelshift.com}) or
 * patterns ({@code https://*.wheelshift.com}); credentials are allowed, so {@code *} alone is
 * rejected by Spring and must not be used.
 */
@Configuration
public class CorsConfig {

    @Value("${cors.allowed-origins}")
    private String allowedOrigins;

    @Bean
    public CorsConfigurationSource corsConfigurationSource() {
        CorsConfiguration configuration = new CorsConfiguration();

        configuration.setAllowedOriginPatterns(parseOrigins(allowedOrigins));
        configuration.setAllowedMethods(Arrays.asList(
            "GET", "POST", "PUT", "DELETE", "PATCH", "OPTIONS"
        ));
        configuration.setAllowedHeaders(Arrays.asList("*"));
        configuration.setAllowCredentials(true);
        // Headers the browser lets frontend code read. X-Request-Id lets the UI show / report
        // the correlation id of a failed request.
        configuration.setExposedHeaders(Arrays.asList(
            "Authorization",
            "Content-Type",
            "Content-Disposition",
            "X-Total-Count",
            "X-Request-Id"
        ));
        configuration.setMaxAge(3600L);

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", configuration);

        return source;
    }

    static List<String> parseOrigins(String value) {
        List<String> origins = Arrays.stream(value.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .toList();
        if (origins.isEmpty()) {
            throw new IllegalStateException("cors.allowed-origins must list at least one origin");
        }
        if (origins.contains("*")) {
            throw new IllegalStateException(
                    "cors.allowed-origins must not contain '*' because credentials are allowed; list explicit origins");
        }
        return origins;
    }
}
