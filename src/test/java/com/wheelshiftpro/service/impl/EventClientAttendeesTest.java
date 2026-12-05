package com.wheelshiftpro.service.impl;

import com.wheelshiftpro.dto.request.EventRequest;
import com.wheelshiftpro.dto.response.EventResponse;
import com.wheelshiftpro.dto.response.PageResponse;
import com.wheelshiftpro.entity.Client;
import com.wheelshiftpro.entity.Employee;
import com.wheelshiftpro.entity.Event;
import com.wheelshiftpro.exception.ResourceNotFoundException;
import com.wheelshiftpro.mapper.EventMapper;
import com.wheelshiftpro.repository.ClientRepository;
import com.wheelshiftpro.repository.EmployeeRepository;
import com.wheelshiftpro.repository.EventRepository;
import com.wheelshiftpro.service.AuditService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * G18: events link to a client and attending employees; the by-client / by-employee
 * endpoints return real data (they previously always returned an empty page).
 */
@ExtendWith(MockitoExtension.class)
class EventClientAttendeesTest {

    @Mock EventRepository eventRepository;
    @Mock EmployeeRepository employeeRepository;
    @Mock ClientRepository clientRepository;
    @Mock EventMapper eventMapper;
    @Mock AuditService auditService;

    @Mock
    private com.wheelshiftpro.service.rbac.DataScopeFilter dataScopeFilter;

    @InjectMocks EventServiceImpl eventService;

    private static Employee employee(long id, String name) {
        Employee e = Employee.builder().name(name).build();
        e.setId(id);
        return e;
    }

    private static EventRequest request(Long clientId, List<Long> attendeeIds) {
        EventRequest r = new EventRequest();
        r.setType("MEETING");
        r.setTitle("Trade-in valuation");
        r.setStartTime(LocalDateTime.now().plusDays(1));
        r.setEndTime(LocalDateTime.now().plusDays(1).plusHours(1));
        r.setClientId(clientId);
        r.setAttendeeIds(attendeeIds);
        return r;
    }

    @Test
    @DisplayName("create wires client and attendees")
    void createWiresClientAndAttendees() {
        Client client = new Client();
        client.setId(3L);
        when(eventMapper.toEntity(any())).thenReturn(new Event());
        when(clientRepository.findById(3L)).thenReturn(Optional.of(client));
        when(employeeRepository.findAllById(any())).thenReturn(List.of(employee(1, "Asha"), employee(2, "Ravi")));
        when(eventRepository.save(any(Event.class))).thenAnswer(inv -> inv.getArgument(0));
        when(eventMapper.toResponse(any())).thenReturn(new EventResponse());

        eventService.createEvent(request(3L, List.of(1L, 2L, 2L)));

        ArgumentCaptor<Event> saved = ArgumentCaptor.forClass(Event.class);
        verify(eventRepository).save(saved.capture());
        assertThat(saved.getValue().getClient()).isSameAs(client);
        assertThat(saved.getValue().getAttendees()).extracting(Employee::getId).containsExactlyInAnyOrder(1L, 2L);
    }

    @Test
    @DisplayName("unknown attendee → 404 naming the missing ids, nothing saved")
    void unknownAttendee() {
        when(eventMapper.toEntity(any())).thenReturn(new Event());
        when(employeeRepository.findAllById(any())).thenReturn(List.of(employee(1, "Asha")));

        assertThatThrownBy(() -> eventService.createEvent(request(null, List.of(1L, 99L))))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessageContaining("99");
        verify(eventRepository, never()).save(any());
    }

    @Test
    @DisplayName("update with attendeeIds=[] clears attendees; null clientId keeps the client")
    void updateClearsAttendees() {
        Client client = new Client();
        Event existing = new Event();
        existing.setClient(client);
        existing.getAttendees().add(employee(1, "Asha"));
        when(eventRepository.findById(5L)).thenReturn(Optional.of(existing));
        when(employeeRepository.findAllById(any())).thenReturn(List.of());
        when(eventRepository.save(any(Event.class))).thenAnswer(inv -> inv.getArgument(0));
        when(eventMapper.toResponse(any())).thenReturn(new EventResponse());

        eventService.updateEvent(5L, request(null, List.of()));

        assertThat(existing.getAttendees()).isEmpty();
        assertThat(existing.getClient()).isSameAs(client);
    }

    @Test
    @DisplayName("events by employee come from the attendees query")
    void eventsByEmployee() {
        when(employeeRepository.existsById(1L)).thenReturn(true);
        when(eventRepository.findByAttendeeId(eq(1L), any(Pageable.class)))
                .thenAnswer(inv -> new PageImpl<>(List.of(new Event()), inv.getArgument(1), 1));
        when(eventMapper.toResponseList(anyList())).thenReturn(List.of(new EventResponse()));

        PageResponse<EventResponse> page = eventService.getEventsByEmployee(1L, 0, 20);

        assertThat(page.getTotalElements()).isEqualTo(1);
    }

    @Test
    @DisplayName("events by client come from the client query")
    void eventsByClient() {
        when(clientRepository.existsById(3L)).thenReturn(true);
        when(eventRepository.findByClientId(eq(3L), any(Pageable.class)))
                .thenAnswer(inv -> new PageImpl<>(List.of(new Event(), new Event()), inv.getArgument(1), 2));
        when(eventMapper.toResponseList(anyList())).thenReturn(List.of(new EventResponse(), new EventResponse()));

        assertThat(eventService.getEventsByClient(3L, 0, 20).getTotalElements()).isEqualTo(2);
    }

    @Test
    @DisplayName("mapper lists attendees sorted by name")
    void mapperSortsAttendees() {
        EventMapper real = new EventMapper() {
            public EventResponse toResponse(Event event) { return null; }
            public Event toEntity(EventRequest request) { return null; }
            public List<EventResponse> toResponseList(List<Event> events) { return null; }
            public void updateEntityFromRequest(EventRequest request, Event event) { }
        };

        assertThat(real.toAttendees(Set.of(employee(2, "ravi"), employee(1, "Asha"))))
                .extracting("name").containsExactly("Asha", "ravi");
    }
}
