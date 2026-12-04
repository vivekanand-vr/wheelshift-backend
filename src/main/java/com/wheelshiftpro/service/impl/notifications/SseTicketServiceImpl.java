package com.wheelshiftpro.service.impl.notifications;

import com.wheelshiftpro.dto.response.notifications.SseTicketResponse;
import com.wheelshiftpro.service.notifications.SseTicketService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Optional;

/**
 * Redis-backed SSE tickets: shared across app instances and redeemed atomically (GETDEL).
 */
@Service
@Slf4j
public class SseTicketServiceImpl implements SseTicketService {

    static final String KEY_PREFIX = "sse:ticket:";

    private static final SecureRandom RANDOM = new SecureRandom();

    private final StringRedisTemplate redisTemplate;
    private final Duration ttl;

    public SseTicketServiceImpl(StringRedisTemplate redisTemplate,
                                @Value("${notification.sse.ticket-ttl-seconds:60}") long ttlSeconds) {
        this.redisTemplate = redisTemplate;
        this.ttl = Duration.ofSeconds(ttlSeconds);
    }

    @Override
    public SseTicketResponse issueTicket(Long employeeId) {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        String ticket = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);

        redisTemplate.opsForValue().set(KEY_PREFIX + ticket, String.valueOf(employeeId), ttl);
        log.debug("Issued SSE ticket for employee {}", employeeId);

        return SseTicketResponse.builder()
                .ticket(ticket)
                .expiresAt(Instant.now().plus(ttl))
                .build();
    }

    @Override
    public Optional<Long> redeemTicket(String ticket) {
        if (!StringUtils.hasText(ticket)) {
            return Optional.empty();
        }
        String employeeId = redisTemplate.opsForValue().getAndDelete(KEY_PREFIX + ticket);
        if (employeeId == null) {
            return Optional.empty();
        }
        try {
            return Optional.of(Long.parseLong(employeeId));
        } catch (NumberFormatException e) {
            log.warn("Corrupt SSE ticket value in Redis");
            return Optional.empty();
        }
    }
}
