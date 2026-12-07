package com.wheelshiftpro.service.notifications;

import com.wheelshiftpro.dto.request.notifications.CreateNotificationEventRequest;
import com.wheelshiftpro.enums.notifications.NotificationEventType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.SimpleTransactionStatus;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/**
 * Scheduler notifications run in their own read-write transaction and never stop the batch (issue 009).
 */
class NotificationEventHelperTest {

    /** Records every transaction definition and whether it was committed or rolled back. */
    static class RecordingTransactionManager implements PlatformTransactionManager {
        final List<TransactionDefinition> begun = new ArrayList<>();
        int commits;
        int rollbacks;

        @Override
        public TransactionStatus getTransaction(TransactionDefinition definition) {
            begun.add(definition);
            return new SimpleTransactionStatus(true);
        }

        @Override
        public void commit(TransactionStatus status) {
            commits++;
        }

        @Override
        public void rollback(TransactionStatus status) {
            rollbacks++;
        }
    }

    private final NotificationService notificationService = mock(NotificationService.class);
    private final RecordingTransactionManager transactions = new RecordingTransactionManager();
    private final NotificationEventHelper helper = new NotificationEventHelper(notificationService, transactions);

    @Test
    @DisplayName("each notification gets a new (REQUIRES_NEW), read-write transaction that commits on its own")
    void ownReadWriteTransaction() {
        boolean sent = helper.notifyEmployeeInNewTransaction(7L, NotificationEventType.TASK_OVERDUE, "TASK", 3L,
                Map.of("taskId", 3L));

        assertThat(sent).isTrue();
        assertThat(transactions.begun).hasSize(1);
        TransactionDefinition definition = transactions.begun.get(0);
        assertThat(definition.getPropagationBehavior()).isEqualTo(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        assertThat(definition.isReadOnly()).isFalse();
        assertThat(transactions.commits).isEqualTo(1);
        verify(notificationService).createNotificationEvent(any(CreateNotificationEventRequest.class));
    }

    @Test
    @DisplayName("a failing notification is rolled back and logged; the next one is still sent")
    void failureIsIsolated() {
        doThrow(new IllegalStateException("Cannot execute statement in a READ ONLY transaction"))
                .doReturn(null)
                .when(notificationService).createNotificationEvent(any());

        boolean first = helper.notifyEmployeeInNewTransaction(1L, NotificationEventType.TASK_OVERDUE, "TASK", 3L, Map.of());
        boolean second = helper.notifyEmployeeInNewTransaction(2L, NotificationEventType.TASK_OVERDUE, "TASK", 3L, Map.of());

        assertThat(first).isFalse();
        assertThat(second).isTrue();
        assertThat(transactions.rollbacks).isEqualTo(1);
        assertThat(transactions.commits).isEqualTo(1);
        verify(notificationService, times(2)).createNotificationEvent(any());
    }
}
