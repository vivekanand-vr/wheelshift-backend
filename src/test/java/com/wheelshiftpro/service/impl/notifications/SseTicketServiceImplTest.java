package com.wheelshiftpro.service.impl.notifications;

import com.wheelshiftpro.dto.response.notifications.SseTicketResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.time.Duration;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SseTicketServiceImplTest {

    @Mock StringRedisTemplate redisTemplate;
    @Mock ValueOperations<String, String> valueOps;

    SseTicketServiceImpl service;

    @BeforeEach
    void setUp() {
        service = new SseTicketServiceImpl(redisTemplate, 60);
    }

    @Test
    @DisplayName("issue → stores employee id under a random key with the configured TTL")
    void issueStoresTicket() {
        when(redisTemplate.opsForValue()).thenReturn(valueOps);

        SseTicketResponse response = service.issueTicket(42L);

        ArgumentCaptor<String> key = ArgumentCaptor.forClass(String.class);
        verify(valueOps).set(key.capture(), eq("42"), eq(Duration.ofSeconds(60)));
        assertThat(key.getValue()).isEqualTo(SseTicketServiceImpl.KEY_PREFIX + response.getTicket());
        assertThat(response.getTicket()).hasSizeGreaterThanOrEqualTo(40); // 32 random bytes, base64url
        assertThat(response.getExpiresAt()).isAfter(Instant.now().plusSeconds(55));
    }

    @Test
    @DisplayName("two tickets are never equal")
    void ticketsAreUnique() {
        when(redisTemplate.opsForValue()).thenReturn(valueOps);

        assertThat(service.issueTicket(1L).getTicket()).isNotEqualTo(service.issueTicket(1L).getTicket());
    }

    @Test
    @DisplayName("redeem → atomically gets and deletes, returning the employee id")
    void redeemReturnsEmployee() {
        when(redisTemplate.opsForValue()).thenReturn(valueOps);
        when(valueOps.getAndDelete(SseTicketServiceImpl.KEY_PREFIX + "abc")).thenReturn("42");

        assertThat(service.redeemTicket("abc")).contains(42L);
    }

    @Test
    @DisplayName("unknown / already used / expired ticket → empty")
    void unknownTicketEmpty() {
        when(redisTemplate.opsForValue()).thenReturn(valueOps);
        when(valueOps.getAndDelete(SseTicketServiceImpl.KEY_PREFIX + "used")).thenReturn(null);

        assertThat(service.redeemTicket("used")).isEmpty();
    }

    @Test
    @DisplayName("blank ticket → empty without touching Redis")
    void blankTicketEmpty() {
        assertThat(service.redeemTicket(" ")).isEmpty();
        assertThat(service.redeemTicket(null)).isEmpty();
    }
}
