package com.wheelshiftpro.scheduler;

import com.wheelshiftpro.entity.Employee;
import com.wheelshiftpro.entity.Event;
import com.wheelshiftpro.enums.notifications.NotificationEventType;
import com.wheelshiftpro.enums.rbac.RoleType;
import com.wheelshiftpro.repository.EmployeeRepository;
import com.wheelshiftpro.repository.EventRepository;
import com.wheelshiftpro.service.notifications.ActiveRecipients;
import com.wheelshiftpro.service.notifications.NotificationEventHelper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * Scheduled job that runs every hour and sends {@code EVENT_REMINDER}
 * notifications for events starting within the next 24 hours and within
 * the next 1 hour.
 *
 * BL 14.2 — Event reminders.
 *
 * Each reminder goes out <b>once per event</b>, whatever the run interval: the event records when each reminder
 * was sent ({@code reminder_24h_sent_at}, {@code reminder_1h_sent_at}), and only events without that mark are
 * picked up. Rescheduling an event clears both marks.
 * <ul>
 *   <li><b>1 h reminder</b> — events starting in [now, now + 90 m) without a 1 h mark. Sending it also sets the
 *       24 h mark, so an event created at short notice gets one reminder, not two.</li>
 *   <li><b>24 h reminder</b> — events starting in [now + 90 m, now + 25 h) without a 24 h mark.</li>
 * </ul>
 *
 * <b>Recipients:</b> the event's ACTIVE attendees ({@code event_attendees}, fetched with the event). An event
 * without attendees falls back to the ACTIVE STORE_MANAGER, ADMIN and SUPER_ADMIN employees (the roles that
 * create and manage events per BL 14.1), so it is never silently skipped. Inactive or suspended attendees are
 * skipped.
 *
 * Protected by ShedLock so only one node fires the job in a clustered
 * deployment.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class EventReminderScheduler {

    private static final List<RoleType> RECIPIENT_ROLES =
            List.of(RoleType.STORE_MANAGER, RoleType.ADMIN, RoleType.SUPER_ADMIN);

    private final EventRepository eventRepository;
    private final EmployeeRepository employeeRepository;
    private final NotificationEventHelper notificationEventHelper;

    @Scheduled(fixedDelayString = "${event.reminder.check-interval-ms:3600000}")
    @SchedulerLock(name = "EventReminderScheduler", lockAtMostFor = "55m", lockAtLeastFor = "5m")
    // Reads only: each notification, and each "reminder sent" mark, is written in its own transaction,
    // because INSERTs/UPDATEs fail inside a read-only transaction on MySQL
    @Transactional(readOnly = true)
    public void sendEventReminders() {
        LocalDateTime now = LocalDateTime.now();
        LocalDateTime oneHourWindowEnd = now.plusMinutes(90);

        // 1 h first: it also marks the 24 h reminder, so the 24 h pass never re-sends for the same event
        sendReminders(eventRepository.findEventsDueFor1hReminder(now, oneHourWindowEnd), "1 h", now);
        sendReminders(eventRepository.findEventsDueFor24hReminder(oneHourWindowEnd, now.plusHours(25)), "24 h", now);
    }

    private void sendReminders(List<Event> due, String windowLabel, LocalDateTime now) {
        boolean oneHour = "1 h".equals(windowLabel);
        List<Event> events = due.stream()
                .filter(e -> (oneHour ? e.getReminder1hSentAt() : e.getReminder24hSentAt()) == null)
                .toList();
        if (events.isEmpty()) {
            log.debug("No events due for a {} reminder", windowLabel);
            return;
        }

        log.info("Sending {} reminders for {} event(s)", windowLabel, events.size());
        List<Employee> managers = null; // resolved only if an event has no attendees

        for (Event event : events) {
            List<Employee> recipients;
            if (event.getAttendees() != null && !event.getAttendees().isEmpty()) {
                recipients = event.getAttendees().stream().filter(ActiveRecipients::isActive).toList();
            } else {
                if (managers == null) {
                    managers = ActiveRecipients.withRoles(employeeRepository, RECIPIENT_ROLES);
                }
                recipients = managers;
            }
            if (recipients.isEmpty()) {
                log.debug("Event {} has no active recipients — reminder not sent", event.getId());
                continue;
            }

            Map<String, Object> payload = Map.of(
                    "eventId", event.getId(),
                    "eventTitle", event.getTitle() != null ? event.getTitle() : event.getName() != null ? event.getName() : "",
                    "eventType", event.getType(),
                    "startTime", event.getStartTime().toString(),
                    "reminderWindow", windowLabel
            );

            for (Employee recipient : recipients) {
                notificationEventHelper.notifyEmployeeInNewTransaction(
                        recipient.getId(),
                        NotificationEventType.EVENT_REMINDER,
                        "EVENT",
                        event.getId(),
                        payload
                );
            }

            // Mark after sending: a failed mark repeats the reminder next run rather than losing it
            if (oneHour) {
                eventRepository.markReminder1hSent(event.getId(), now);
            } else {
                eventRepository.markReminder24hSent(event.getId(), now);
            }
        }
    }
}
