package com.wheelshiftpro.scheduler;

import com.wheelshiftpro.entity.Employee;
import com.wheelshiftpro.entity.Event;
import com.wheelshiftpro.enums.EmployeeStatus;
import com.wheelshiftpro.enums.notifications.NotificationEventType;
import com.wheelshiftpro.enums.rbac.RoleType;
import com.wheelshiftpro.repository.EmployeeRepository;
import com.wheelshiftpro.repository.EventRepository;
import com.wheelshiftpro.service.notifications.NotificationEventHelper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("EventReminderScheduler")
class EventReminderSchedulerTest {

    @Mock
    private EventRepository eventRepository;

    @Mock
    private EmployeeRepository employeeRepository;

    @Mock
    private NotificationEventHelper notificationEventHelper;

    @InjectMocks
    private EventReminderScheduler scheduler;

    // ── helpers ──────────────────────────────────────────────────────────────

    private Employee buildEmployee(Long id) {
        Employee e = new Employee();
        e.setId(id);
        e.setName("Employee " + id);
        return e;
    }

    private Event buildEvent(Long id, String title, LocalDateTime startTime) {
        Event e = new Event();
        e.setId(id);
        e.setTitle(title);
        e.setType("CUSTOM");
        e.setStartTime(startTime);
        return e;
    }

    // ── test cases ────────────────────────────────────────────────────────────

    @Nested
    @DisplayName("sendEventReminders")
    class SendEventReminders {

        @Test
        @DisplayName("no events in either window — no notifications dispatched")
        void noEvents_noNotifications() {
            when(eventRepository.findEventsDueFor24hReminder(any(LocalDateTime.class), any(LocalDateTime.class)))
                    .thenReturn(Collections.emptyList());
            when(eventRepository.findEventsDueFor1hReminder(any(LocalDateTime.class), any(LocalDateTime.class)))
                    .thenReturn(Collections.emptyList());

            scheduler.sendEventReminders();

            verify(notificationEventHelper, never())
                    .notifyEmployeeInNewTransaction(anyLong(), any(), any(), anyLong(), any());
        }

        @Test
        @DisplayName("event in 24h window — notifies all management employees")
        void eventIn24hWindow_notifiesManagement() {
            LocalDateTime startIn24h = LocalDateTime.now().plusHours(24);
            Event event = buildEvent(1L, "Review Meeting", startIn24h);

            // 24h window returns this event; 1h window returns nothing
            when(eventRepository.findEventsDueFor24hReminder(any(), any())).thenReturn(List.of(event));
            when(eventRepository.findEventsDueFor1hReminder(any(), any())).thenReturn(Collections.emptyList());

            Employee sm = buildEmployee(10L);
            when(employeeRepository.findByRoles_NameAndStatus(RoleType.STORE_MANAGER, EmployeeStatus.ACTIVE)).thenReturn(List.of(sm));
            when(employeeRepository.findByRoles_NameAndStatus(RoleType.ADMIN, EmployeeStatus.ACTIVE)).thenReturn(Collections.emptyList());
            when(employeeRepository.findByRoles_NameAndStatus(RoleType.SUPER_ADMIN, EmployeeStatus.ACTIVE)).thenReturn(Collections.emptyList());

            scheduler.sendEventReminders();

            verify(notificationEventHelper).notifyEmployeeInNewTransaction(
                    eq(10L), eq(NotificationEventType.EVENT_REMINDER), eq("EVENT"), eq(1L), any());
        }

