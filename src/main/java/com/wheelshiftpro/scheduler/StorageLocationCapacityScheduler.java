package com.wheelshiftpro.scheduler;

import com.wheelshiftpro.entity.Employee;
import com.wheelshiftpro.enums.CapacityAlertLevel;
import com.wheelshiftpro.entity.StorageLocation;
import com.wheelshiftpro.enums.notifications.NotificationEventType;
import com.wheelshiftpro.enums.rbac.RoleType;
import com.wheelshiftpro.repository.EmployeeRepository;
import com.wheelshiftpro.repository.StorageLocationRepository;
import com.wheelshiftpro.service.notifications.ActiveRecipients;
import com.wheelshiftpro.service.notifications.NotificationEventHelper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * Scheduled job that evaluates storage-location utilisation every hour and
 * dispatches {@code LOCATION_NEAR_CAPACITY} notifications to the ACTIVE
 * STORE_MANAGER, ADMIN, and SUPER_ADMIN employees when a location reaches
 * 80 % or 100 % of its {@code totalCapacity}.
 *
 * BL 6.4 — Capacity threshold alerts.
 *
 * Alerts fire when a location <b>crosses</b> a threshold (below 80 % → 80 %, 80 % → 100 %), not on every run:
 * the location remembers the level it was last alerted for. A location that stays at the same level is alerted
 * again only after {@code storage.capacity.realert-after-hours} (default 24 h; 0 = never). Dropping below 80 %
 * resets it, so the next rise alerts again.
 *
 * Protected by ShedLock so only one node fires the job in a clustered
 * deployment.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class StorageLocationCapacityScheduler {

    private static final double NEAR_CAPACITY_THRESHOLD = 0.80;
    private static final List<RoleType> RECIPIENT_ROLES =
            List.of(RoleType.STORE_MANAGER, RoleType.ADMIN, RoleType.SUPER_ADMIN);

    private final StorageLocationRepository storageLocationRepository;
    private final EmployeeRepository employeeRepository;
    private final NotificationEventHelper notificationEventHelper;

    /** Re-alert a location that stays at the same level after this many hours; 0 disables re-alerts. */
    @Value("${storage.capacity.realert-after-hours:24}")
    private long realertAfterHours = 24;

    @Scheduled(fixedDelayString = "${storage.capacity.check-interval-ms:3600000}")
    @SchedulerLock(name = "StorageLocationCapacityScheduler", lockAtMostFor = "55m", lockAtLeastFor = "5m")
    // Reads only: each notification, and the alert level, is written in its own transaction,
    // because INSERTs/UPDATEs fail inside a read-only transaction on MySQL
    @Transactional(readOnly = true)
    public void checkCapacityThresholds() {
        List<StorageLocation> locations = storageLocationRepository.findAll();
        if (locations.isEmpty()) {
            log.debug("No storage locations found — skipping capacity check");
            return;
        }

        LocalDateTime now = LocalDateTime.now();
        List<Employee> recipients = null; // resolved on the first alert
        int alertCount = 0;
        for (StorageLocation location : locations) {
            int total = location.getTotalCapacity();
            if (total <= 0) {
                continue;
            }

            int current = location.getCurrentVehicleCount();
            double utilisation = (double) current / total;
            CapacityAlertLevel level = current >= total ? CapacityAlertLevel.FULL
                    : utilisation >= NEAR_CAPACITY_THRESHOLD ? CapacityAlertLevel.NEAR_CAPACITY
                    : null;
            CapacityAlertLevel last = location.getLastCapacityAlertLevel();

            if (level == null) {
                if (last != null) {
                    // Back below the threshold: the next rise alerts again
                    storageLocationRepository.recordCapacityAlert(location.getId(), null, location.getLastCapacityAlertAt());
                }
                continue;
            }

            boolean crossedUp = last == null || level.compareTo(last) > 0;
            boolean coolDownOver = level == last && realertAfterHours > 0 && location.getLastCapacityAlertAt() != null
                    && !location.getLastCapacityAlertAt().plusHours(realertAfterHours).isAfter(now);
            if (!crossedUp && !coolDownOver) {
                if (level != last) {
                    // FULL → NEAR_CAPACITY: remember the lower level silently, so refilling alerts FULL again
                    storageLocationRepository.recordCapacityAlert(location.getId(), level, location.getLastCapacityAlertAt());
                }
                continue;
            }

            if (recipients == null) {
                recipients = ActiveRecipients.withRoles(employeeRepository, RECIPIENT_ROLES);
            }
            if (recipients.isEmpty()) {
                log.debug("No active management employees found — skipping capacity notifications");
                return;
            }

            boolean isFull = level == CapacityAlertLevel.FULL;
            log.info("Storage location id={} '{}' is {}% full ({}/{}) — notifying {} management employees",
                    location.getId(), location.getName(),
                    Math.round(utilisation * 100), current, total, recipients.size());

            Map<String, Object> payload = Map.of(
                    "locationId", location.getId(),
                    "locationName", location.getName(),
                    "currentCount", current,
                    "totalCapacity", total,
                    "isFull", isFull
            );

            for (Employee recipient : recipients) {
                notificationEventHelper.notifyEmployeeInNewTransaction(
                        recipient.getId(),
                        NotificationEventType.LOCATION_NEAR_CAPACITY,
                        "STORAGE_LOCATION",
                        location.getId(),
                        payload
                );
            }
            storageLocationRepository.recordCapacityAlert(location.getId(), level, now);
            alertCount++;
        }

        if (alertCount > 0) {
            log.info("Capacity threshold alerts dispatched for {} location(s)", alertCount);
        } else {
            log.debug("No storage location crossed a capacity threshold");
        }
    }
}
