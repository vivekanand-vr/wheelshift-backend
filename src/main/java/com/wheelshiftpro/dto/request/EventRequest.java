package com.wheelshiftpro.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.List;

/**
 * DTO for creating or updating an event.
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class EventRequest {

    @NotBlank(message = "Type is required")
    @Size(max = 64, message = "Type must not exceed 64 characters")
    private String type;

    @Size(max = 128, message = "Name must not exceed 128 characters")
    private String name;

    /** Optional vehicle: a car or a motorcycle, never both. On update, null leaves it unchanged. */
    private Long carId;
    private Long motorcycleId;

    @Size(max = 128, message = "Title must not exceed 128 characters")
    private String title;

    @NotNull(message = "Start time is required")
    private LocalDateTime startTime;

    private LocalDateTime endTime;

    private List<String> attachmentFileIds;

    /** Client the appointment is with (optional). On update, null leaves it unchanged. */
    private Long clientId;

    /** Attending employees. On update, null leaves attendees unchanged; an empty list clears them. */
    @Size(max = 50, message = "An event can have at most 50 attendees")
    private List<Long> attendeeIds;

    @Size(max = 255, message = "Location must not exceed 255 characters")
    private String location;

    @Size(max = 2000, message = "Notes must not exceed 2000 characters")
    private String notes;
}
