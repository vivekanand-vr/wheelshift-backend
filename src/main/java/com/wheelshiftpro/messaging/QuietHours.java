package com.wheelshiftpro.messaging;

import com.wheelshiftpro.entity.notifications.NotificationPreference;
import lombok.extern.slf4j.Slf4j;

import java.time.Clock;
import java.time.DateTimeException;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;

/**
 * Evaluates a preference's quiet hours in the recipient's time zone (the preference's {@code timeZone}, else the
 * company default). The clock's zone is the zone stored dates are in (the JVM's).
 */
@Slf4j
class QuietHours {

    private final ZoneId defaultZone;
    private final Clock clock;

    QuietHours(ZoneId defaultZone, Clock clock) {
        this.defaultZone = defaultZone;
        this.clock = clock;
    }

    /** The recipient's zone: the preference's, else the company default. An unknown id falls back too. */
    private ZoneId zoneOf(NotificationPreference preference) {
        if (preference.getTimeZone() != null && !preference.getTimeZone().isBlank()) {
            try {
                return ZoneId.of(preference.getTimeZone());
            } catch (DateTimeException e) {
                log.warn("Unknown time zone '{}' on preference {}; using {}", preference.getTimeZone(),
                        preference.getId(), defaultZone);
            }
        }
        return defaultZone;
    }

    boolean isActive(NotificationPreference preference) {
        LocalTime start = preference.getQuietHoursStart();
        LocalTime end = preference.getQuietHoursEnd();
        if (start == null || end == null || start.equals(end)) {
            return false;
        }

        LocalTime now = ZonedDateTime.now(clock).withZoneSameInstant(zoneOf(preference)).toLocalTime();

        // [start, end); overnight quiet hours (e.g. 22:00 - 08:00) wrap around midnight
        if (start.isAfter(end)) {
            return !now.isBefore(start) || now.isBefore(end);
        }
        return !now.isBefore(start) && now.isBefore(end);
    }

    /** The next end of the quiet hours, in the recipient's zone, as a server-local date-time (how jobs store it). */
    LocalDateTime end(NotificationPreference preference) {
        ZoneId zone = zoneOf(preference);
        ZonedDateTime now = ZonedDateTime.now(clock).withZoneSameInstant(zone);
        ZonedDateTime end = now.toLocalDate().atTime(preference.getQuietHoursEnd()).atZone(zone);
        if (!end.isAfter(now)) {
            end = end.plusDays(1);
        }
        return LocalDateTime.ofInstant(end.toInstant(), clock.getZone());
    }
}
