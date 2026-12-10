package com.wheelshiftpro.service.notifications;

import com.wheelshiftpro.dto.request.notifications.CreateNotificationEventRequest;
import com.wheelshiftpro.enums.RecipientType;
import com.wheelshiftpro.enums.notifications.NotificationEventType;
import com.wheelshiftpro.enums.notifications.NotificationSeverity;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.Map;

/**
 * Helper class for creating notification events
 */
@Component
@Slf4j
public class NotificationEventHelper {
    
    private final NotificationService notificationService;
    /** Runs one notification in its own read-write transaction (see {@link #notifyEmployeeInNewTransaction}). */
    private final TransactionTemplate newTransaction;
    
    public NotificationEventHelper(NotificationService notificationService,
                                   PlatformTransactionManager transactionManager) {
        this.notificationService = notificationService;
        this.newTransaction = new TransactionTemplate(transactionManager);
        this.newTransaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.newTransaction.setReadOnly(false);
    }

    /**
     * Notifies an employee in a <b>new, read-write</b> transaction and never throws.
     *
     * <p>For batch senders (schedulers): they read inside a read-only transaction, where the INSERTs of
     * {@code createNotificationEvent} would join that transaction and fail on MySQL ("READ ONLY transaction").
     * Each notification commits on its own, so one failure is logged and the rest of the batch still goes out.
     * Business services that notify as part of their own write keep using {@link #notifyEmployee}, which joins
     * the caller's transaction.
     *
     * @return true when the notification was created
     */
    public boolean notifyEmployeeInNewTransaction(Long employeeId, NotificationEventType eventType, String entityType,
                                                  Long entityId, Map<String, Object> data) {
        try {
            newTransaction.executeWithoutResult(status ->
                    notifyEmployee(employeeId, eventType, entityType, entityId, data));
            return true;
        } catch (RuntimeException e) {
            log.error("Could not create {} notification for employee {} ({} {}): {}",
                    eventType, employeeId, entityType, entityId, e.getMessage(), e);
            return false;
        }
    }
    
    /**
     * Notifies employees about a business change <b>after the caller's transaction commits</b>, each in its own
     * read-write transaction, never throwing (issue 027): a notification failure can never roll back the business
     * operation, and nothing is sent for an operation that rolls back. Duplicates, nulls and the employee who made
     * the change are skipped. Without an active transaction the notifications go out at once.
     */
    public void notifyAfterCommit(java.util.Collection<Long> employeeIds, NotificationEventType eventType,
                                  String entityType, Long entityId, Map<String, Object> data) {
        Long actor = com.wheelshiftpro.security.CurrentEmployee.get()
                .map(com.wheelshiftpro.security.EmployeeUserDetails::getId).orElse(null);
        java.util.List<Long> recipients = employeeIds.stream()
                .filter(java.util.Objects::nonNull)
                .filter(id -> !id.equals(actor))
                .distinct()
                .toList();
        if (recipients.isEmpty()) {
            return;
        }
        Map<String, Object> payload = data != null ? new HashMap<>(data) : new HashMap<>();
        Runnable send = () -> recipients.forEach(id ->
                notifyEmployeeInNewTransaction(id, eventType, entityType, entityId, payload));
        if (org.springframework.transaction.support.TransactionSynchronizationManager.isSynchronizationActive()) {
            org.springframework.transaction.support.TransactionSynchronizationManager.registerSynchronization(
                    new org.springframework.transaction.support.TransactionSynchronization() {
                        @Override
                        public void afterCommit() {
                            send.run();
                        }
                    });
        } else {
            send.run();
        }
    }

    /** Single-recipient form of {@link #notifyAfterCommit(java.util.Collection, NotificationEventType, String, Long, Map)}. */
    public void notifyAfterCommit(Long employeeId, NotificationEventType eventType, String entityType,
                                  Long entityId, Map<String, Object> data) {
        notifyAfterCommit(java.util.Collections.singletonList(employeeId), eventType, entityType, entityId, data);
    }

    /**
     * Create and send a notification event
     */
    public void sendNotification(NotificationEventType eventType, String entityType, Long entityId,
                                 RecipientType recipientType, Long recipientId,
                                 Map<String, Object> additionalPayload) {
        Map<String, Object> payload = new HashMap<>(additionalPayload != null ? additionalPayload : new HashMap<>());
        payload.put("recipientType", recipientType.name());
        payload.put("recipientId", recipientId);
        
        CreateNotificationEventRequest request = CreateNotificationEventRequest.builder()
                .eventType(eventType)
                .entityType(entityType)
                .entityId(entityId)
                .payload(payload)
                .severity(NotificationSeverity.INFO)
                .occurredAt(LocalDateTime.now())
                .build();
        
        notificationService.createNotificationEvent(request);
    }
    
    /**
     * Send notification to employee
     */
    public void notifyEmployee(Long employeeId, NotificationEventType eventType, String entityType,
                               Long entityId, Map<String, Object> data) {
        sendNotification(eventType, entityType, entityId, RecipientType.EMPLOYEE, employeeId, data);
    }
    
    /**
     * Send notification to client
     */
    public void notifyClient(Long clientId, NotificationEventType eventType, String entityType,
                            Long entityId, Map<String, Object> data) {
        sendNotification(eventType, entityType, entityId, RecipientType.CLIENT, clientId, data);
    }
    
    /**
     * Send critical notification
     */
    public void sendCriticalNotification(NotificationEventType eventType, String entityType, Long entityId,
                                        RecipientType recipientType, Long recipientId,
                                        Map<String, Object> additionalPayload) {
        Map<String, Object> payload = new HashMap<>(additionalPayload != null ? additionalPayload : new HashMap<>());
        payload.put("recipientType", recipientType.name());
        payload.put("recipientId", recipientId);
        
        CreateNotificationEventRequest request = CreateNotificationEventRequest.builder()
                .eventType(eventType)
                .entityType(entityType)
                .entityId(entityId)
                .payload(payload)
                .severity(NotificationSeverity.CRITICAL)
                .occurredAt(LocalDateTime.now())
                .build();
        
        notificationService.createNotificationEvent(request);
    }
}