        @Test
        @DisplayName("event in 1h window — notifies all management employees")
        void eventIn1hWindow_notifiesManagement() {
            LocalDateTime startIn1h = LocalDateTime.now().plusHours(1);
            Event event = buildEvent(2L, "Vehicle Handover", startIn1h);

            // 24h window empty; 1h window returns the event
            when(eventRepository.findEventsDueFor24hReminder(any(), any())).thenReturn(Collections.emptyList());
            when(eventRepository.findEventsDueFor1hReminder(any(), any())).thenReturn(List.of(event));

            Employee admin = buildEmployee(20L);
            when(employeeRepository.findByRoles_NameAndStatus(RoleType.STORE_MANAGER, EmployeeStatus.ACTIVE)).thenReturn(Collections.emptyList());
            when(employeeRepository.findByRoles_NameAndStatus(RoleType.ADMIN, EmployeeStatus.ACTIVE)).thenReturn(List.of(admin));
            when(employeeRepository.findByRoles_NameAndStatus(RoleType.SUPER_ADMIN, EmployeeStatus.ACTIVE)).thenReturn(Collections.emptyList());

            scheduler.sendEventReminders();

            verify(notificationEventHelper).notifyEmployeeInNewTransaction(
                    eq(20L), eq(NotificationEventType.EVENT_REMINDER), eq("EVENT"), eq(2L), any());
        }

        @Test
        @DisplayName("no management employees — no notifications even if events exist")
        void noManagementEmployees_noNotifications() {
            Event event = buildEvent(3L, "Test Drive", LocalDateTime.now().plusHours(24));
            when(eventRepository.findEventsDueFor24hReminder(any(), any())).thenReturn(List.of(event));
            when(eventRepository.findEventsDueFor1hReminder(any(), any())).thenReturn(Collections.emptyList());
            when(employeeRepository.findByRoles_NameAndStatus(any(), any())).thenReturn(Collections.emptyList());

            scheduler.sendEventReminders();

            verify(notificationEventHelper, never())
                    .notifyEmployeeInNewTransaction(anyLong(), any(), any(), anyLong(), any());
        }

        @Test
        @DisplayName("payload contains eventId, eventTitle, startTime, reminderWindow")
        void payloadContainsRequiredFields() {
            LocalDateTime startTime = LocalDateTime.now().plusHours(24);
            Event event = buildEvent(4L, "Inspection", startTime);

            when(eventRepository.findEventsDueFor24hReminder(any(), any())).thenReturn(List.of(event));
            when(eventRepository.findEventsDueFor1hReminder(any(), any())).thenReturn(Collections.emptyList());

            Employee recipient = buildEmployee(30L);
            when(employeeRepository.findByRoles_NameAndStatus(RoleType.STORE_MANAGER, EmployeeStatus.ACTIVE)).thenReturn(List.of(recipient));
            when(employeeRepository.findByRoles_NameAndStatus(RoleType.ADMIN, EmployeeStatus.ACTIVE)).thenReturn(Collections.emptyList());
            when(employeeRepository.findByRoles_NameAndStatus(RoleType.SUPER_ADMIN, EmployeeStatus.ACTIVE)).thenReturn(Collections.emptyList());

            ArgumentCaptor<Map<String, Object>> captor = ArgumentCaptor.forClass(Map.class);
            scheduler.sendEventReminders();

            verify(notificationEventHelper).notifyEmployeeInNewTransaction(
                    eq(30L), eq(NotificationEventType.EVENT_REMINDER), eq("EVENT"), eq(4L), captor.capture());

            assertThat(captor.getValue())
                    .containsEntry("eventId", 4L)
                    .containsEntry("eventTitle", "Inspection")
                    .containsKey("startTime")
                    .containsKey("reminderWindow");
        }

        @Test
        @DisplayName("event with null title falls back to name field")
        void eventWithNullTitle_fallsBackToName() {
            LocalDateTime startTime = LocalDateTime.now().plusHours(24);
            Event event = buildEvent(5L, null, startTime);
            event.setName("Fallback Name");

            when(eventRepository.findEventsDueFor24hReminder(any(), any())).thenReturn(List.of(event));
            when(eventRepository.findEventsDueFor1hReminder(any(), any())).thenReturn(Collections.emptyList());

            Employee recipient = buildEmployee(40L);
            when(employeeRepository.findByRoles_NameAndStatus(RoleType.STORE_MANAGER, EmployeeStatus.ACTIVE)).thenReturn(List.of(recipient));
            when(employeeRepository.findByRoles_NameAndStatus(RoleType.ADMIN, EmployeeStatus.ACTIVE)).thenReturn(Collections.emptyList());
            when(employeeRepository.findByRoles_NameAndStatus(RoleType.SUPER_ADMIN, EmployeeStatus.ACTIVE)).thenReturn(Collections.emptyList());

            ArgumentCaptor<Map<String, Object>> captor = ArgumentCaptor.forClass(Map.class);
            scheduler.sendEventReminders();

            verify(notificationEventHelper).notifyEmployeeInNewTransaction(
                    eq(40L), eq(NotificationEventType.EVENT_REMINDER), eq("EVENT"), eq(5L), captor.capture());

            assertThat(captor.getValue()).containsEntry("eventTitle", "Fallback Name");
        }

