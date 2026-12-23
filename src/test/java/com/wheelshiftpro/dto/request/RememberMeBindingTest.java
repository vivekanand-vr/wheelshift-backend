package com.wheelshiftpro.dto.request;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;

/** A browser never sends {@code rememberMe}; the body must still be readable. */
@DisplayName("rememberMe is optional in the JSON body")
class RememberMeBindingTest {

    private final JsonMapper mapper = JsonMapper.builder().build();

    @Test
    @DisplayName("login without rememberMe")
    void login() {
        LoginRequest request = mapper.readValue("{\"email\":\"a@b.example\",\"password\":\"secret\"}", LoginRequest.class);

        assertThat(request.getEmail()).isEqualTo("a@b.example");
        assertThat(request.getRememberMe()).isNull();
    }

    @Test
    @DisplayName("login with rememberMe")
    void loginRemembered() {
        assertThat(mapper.readValue("{\"rememberMe\":true}", LoginRequest.class).getRememberMe()).isTrue();
    }

    @Test
    @DisplayName("change password without rememberMe")
    void changePassword() {
        ChangePasswordRequest request = mapper.readValue(
                "{\"currentPassword\":\"old-secret\",\"newPassword\":\"new-secret\"}", ChangePasswordRequest.class);

        assertThat(request.getNewPassword()).isEqualTo("new-secret");
        assertThat(request.getRememberMe()).isNull();
    }
}
