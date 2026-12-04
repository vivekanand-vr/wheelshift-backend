package com.wheelshiftpro.dto.response.notifications;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;

/**
 * One-time ticket for opening the notification SSE stream with a native {@code EventSource},
 * which cannot send an {@code Authorization} header:
 * {@code new EventSource('/api/v1/notifications/stream/me?ticket=' + ticket)}.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SseTicketResponse {
    private String ticket;
    private Instant expiresAt;
}
