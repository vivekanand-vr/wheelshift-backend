package com.wheelshiftpro.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CorsConfigTest {

    @Test
    @DisplayName("comma-separated origins are trimmed and blanks dropped")
    void parsesOrigins() {
        assertThat(CorsConfig.parseOrigins(" https://app.wheelshift.com , https://*.wheelshift.com,, "))
                .containsExactly("https://app.wheelshift.com", "https://*.wheelshift.com");
    }

    @Test
    @DisplayName("'*' is rejected because credentials are allowed")
    void rejectsWildcard() {
        assertThatThrownBy(() -> CorsConfig.parseOrigins("http://localhost:3000,*"))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    @DisplayName("empty list is rejected")
    void rejectsEmpty() {
        assertThatThrownBy(() -> CorsConfig.parseOrigins(" , "))
                .isInstanceOf(IllegalStateException.class);
    }
}
