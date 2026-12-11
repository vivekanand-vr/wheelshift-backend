package com.wheelshiftpro.scheduler;

import com.wheelshiftpro.entity.Employee;
import com.wheelshiftpro.entity.StorageLocation;
import com.wheelshiftpro.enums.CapacityAlertLevel;
import com.wheelshiftpro.enums.EmployeeStatus;
import com.wheelshiftpro.enums.notifications.NotificationEventType;
import com.wheelshiftpro.enums.rbac.RoleType;
import com.wheelshiftpro.repository.EmployeeRepository;
import com.wheelshiftpro.repository.StorageLocationRepository;
import com.wheelshiftpro.service.notifications.NotificationEventHelper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Collections;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("StorageLocationCapacityScheduler")
class StorageLocationCapacitySchedulerTest {

    @Mock
    private StorageLocationRepository storageLocationRepository;

    @Mock
    private EmployeeRepository employeeRepository;

    @Mock
    private NotificationEventHelper notificationEventHelper;

    @InjectMocks
    private StorageLocationCapacityScheduler scheduler;

    // ── helpers ──────────────────────────────────────────────────────────────

    private StorageLocation buildLocation(Long id, int total, int cars, int motos) {
        StorageLocation loc = new StorageLocation();
        loc.setId(id);
        loc.setName("Location " + id);
        loc.setTotalCapacity(total);
        loc.setCurrentCarCount(cars);
        loc.setCurrentMotorcycleCount(motos);
        return loc;
    }

    private Employee buildEmployee(Long id) {
        Employee e = new Employee();
        e.setId(id);
        e.setName("Employee " + id);
        return e;
    }

    // ── test cases ────────────────────────────────────────────────────────────

    @Nested
    @DisplayName("checkCapacityThresholds")
    class CheckCapacityThresholds {

        @Test
        @DisplayName("no locations — no notifications dispatched")
        void noLocations_noNotifications() {
            when(storageLocationRepository.findAll()).thenReturn(Collections.emptyList());

            scheduler.checkCapacityThresholds();

            verify(notificationEventHelper, never())
                    .notifyEmployeeInNewTransaction(anyLong(), any(), any(), anyLong(), any());
        }

        @Test
        @DisplayName("locations all below 80% threshold — no notifications dispatched")
        void belowThreshold_noNotifications() {
            // 70 % utilisation = 7/10
            StorageLocation below = buildLocation(1L, 10, 5, 2);
            when(storageLocationRepository.findAll()).thenReturn(List.of(below));

            scheduler.checkCapacityThresholds();

            verify(notificationEventHelper, never())
                    .notifyEmployeeInNewTransaction(anyLong(), any(), any(), anyLong(), any());
        }

        @Test
        @DisplayName("location at exactly 80% — notifies all management employees")
        void atEightyPercent_notifiesManagement() {
            // 8/10 = 80 %
            StorageLocation atThreshold = buildLocation(1L, 10, 6, 2);
            when(storageLocationRepository.findAll()).thenReturn(List.of(atThreshold));

            Employee sm = buildEmployee(10L);
            Employee admin = buildEmployee(20L);
            when(employeeRepository.findByRoles_NameAndStatus(RoleType.STORE_MANAGER, EmployeeStatus.ACTIVE)).thenReturn(List.of(sm));
            when(employeeRepository.findByRoles_NameAndStatus(RoleType.ADMIN, EmployeeStatus.ACTIVE)).thenReturn(List.of(admin));
            when(employeeRepository.findByRoles_NameAndStatus(RoleType.SUPER_ADMIN, EmployeeStatus.ACTIVE)).thenReturn(Collections.emptyList());

            scheduler.checkCapacityThresholds();

            verify(notificationEventHelper, times(2))
                    .notifyEmployeeInNewTransaction(anyLong(), eq(NotificationEventType.LOCATION_NEAR_CAPACITY),
                            eq("STORAGE_LOCATION"), eq(1L), any());
        }

