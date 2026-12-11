package com.wheelshiftpro.it;

import com.wheelshiftpro.dto.response.EventResponse;
import com.wheelshiftpro.dto.response.PageResponse;
import com.wheelshiftpro.entity.Event;
import com.wheelshiftpro.service.EventService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;

/** Date-range lists are paged and counted by the database (issue 023). */
@DisplayName("Paging on MySQL")
class PagingIT extends IntegrationTestBase {

    @Autowired
    EventService eventService;

    @Test
    @DisplayName("events by date range: page size, total and order come from the database")
    void eventsByRange() {
        // a window far in the future that no seed row or other test uses
        LocalDateTime from = LocalDateTime.of(2099, 1, 1, 0, 0).plusDays((long) (Math.random() * 300));
        committed(() -> {
            for (int hour = 1; hour <= 3; hour++) {
                persist(Event.builder().type("MEETING").name("IT event " + unique()).startTime(from.plusHours(hour)).build());
            }
            persist(Event.builder().type("MEETING").name("outside").startTime(from.plusDays(2)).build());
            return null;
        });

        PageResponse<EventResponse> first = eventService.getEventsByDateRange(from, from.plusDays(1), 0, 2);
        PageResponse<EventResponse> second = eventService.getEventsByDateRange(from, from.plusDays(1), 1, 2);

        assertThat(first.getTotalElements()).isEqualTo(3);
        assertThat(first.getContent()).hasSize(2);
        assertThat(second.getContent()).hasSize(1);
        assertThat(first.getContent()).extracting(EventResponse::getId)
                .doesNotContainAnyElementsOf(second.getContent().stream().map(EventResponse::getId).toList());
    }
}
