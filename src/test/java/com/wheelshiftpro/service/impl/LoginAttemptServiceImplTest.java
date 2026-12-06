package com.wheelshiftpro.service.impl;

import com.wheelshiftpro.enums.AuditCategory;
import com.wheelshiftpro.enums.AuditLevel;
import com.wheelshiftpro.exception.ErrorResponse;
import com.wheelshiftpro.exception.GlobalExceptionHandler;
import com.wheelshiftpro.exception.TooManyLoginAttemptsException;
import com.wheelshiftpro.service.AuditService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Login throttling (issue 005), with limits of 3 attempts per IP per minute and 2 failures per email per 15 min. */
@ExtendWith(MockitoExtension.class)
class LoginAttemptServiceImplTest {

    private static final String EMAIL = "Admin@WheelShift.com";
    private static final String IP = "198.51.100.9";
    private static final String IP_KEY = LoginAttemptServiceImpl.IP_KEY_PREFIX + IP;

    @Mock StringRedisTemplate redis;
    @Mock ValueOperations<String, String> values;
    @Mock AuditService auditService;

    private LoginAttemptServiceImpl limiter;

    @BeforeEach
    void setUp() {
        lenient().when(redis.opsForValue()).thenReturn(values);
        limiter = new LoginAttemptServiceImpl(redis, auditService, true, 3, 60, 2, 900);
    }

    @Test
    @DisplayName("under both limits → allowed; the first attempt starts the IP window")
    void allowed() {
        when(values.increment(IP_KEY)).thenReturn(1L);

        assertThatCode(() -> limiter.checkAllowed(EMAIL, IP)).doesNotThrowAnyException();
        verify(redis).expire(IP_KEY, Duration.ofSeconds(60));
    }

    @Test
    @DisplayName("too many attempts from one IP → 429 with the seconds left in the window")
    void ipLimit() {
        when(values.increment(IP_KEY)).thenReturn(4L);
        when(redis.getExpire(IP_KEY)).thenReturn(42L);

        assertThatThrownBy(() -> limiter.checkAllowed(EMAIL, IP))
                .isInstanceOf(TooManyLoginAttemptsException.class)
                .hasFieldOrPropertyWithValue("retryAfterSeconds", 42L);
    }

    @Test
    @DisplayName("too many failures for an email → 429, whichever IP the next attempt comes from")
    void emailLimit() {
        String emailKey = LoginAttemptServiceImpl.emailKey(EMAIL);
        when(values.increment(LoginAttemptServiceImpl.IP_KEY_PREFIX + "203.0.113.1")).thenReturn(1L);
        when(values.get(emailKey)).thenReturn("2");
        when(redis.getExpire(emailKey)).thenReturn(600L);

        assertThatThrownBy(() -> limiter.checkAllowed(EMAIL, "203.0.113.1"))
                .isInstanceOf(TooManyLoginAttemptsException.class)
                .hasFieldOrPropertyWithValue("retryAfterSeconds", 600L);
    }

    @Test
    @DisplayName("email keys are case-insensitive and hold a hash, not the address")
    void emailKeyIsHashed() {
        String key = LoginAttemptServiceImpl.emailKey(EMAIL);

        assertThat(key).isEqualTo(LoginAttemptServiceImpl.emailKey(" admin@wheelshift.com "))
                .startsWith(LoginAttemptServiceImpl.EMAIL_KEY_PREFIX)
                .doesNotContainIgnoringCase("wheelshift");
        assertThat(LoginAttemptServiceImpl.emailKey("  ")).isNull();
    }

    @Test
    @DisplayName("reaching the failure limit writes one HIGH audit entry")
    void lockoutAudited() {
        String emailKey = LoginAttemptServiceImpl.emailKey(EMAIL);
        when(values.increment(emailKey)).thenReturn(1L, 2L, 3L);

        limiter.recordFailure(EMAIL, IP);
        limiter.recordFailure(EMAIL, IP);
        limiter.recordFailure(EMAIL, IP);

        verify(redis).expire(emailKey, Duration.ofSeconds(900));
        verify(auditService).log(eq(AuditCategory.SYSTEM), isNull(), eq("LOGIN_LOCKOUT"), eq(AuditLevel.HIGH),
                isNull(), contains("admin@wheelshift.com"));
    }

    @Test
    @DisplayName("a successful login resets the email's failure count")
    void successResets() {
        limiter.recordSuccess(EMAIL);

        verify(redis).delete(LoginAttemptServiceImpl.emailKey(EMAIL));
    }

    @Test
    @DisplayName("Redis down → logins are not blocked")
    void failsOpen() {
        when(values.increment(anyString())).thenThrow(new RedisConnectionFailureException("down"));

        assertThatCode(() -> limiter.checkAllowed(EMAIL, IP)).doesNotThrowAnyException();
        assertThatCode(() -> limiter.recordFailure(EMAIL, IP)).doesNotThrowAnyException();
        verify(auditService, never()).log(any(), any(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("disabled → no Redis calls")
    void disabled() {
        LoginAttemptServiceImpl off = new LoginAttemptServiceImpl(redis, auditService, false, 3, 60, 2, 900);

        off.checkAllowed(EMAIL, IP);
        off.recordFailure(EMAIL, IP);
        off.recordSuccess(EMAIL);

        verify(redis, never()).opsForValue();
        verify(redis, never()).delete(anyString());
    }

    @Test
    @DisplayName("429 body has code TOO_MANY_LOGIN_ATTEMPTS and a Retry-After header")
    void handlerResponse() {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/v1/auth/login");

        ResponseEntity<ErrorResponse> response = new GlobalExceptionHandler()
                .handleTooManyLoginAttemptsException(new TooManyLoginAttemptsException("wait", 90), request);

        assertThat(response.getStatusCode().value()).isEqualTo(429);
        assertThat(response.getHeaders().getFirst(HttpHeaders.RETRY_AFTER)).isEqualTo("90");
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().getCode()).isEqualTo("TOO_MANY_LOGIN_ATTEMPTS");
    }
}
