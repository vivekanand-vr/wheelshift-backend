package com.wheelshiftpro.service.impl;

import com.wheelshiftpro.entity.Employee;
import com.wheelshiftpro.entity.PasswordResetToken;
import com.wheelshiftpro.enums.EmployeeStatus;
import com.wheelshiftpro.exception.BusinessException;
import com.wheelshiftpro.repository.EmployeeRepository;
import com.wheelshiftpro.repository.PasswordResetTokenRepository;
import com.wheelshiftpro.service.AuditService;
import com.wheelshiftpro.service.LoginAttemptService;
import com.wheelshiftpro.service.mail.MailService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.LocalDateTime;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Issue 025: hashed, single-use, expiring links; the response never reveals whether the email exists. */
@DisplayName("PasswordResetServiceImpl")
class PasswordResetServiceImplTest {

    private final PasswordResetTokenRepository tokens = mock(PasswordResetTokenRepository.class);
    private final EmployeeRepository employees = mock(EmployeeRepository.class);
    private final PasswordEncoder encoder = mock(PasswordEncoder.class);
    private final MailService mail = mock(MailService.class);
    private final LoginAttemptService attempts = mock(LoginAttemptService.class);
    private final AuditService audit = mock(AuditService.class);

    /** Runs "async" mail sending inline. */
    private final PasswordResetServiceImpl service = new PasswordResetServiceImpl(tokens, employees, encoder, mail,
            attempts, audit, Runnable::run, "https://app/reset", "https://app/set", 30, 72);

    private static Employee employee(EmployeeStatus status) {
        Employee e = new Employee();
        e.setId(5L);
        e.setName("Rohan");
        e.setEmail("rohan@x.com");
        e.setStatus(status);
        return e;
    }

    @Test
    @DisplayName("forgot password: a link is emailed and only the token hash is stored")
    void requestReset_known() {
        Employee e = employee(EmployeeStatus.ACTIVE);
        when(employees.findByEmail("rohan@x.com")).thenReturn(Optional.of(e));

        service.requestReset("rohan@x.com", "1.2.3.4");

        ArgumentCaptor<PasswordResetToken> stored = ArgumentCaptor.forClass(PasswordResetToken.class);
        verify(tokens).save(stored.capture());
        ArgumentCaptor<String> body = ArgumentCaptor.forClass(String.class);
        verify(mail).send(eq("rohan@x.com"), anyString(), body.capture());
        String token = body.getValue().replaceAll("(?s).*token=([A-Za-z0-9_-]+).*", "$1");
        assertThat(stored.getValue().getTokenHash()).isEqualTo(PasswordResetServiceImpl.hash(token)).isNotEqualTo(token);
        assertThat(stored.getValue().getPurpose()).isEqualTo(PasswordResetToken.Purpose.RESET);
        assertThat(stored.getValue().getExpiresAt()).isBefore(LocalDateTime.now().plusMinutes(31));
        verify(attempts).checkAllowed("forgot:rohan@x.com", "1.2.3.4");
    }

    @Test
    @DisplayName("forgot password: an unknown or inactive email completes the same way and sends nothing")
    void requestReset_unknown() {
        when(employees.findByEmail("ghost@x.com")).thenReturn(Optional.empty());
        when(employees.findByEmail("rohan@x.com")).thenReturn(Optional.of(employee(EmployeeStatus.SUSPENDED)));

        assertThatCode(() -> service.requestReset("ghost@x.com", "1.2.3.4")).doesNotThrowAnyException();
        assertThatCode(() -> service.requestReset("rohan@x.com", "1.2.3.4")).doesNotThrowAnyException();

        verify(mail, never()).send(any(), any(), any());
        verify(tokens, never()).save(any());
    }

    private PasswordResetToken stored(Employee e, LocalDateTime expiresAt, LocalDateTime usedAt) {
        return PasswordResetToken.builder().id(1L).employee(e).tokenHash(PasswordResetServiceImpl.hash("tok"))
                .purpose(PasswordResetToken.Purpose.RESET).expiresAt(expiresAt).usedAt(usedAt).build();
    }

    @Test
    @DisplayName("reset: sets the hash, revokes sessions and deletes all the employee's links")
    void reset_valid() {
        Employee e = employee(EmployeeStatus.ACTIVE);
        when(tokens.findByTokenHash(PasswordResetServiceImpl.hash("tok")))
                .thenReturn(Optional.of(stored(e, LocalDateTime.now().plusMinutes(5), null)));
        when(encoder.encode("newSecret1")).thenReturn("newHash");

        service.resetPassword("tok", "newSecret1", "1.2.3.4");

        assertThat(e.getPasswordHash()).isEqualTo("newHash");
        assertThat(e.getTokenVersion()).isEqualTo(1);
        verify(tokens).deleteByEmployeeId(5L);
        verify(audit).log(any(), eq(5L), eq("PASSWORD_RESET"), any(), eq(e), anyString());
    }

    @Test
    @DisplayName("reset: unknown, expired or used tokens are refused (409 INVALID_RESET_TOKEN) and counted")
    void reset_invalid() {
        Employee e = employee(EmployeeStatus.ACTIVE);
        when(tokens.findByTokenHash(any())).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.resetPassword("nope", "newSecret1", "1.2.3.4"))
                .isInstanceOf(BusinessException.class)
                .hasFieldOrPropertyWithValue("errorCode", "INVALID_RESET_TOKEN");

        when(tokens.findByTokenHash(PasswordResetServiceImpl.hash("tok")))
                .thenReturn(Optional.of(stored(e, LocalDateTime.now().minusMinutes(1), null)));
        assertThatThrownBy(() -> service.resetPassword("tok", "newSecret1", "1.2.3.4"))
                .isInstanceOf(BusinessException.class);

        when(tokens.findByTokenHash(PasswordResetServiceImpl.hash("tok")))
                .thenReturn(Optional.of(stored(e, LocalDateTime.now().plusMinutes(5), LocalDateTime.now())));
        assertThatThrownBy(() -> service.resetPassword("tok", "newSecret1", "1.2.3.4"))
                .isInstanceOf(BusinessException.class);

        verify(encoder, never()).encode(any());
        verify(attempts, org.mockito.Mockito.times(3)).recordFailure("reset-token:1.2.3.4", "1.2.3.4");
    }

    @Test
    @DisplayName("invitation: an INVITE link to the set-password page")
    void invitation() {
        service.sendInvitation(employee(EmployeeStatus.ACTIVE));

        ArgumentCaptor<PasswordResetToken> stored = ArgumentCaptor.forClass(PasswordResetToken.class);
        verify(tokens).save(stored.capture());
        assertThat(stored.getValue().getPurpose()).isEqualTo(PasswordResetToken.Purpose.INVITE);
        verify(mail).send(eq("rohan@x.com"), anyString(), contains("https://app/set?token="));
    }
}