        @Test
        @DisplayName("employee in multiple roles — notified only once per event")
        void deduplicatedRecipient_notifiedOncePerEvent() {
            Event event = buildEvent(6L, "Duplicate Test", LocalDateTime.now().plusHours(24));
            when(eventRepository.findEventsDueFor24hReminder(any(), any())).thenReturn(List.of(event));
            when(eventRepository.findEventsDueFor1hReminder(any(), any())).thenReturn(Collections.emptyList());

            Employee dual = buildEmployee(99L);
            when(employeeRepository.findByRoles_NameAndStatus(RoleType.STORE_MANAGER, EmployeeStatus.ACTIVE)).thenReturn(List.of(dual));
            when(employeeRepository.findByRoles_NameAndStatus(RoleType.ADMIN, EmployeeStatus.ACTIVE)).thenReturn(List.of(dual));
            when(employeeRepository.findByRoles_NameAndStatus(RoleType.SUPER_ADMIN, EmployeeStatus.ACTIVE)).thenReturn(Collections.emptyList());

            scheduler.sendEventReminders();

            verify(notificationEventHelper, times(1))
                    .notifyEmployeeInNewTransaction(eq(99L), eq(NotificationEventType.EVENT_REMINDER),
                            eq("EVENT"), eq(6L), any());
        }

        @Test
        @DisplayName("events in both windows — each window produces its own notifications")
        void eventsInBothWindows_bothWindowsNotified() {
            Event event24h = buildEvent(7L, "24h Event", LocalDateTime.now().plusHours(24));
            Event event1h  = buildEvent(8L, "1h Event",  LocalDateTime.now().plusHours(1));

            when(eventRepository.findEventsDueFor24hReminder(any(), any())).thenReturn(List.of(event24h));
            when(eventRepository.findEventsDueFor1hReminder(any(), any())).thenReturn(List.of(event1h));

            Employee recipient = buildEmployee(50L);
            when(employeeRepository.findByRoles_NameAndStatus(RoleType.STORE_MANAGER, EmployeeStatus.ACTIVE)).thenReturn(List.of(recipient));
            when(employeeRepository.findByRoles_NameAndStatus(RoleType.ADMIN, EmployeeStatus.ACTIVE)).thenReturn(Collections.emptyList());
            when(employeeRepository.findByRoles_NameAndStatus(RoleType.SUPER_ADMIN, EmployeeStatus.ACTIVE)).thenReturn(Collections.emptyList());

            scheduler.sendEventReminders();

            // One notification per event per recipient = 2 total
            verify(notificationEventHelper, times(2))
                    .notifyEmployeeInNewTransaction(eq(50L), eq(NotificationEventType.EVENT_REMINDER), eq("EVENT"), anyLong(), any());
        }
    }

    @Nested
    @DisplayName("once per event (issue 020)")
    class OncePerEvent {

        private void oneManager(Long id) {
            when(employeeRepository.findByRoles_NameAndStatus(RoleType.STORE_MANAGER, EmployeeStatus.ACTIVE))
                    .thenReturn(List.of(buildEmployee(id)));
            when(employeeRepository.findByRoles_NameAndStatus(RoleType.ADMIN, EmployeeStatus.ACTIVE))
                    .thenReturn(Collections.emptyList());
            when(employeeRepository.findByRoles_NameAndStatus(RoleType.SUPER_ADMIN, EmployeeStatus.ACTIVE))
                    .thenReturn(Collections.emptyList());
        }