        @Test
        @DisplayName("location at 100% — payload contains isFull=true")
        void atFullCapacity_payloadContainsIsFull() {
            // 10/10 = 100 %
            StorageLocation full = buildLocation(1L, 10, 8, 2);
            when(storageLocationRepository.findAll()).thenReturn(List.of(full));

            Employee manager = buildEmployee(10L);
            when(employeeRepository.findByRoles_NameAndStatus(RoleType.STORE_MANAGER, EmployeeStatus.ACTIVE)).thenReturn(List.of(manager));
            when(employeeRepository.findByRoles_NameAndStatus(RoleType.ADMIN, EmployeeStatus.ACTIVE)).thenReturn(Collections.emptyList());
            when(employeeRepository.findByRoles_NameAndStatus(RoleType.SUPER_ADMIN, EmployeeStatus.ACTIVE)).thenReturn(Collections.emptyList());

            ArgumentCaptor<Map<String, Object>> payloadCaptor = ArgumentCaptor.forClass(Map.class);
            scheduler.checkCapacityThresholds();

            verify(notificationEventHelper).notifyEmployeeInNewTransaction(
                    eq(10L), eq(NotificationEventType.LOCATION_NEAR_CAPACITY),
                    eq("STORAGE_LOCATION"), eq(1L), payloadCaptor.capture());

            assertThat(payloadCaptor.getValue())
                    .containsEntry("isFull", true)
                    .containsEntry("currentCount", 10)
                    .containsEntry("totalCapacity", 10);
        }

        @Test
        @DisplayName("no management employees — no notifications dispatched even above threshold")
        void noManagementEmployees_noNotifications() {
            // 9/10 = 90 % — above threshold
            StorageLocation above = buildLocation(1L, 10, 7, 2);
            when(storageLocationRepository.findAll()).thenReturn(List.of(above));
            when(employeeRepository.findByRoles_NameAndStatus(any(), any())).thenReturn(Collections.emptyList());

            scheduler.checkCapacityThresholds();

            verify(notificationEventHelper, never())
                    .notifyEmployeeInNewTransaction(anyLong(), any(), any(), anyLong(), any());
        }

        @Test
        @DisplayName("employee appears in multiple roles — notified only once per location")
        void deduplicatedRecipient_notifiedOnce() {
            // 9/10 = 90 %
            StorageLocation above = buildLocation(1L, 10, 7, 2);
            when(storageLocationRepository.findAll()).thenReturn(List.of(above));

            Employee dual = buildEmployee(99L);
            when(employeeRepository.findByRoles_NameAndStatus(RoleType.STORE_MANAGER, EmployeeStatus.ACTIVE)).thenReturn(List.of(dual));
            when(employeeRepository.findByRoles_NameAndStatus(RoleType.ADMIN, EmployeeStatus.ACTIVE)).thenReturn(List.of(dual));
            when(employeeRepository.findByRoles_NameAndStatus(RoleType.SUPER_ADMIN, EmployeeStatus.ACTIVE)).thenReturn(Collections.emptyList());

            scheduler.checkCapacityThresholds();

            verify(notificationEventHelper, times(1))
                    .notifyEmployeeInNewTransaction(eq(99L), eq(NotificationEventType.LOCATION_NEAR_CAPACITY),
                            eq("STORAGE_LOCATION"), eq(1L), any());
        }
    }

    @Nested
    @DisplayName("one alert per threshold crossing (issue 020)")
    class ThresholdCrossing {

        private void oneManager() {
            when(employeeRepository.findByRoles_NameAndStatus(RoleType.STORE_MANAGER, EmployeeStatus.ACTIVE))
                    .thenReturn(List.of(buildEmployee(10L)));
            when(employeeRepository.findByRoles_NameAndStatus(RoleType.ADMIN, EmployeeStatus.ACTIVE))
                    .thenReturn(Collections.emptyList());
            when(employeeRepository.findByRoles_NameAndStatus(RoleType.SUPER_ADMIN, EmployeeStatus.ACTIVE))
                    .thenReturn(Collections.emptyList());
        }

