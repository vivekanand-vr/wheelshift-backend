package com.wheelshiftpro.validation;

import com.wheelshiftpro.dto.request.EmployeeRequest;
import com.wheelshiftpro.dto.request.action.PasswordResetRequest;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Set;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Issue 017: the password is required when creating an employee ({@code @Validated(OnCreate.class)}) but not
 * when editing one ({@code @Valid}); an admin reset needs a password of 8–128 characters.
 */
@DisplayName("Employee request validation")
class EmployeeRequestValidationTest {

    private static ValidatorFactory factory;
    private static Validator validator;

    @BeforeAll
    static void setUp() {
        factory = Validation.buildDefaultValidatorFactory();
        validator = factory.getValidator();
    }

    @AfterAll
    static void tearDown() {
        factory.close();
    }

    private static Set<String> invalidFields(Set<? extends ConstraintViolation<?>> violations) {
        return violations.stream().map(v -> v.getPropertyPath().toString()).collect(Collectors.toSet());
    }

    private static EmployeeRequest profile() {
        return EmployeeRequest.builder().name("Same").email("same@x.com").phone("123").build();
    }

    @Test
    @DisplayName("create: the password is required")
    void create_requiresPassword() {
        assertThat(invalidFields(validator.validate(profile(), OnCreate.class))).containsExactly("password");

        EmployeeRequest withPassword = profile();
        withPassword.setPassword("longEnough1");
        assertThat(validator.validate(withPassword, OnCreate.class)).isEmpty();
    }

    @Test
    @DisplayName("update: a profile edit without a password is valid")
    void update_noPasswordNeeded() {
        assertThat(validator.validate(profile())).isEmpty();
    }

    @Test
    @DisplayName("reset: the new password must be 8–128 characters")
    void reset_passwordRules() {
        assertThat(invalidFields(validator.validate(new PasswordResetRequest("short")))).containsExactly("newPassword");
        assertThat(invalidFields(validator.validate(new PasswordResetRequest(null)))).containsExactly("newPassword");
        assertThat(validator.validate(new PasswordResetRequest("longEnough1"))).isEmpty();
    }
}
