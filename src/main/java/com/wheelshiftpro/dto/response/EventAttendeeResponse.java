package com.wheelshiftpro.dto.response;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * An employee attending a calendar event.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class EventAttendeeResponse {
    private Long id;
    private String name;
}
