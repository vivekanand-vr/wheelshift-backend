package com.wheelshiftpro.service.impl;

import com.wheelshiftpro.enums.AuditCategory;
import com.wheelshiftpro.enums.AuditLevel;
import com.wheelshiftpro.exception.TooManyLoginAttemptsException;
import com.wheelshiftpro.service.AuditService;
import com.wheelshiftpro.service.LoginAttemptService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.HexFormat;
import java.util.Locale;

/**
 * Redis-backed fixed-window counters ({@code INCR} + {@code EXPIRE}), so the limits hold across instances.
 *
 * <p>Keys: {@code login:attempts:ip:<ip>} and {@code login:failures:email:<sha256(email)>} (the email is
 * hashed so that Redis holds no addresses). When Redis is unreachable the limiter lets logins through and
 * logs a warning: an outage of the cache must not lock every employee out.
 */
@Service
@Slf4j
public class LoginAttemptServiceImpl implements LoginAttemptService {

    static final String IP_KEY_PREFIX = "login:attempts:ip:";
    static final String EMAIL_KEY_PREFIX = "login:failures:email:";

    private final StringRedisTemplate redis;
    private final AuditService auditService;
    private final boolean enabled;
    private final int ipMaxAttempts;
    private final Duration ipWindow;
    private final int emailMaxFailures;
    private final Duration emailWindow;

    public LoginAttemptServiceImpl(StringRedisTemplate redis,
                                   AuditService auditService,
                                   @Value("${auth.login.rate-limit.enabled:true}") boolean enabled,
                                   @Value("${auth.login.rate-limit.ip.max-attempts:20}") int ipMaxAttempts,
                                   @Value("${auth.login.rate-limit.ip.window-seconds:60}") long ipWindowSeconds,
                                   @Value("${auth.login.rate-limit.email.max-failures:5}") int emailMaxFailures,
                                   @Value("${auth.login.rate-limit.email.window-seconds:900}") long emailWindowSeconds) {
        this.redis = redis;
        this.auditService = auditService;
        this.enabled = enabled;
        this.ipMaxAttempts = ipMaxAttempts;
        this.ipWindow = Duration.ofSeconds(ipWindowSeconds);
        this.emailMaxFailures = emailMaxFailures;
        this.emailWindow = Duration.ofSeconds(emailWindowSeconds);
    }

    @Override
    public void checkAllowed(String email, String clientIp) {
        if (!enabled) {
            return;
        }
        try {
            if (clientIp != null) {
                String ipKey = IP_KEY_PREFIX + clientIp;
                long attempts = increment(ipKey, ipWindow);
                if (attempts > ipMaxAttempts) {
                    log.warn("Login throttled for IP {}: {} attempts in {}s", clientIp, attempts, ipWindow.toSeconds());
                    throw new TooManyLoginAttemptsException(
                            "Too many login attempts from your network. Please try again later.",
                            retryAfter(ipKey, ipWindow));
                }
            }
            String emailKey = emailKey(email);
            if (emailKey != null && count(emailKey) >= emailMaxFailures) {
                throw new TooManyLoginAttemptsException(
                        "Too many failed login attempts for this account. Please try again later.",
                        retryAfter(emailKey, emailWindow));
            }
        } catch (DataAccessException e) {
            log.warn("Login rate limiting skipped, Redis unavailable: {}", e.getMessage());
        }
    }

    /**
     * Runs in its own read-write transaction: login itself is read-only, and the lockout audit entry must
     * still be written.
     */
    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW, rollbackFor = Exception.class)
    public void recordFailure(String email, String clientIp) {
        String emailKey = emailKey(email);
        if (!enabled || emailKey == null) {
            return;
        }
        long failures;
        try {
            failures = increment(emailKey, emailWindow);
        } catch (DataAccessException e) {
            log.warn("Could not record failed login, Redis unavailable: {}", e.getMessage());
            return;
        }
        if (failures == emailMaxFailures) {
            // Logged once per lockout window, when the limit is reached
            log.warn("Login locked for {} min after {} failed attempts (last from IP {})",
                    emailWindow.toMinutes(), failures, clientIp);
            auditService.log(AuditCategory.SYSTEM, null, "LOGIN_LOCKOUT", AuditLevel.HIGH, null,
                    "Login for " + normalize(email) + " blocked for " + emailWindow.toMinutes() + " min after "
                            + failures + " failed attempts; last attempt from IP " + clientIp);
        }
    }

    @Override
    public void recordSuccess(String email) {
        String emailKey = emailKey(email);
        if (!enabled || emailKey == null) {
            return;
        }
        try {
            redis.delete(emailKey);
        } catch (DataAccessException e) {
            log.warn("Could not reset failed-login count, Redis unavailable: {}", e.getMessage());
        }
    }

    // ---- helpers ----

    /** INCR, starting the window on the first hit. */
    private long increment(String key, Duration window) {
        Long value = redis.opsForValue().increment(key);
        long count = value != null ? value : 0;
        if (count == 1) {
            redis.expire(key, window);
        }
        return count;
    }

    private long count(String key) {
        String value = redis.opsForValue().get(key);
        return value != null ? Long.parseLong(value) : 0;
    }

    /** Seconds left in the key's window (at least 1). */
    private long retryAfter(String key, Duration window) {
        Long ttl = redis.getExpire(key);
        return ttl != null && ttl > 0 ? ttl : window.toSeconds();
    }

    static String emailKey(String email) {
        String normalized = normalize(email);
        return normalized.isEmpty() ? null : EMAIL_KEY_PREFIX + sha256(normalized);
    }

    private static String normalize(String email) {
        return email == null ? "" : email.trim().toLowerCase(Locale.ROOT);
    }

    private static String sha256(String value) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 not available", e);
        }
    }
}