        @Test
        @DisplayName("the same event on consecutive runs gets one 24 h reminder: it is marked after sending")
        void consecutiveRuns_oneReminder() {
            Event event = buildEvent(1L, "Review", LocalDateTime.now().plusHours(24).plusMinutes(30));
            when(eventRepository.findEventsDueFor1hReminder(any(), any())).thenReturn(Collections.emptyList());
            when(eventRepository.findEventsDueFor24hReminder(any(), any())).thenReturn(List.of(event));
            when(eventRepository.markReminder24hSent(eq(1L), any())).thenAnswer(inv -> {
                event.setReminder24hSentAt(inv.getArgument(1));
                return 1;
            });
            oneManager(10L);

            scheduler.sendEventReminders();
            // a stale read returning the event again must not repeat the reminder
            scheduler.sendEventReminders();

            verify(notificationEventHelper, times(1)).notifyEmployeeInNewTransaction(
                    eq(10L), eq(NotificationEventType.EVENT_REMINDER), eq("EVENT"), eq(1L), any());
            verify(eventRepository, times(1)).markReminder24hSent(eq(1L), any());
        }

        @Test
        @DisplayName("the 1 h reminder is marked (which also marks the 24 h one)")
        void oneHour_marked() {
            Event event = buildEvent(2L, "Handover", LocalDateTime.now().plusMinutes(45));
            when(eventRepository.findEventsDueFor1hReminder(any(), any())).thenReturn(List.of(event));
            when(eventRepository.findEventsDueFor24hReminder(any(), any())).thenReturn(Collections.emptyList());
            oneManager(10L);

            scheduler.sendEventReminders();

            verify(notificationEventHelper, times(1)).notifyEmployeeInNewTransaction(
                    eq(10L), eq(NotificationEventType.EVENT_REMINDER), eq("EVENT"), eq(2L), any());
            verify(eventRepository).markReminder1hSent(eq(2L), any());
            verify(eventRepository, never()).markReminder24hSent(any(), any());
        }

        @Test
        @DisplayName("the windows are contiguous and half-open: 1 h = [now, now+90m), 24 h = [now+90m, now+25h)")
        void windows() {
            when(eventRepository.findEventsDueFor1hReminder(any(), any())).thenReturn(Collections.emptyList());
            when(eventRepository.findEventsDueFor24hReminder(any(), any())).thenReturn(Collections.emptyList());
            ArgumentCaptor<LocalDateTime> oneFrom = ArgumentCaptor.forClass(LocalDateTime.class);
            ArgumentCaptor<LocalDateTime> oneTo = ArgumentCaptor.forClass(LocalDateTime.class);
            ArgumentCaptor<LocalDateTime> dayFrom = ArgumentCaptor.forClass(LocalDateTime.class);
            ArgumentCaptor<LocalDateTime> dayTo = ArgumentCaptor.forClass(LocalDateTime.class);

            scheduler.sendEventReminders();

            verify(eventRepository).findEventsDueFor1hReminder(oneFrom.capture(), oneTo.capture());
            verify(eventRepository).findEventsDueFor24hReminder(dayFrom.capture(), dayTo.capture());
            assertThat(java.time.Duration.between(oneFrom.getValue(), oneTo.getValue())).hasMinutes(90);
            assertThat(dayFrom.getValue()).isEqualTo(oneTo.getValue());
            assertThat(java.time.Duration.between(oneFrom.getValue(), dayTo.getValue())).hasHours(25);
        }