        private void verifyAlerts(int times) {
            verify(notificationEventHelper, times(times)).notifyEmployeeInNewTransaction(
                    anyLong(), eq(NotificationEventType.LOCATION_NEAR_CAPACITY), eq("STORAGE_LOCATION"), eq(1L), any());
        }

        @Test
        @DisplayName("the first alert records the level; a second run at the same level sends nothing")
        void secondRun_noAlert() {
            StorageLocation loc = buildLocation(1L, 10, 9, 0);
            when(storageLocationRepository.findAll()).thenReturn(List.of(loc));
            when(storageLocationRepository.recordCapacityAlert(eq(1L), any(), any())).thenAnswer(inv -> {
                loc.setLastCapacityAlertLevel(inv.getArgument(1));
                loc.setLastCapacityAlertAt(inv.getArgument(2));
                return 1;
            });
            oneManager();

            scheduler.checkCapacityThresholds();
            scheduler.checkCapacityThresholds();

            verifyAlerts(1);
            assertThat(loc.getLastCapacityAlertLevel()).isEqualTo(CapacityAlertLevel.NEAR_CAPACITY);
        }

        @Test
        @DisplayName("NEAR_CAPACITY → FULL is a new crossing and alerts again")
        void nearToFull_alerts() {
            StorageLocation loc = buildLocation(1L, 10, 10, 0);
            loc.setLastCapacityAlertLevel(CapacityAlertLevel.NEAR_CAPACITY);
            loc.setLastCapacityAlertAt(java.time.LocalDateTime.now().minusHours(1));
            when(storageLocationRepository.findAll()).thenReturn(List.of(loc));
            oneManager();

            scheduler.checkCapacityThresholds();

            verifyAlerts(1);
            verify(storageLocationRepository).recordCapacityAlert(eq(1L), eq(CapacityAlertLevel.FULL), any());
        }

        @Test
        @DisplayName("a location that stays at the same level alerts again only after the cool-down")
        void coolDown() {
            StorageLocation loc = buildLocation(1L, 10, 10, 0);
            loc.setLastCapacityAlertLevel(CapacityAlertLevel.FULL);
            loc.setLastCapacityAlertAt(java.time.LocalDateTime.now().minusHours(23));
            when(storageLocationRepository.findAll()).thenReturn(List.of(loc));

            scheduler.checkCapacityThresholds();
            verifyAlerts(0);

            loc.setLastCapacityAlertAt(java.time.LocalDateTime.now().minusHours(25));
            oneManager();
            scheduler.checkCapacityThresholds();
            verifyAlerts(1);
        }

        @Test
        @DisplayName("dropping below 80 % resets the level, so the next rise alerts again")
        void dropBelow_resets() {
            StorageLocation loc = buildLocation(1L, 10, 5, 0);
            loc.setLastCapacityAlertLevel(CapacityAlertLevel.NEAR_CAPACITY);
            when(storageLocationRepository.findAll()).thenReturn(List.of(loc));

            scheduler.checkCapacityThresholds();

            verify(storageLocationRepository).recordCapacityAlert(eq(1L), isNull(), any());
            verifyAlerts(0);
        }

        @Test
        @DisplayName("FULL → NEAR_CAPACITY is remembered silently")
        void fullToNear_silent() {
            StorageLocation loc = buildLocation(1L, 10, 9, 0);
            java.time.LocalDateTime lastAt = java.time.LocalDateTime.now().minusHours(2);
            loc.setLastCapacityAlertLevel(CapacityAlertLevel.FULL);
            loc.setLastCapacityAlertAt(lastAt);
            when(storageLocationRepository.findAll()).thenReturn(List.of(loc));

            scheduler.checkCapacityThresholds();

            verify(storageLocationRepository).recordCapacityAlert(1L, CapacityAlertLevel.NEAR_CAPACITY, lastAt);
            verifyAlerts(0);
        }
    }
}