        @Test
        @DisplayName("recipients are looked up as ACTIVE employees only")
        void activeRecipientsOnly() {
            Event event = buildEvent(3L, "Meeting", LocalDateTime.now().plusHours(24));
            when(eventRepository.findEventsDueFor1hReminder(any(), any())).thenReturn(Collections.emptyList());
            when(eventRepository.findEventsDueFor24hReminder(any(), any())).thenReturn(List.of(event));
            when(employeeRepository.findByRoles_NameAndStatus(any(), any())).thenReturn(Collections.emptyList());

            scheduler.sendEventReminders();

            verify(employeeRepository).findByRoles_NameAndStatus(RoleType.STORE_MANAGER, EmployeeStatus.ACTIVE);
            verify(employeeRepository, never()).findByRoles_Name(any());
            verify(notificationEventHelper, never())
                    .notifyEmployeeInNewTransaction(anyLong(), any(), any(), anyLong(), any());
        }
    }

    @Nested
    @DisplayName("recipients are the event's attendees (issue 029)")
    class Attendees {

        @Test
        @DisplayName("active attendees are notified; managers who are not attendees are not; inactive attendees skipped")
        void attendeesOnly() {
            Employee active = buildEmployee(1L);
            Employee suspended = buildEmployee(2L);
            suspended.setStatus(EmployeeStatus.SUSPENDED);
            Event event = buildEvent(9L, "Handover", LocalDateTime.now().plusHours(24));
            event.setAttendees(new java.util.HashSet<>(List.of(active, suspended)));
            when(eventRepository.findEventsDueFor1hReminder(any(), any())).thenReturn(Collections.emptyList());
            when(eventRepository.findEventsDueFor24hReminder(any(), any())).thenReturn(List.of(event));

            scheduler.sendEventReminders();

            verify(notificationEventHelper).notifyEmployeeInNewTransaction(
                    eq(1L), eq(NotificationEventType.EVENT_REMINDER), eq("EVENT"), eq(9L), any());
            verify(notificationEventHelper, never()).notifyEmployeeInNewTransaction(
                    eq(2L), any(), any(), anyLong(), any());
            // managers are never looked up for an event with attendees
            verify(employeeRepository, never()).findByRoles_NameAndStatus(any(), any());
            verify(eventRepository).markReminder24hSent(eq(9L), any());
        }

        @Test
        @DisplayName("an event without attendees falls back to the active managers")
        void noAttendees_managers() {
            Event event = buildEvent(10L, "Open day", LocalDateTime.now().plusHours(24));
            when(eventRepository.findEventsDueFor1hReminder(any(), any())).thenReturn(Collections.emptyList());
            when(eventRepository.findEventsDueFor24hReminder(any(), any())).thenReturn(List.of(event));
            when(employeeRepository.findByRoles_NameAndStatus(RoleType.STORE_MANAGER, EmployeeStatus.ACTIVE))
                    .thenReturn(List.of(buildEmployee(30L)));
            when(employeeRepository.findByRoles_NameAndStatus(RoleType.ADMIN, EmployeeStatus.ACTIVE))
                    .thenReturn(Collections.emptyList());
            when(employeeRepository.findByRoles_NameAndStatus(RoleType.SUPER_ADMIN, EmployeeStatus.ACTIVE))
                    .thenReturn(Collections.emptyList());

            scheduler.sendEventReminders();

            verify(notificationEventHelper).notifyEmployeeInNewTransaction(
                    eq(30L), eq(NotificationEventType.EVENT_REMINDER), eq("EVENT"), eq(10L), any());
        }

        @Test
        @DisplayName("an event whose attendees are all inactive sends nothing and stays unmarked")
        void allInactive() {
            Employee inactive = buildEmployee(3L);
            inactive.setStatus(EmployeeStatus.INACTIVE);
            Event event = buildEvent(11L, "Review", LocalDateTime.now().plusMinutes(40));
            event.setAttendees(new java.util.HashSet<>(List.of(inactive)));
            when(eventRepository.findEventsDueFor1hReminder(any(), any())).thenReturn(List.of(event));
            when(eventRepository.findEventsDueFor24hReminder(any(), any())).thenReturn(Collections.emptyList());

            scheduler.sendEventReminders();

            verify(notificationEventHelper, never()).notifyEmployeeInNewTransaction(anyLong(), any(), any(), anyLong(), any());
            verify(eventRepository, never()).markReminder1hSent(any(), any());
        }
    }
}
