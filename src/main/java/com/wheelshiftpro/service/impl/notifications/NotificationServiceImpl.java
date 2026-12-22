package com.wheelshiftpro.service.impl.notifications;

import com.wheelshiftpro.repository.notifications.PushDeviceRepository;
import com.wheelshiftpro.exception.ForbiddenException;
import com.wheelshiftpro.dto.request.notifications.CreateNotificationEventRequest;
import com.wheelshiftpro.dto.request.notifications.CreateNotificationJobRequest;
import com.wheelshiftpro.dto.response.notifications.NotificationEventResponse;
import com.wheelshiftpro.dto.response.notifications.NotificationJobResponse;
import com.wheelshiftpro.dto.response.notifications.NotificationStatsResponse;
import com.wheelshiftpro.entity.notifications.NotificationEvent;
import com.wheelshiftpro.entity.notifications.NotificationJob;
import com.wheelshiftpro.entity.notifications.NotificationPreference;
import com.wheelshiftpro.entity.notifications.NotificationTemplate;
import com.wheelshiftpro.enums.PrincipalType;
import com.wheelshiftpro.enums.RecipientType;
import com.wheelshiftpro.enums.notifications.NotificationChannel;
import com.wheelshiftpro.enums.notifications.NotificationFrequency;
import com.wheelshiftpro.enums.notifications.NotificationStatus;
import com.wheelshiftpro.entity.Employee;
import com.wheelshiftpro.enums.AuditCategory;
import com.wheelshiftpro.enums.AuditLevel;
import com.wheelshiftpro.exception.ResourceNotFoundException;
import com.wheelshiftpro.messaging.NotificationKafkaProducer;
import com.wheelshiftpro.repository.EmployeeRepository;
import com.wheelshiftpro.repository.notifications.NotificationEventRepository;
import com.wheelshiftpro.repository.notifications.NotificationJobRepository;
import com.wheelshiftpro.repository.notifications.NotificationPreferenceRepository;
import com.wheelshiftpro.repository.notifications.NotificationTemplateRepository;
import com.wheelshiftpro.security.EmployeeUserDetails;
import com.wheelshiftpro.security.Perm;
import com.wheelshiftpro.service.AuditService;
import com.wheelshiftpro.service.notifications.NotificationService;
import com.wheelshiftpro.service.notifications.NotificationTemplateService;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

@Service
@RequiredArgsConstructor
@Slf4j
public class NotificationServiceImpl implements NotificationService {
    
    private final NotificationEventRepository eventRepository;
    private final NotificationJobRepository jobRepository;
    private final NotificationPreferenceRepository preferenceRepository;
    private final NotificationTemplateRepository templateRepository;
    private final NotificationTemplateService templateService;
    private final NotificationKafkaProducer kafkaProducer;
    private final EmployeeRepository employeeRepository;
    private final AuditService auditService;
    private final PushDeviceRepository pushDeviceRepository;

    @Override
    @Transactional(rollbackFor = Exception.class)
    public NotificationEventResponse createNotificationEvent(CreateNotificationEventRequest request) {
        log.info("Creating notification event: type={}, entityType={}, entityId={}", 
                request.getEventType(), request.getEntityType(), request.getEntityId());
        
        NotificationEvent event = NotificationEvent.builder()
                .eventType(request.getEventType())
                .entityType(request.getEntityType())
                .entityId(request.getEntityId())
                .payload(request.getPayload())
                .severity(request.getSeverity())
                .occurredAt(request.getOccurredAt())
                .createdAt(LocalDateTime.now())
                .build();
        
        event = eventRepository.save(event);
        
        // Auto-generate jobs for IN_APP channel based on event payload
        List<NotificationJob> jobs = generateNotificationJobs(event);

        // Publish the jobs due now (PENDING) once their rows are committed. SCHEDULED jobs (digest preference)
        // are delivered by NotificationDigestScheduler, never here.
        publishAfterCommit(jobs.stream()
                .filter(job -> job.getStatus() == NotificationStatus.PENDING)
                .toList());

        auditService.log(AuditCategory.SYSTEM, event.getId(), "CREATE_NOTIFICATION_EVENT",
                AuditLevel.REGULAR, resolveCurrentEmployee(),
                "Type: " + event.getEventType() + ", entity: " + event.getEntityType() + "/" + event.getEntityId());

        return mapToEventResponse(event);
    }
    
    /**
     * Hands the jobs to Kafka after the surrounding transaction commits, so the consumer never looks for a job row
     * that is not visible yet (and nothing is sent for a transaction that rolls back). Without a transaction the
     * rows are already committed and the jobs are published at once.
     */
    private void publishAfterCommit(List<NotificationJob> jobs) {
        if (jobs.isEmpty()) {
            return;
        }
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    jobs.forEach(NotificationServiceImpl.this::handOff);
                }
            });
        } else {
            jobs.forEach(this::handOff);
        }
    }

    /**
     * Hands one job to the producer. If the send cannot even be queued (executor full), the job simply stays
     * PENDING and the re-publisher sends it; the business request that created it is never failed by this.
     */
    private void handOff(NotificationJob job) {
        try {
            kafkaProducer.publishJob(job);
        } catch (RuntimeException e) {
            log.warn("Notification job {} not queued for sending ({}); the re-publisher will retry it",
                    job.getId(), e.getMessage());
        }
    }

    private List<NotificationJob> generateNotificationJobs(NotificationEvent event) {
        // Extract recipient info from payload if available
        Object recipientIdObj = event.getPayload().get("recipientId");
        Object recipientTypeObj = event.getPayload().get("recipientType");
        
        if (recipientIdObj != null && recipientTypeObj != null) {
            try {
                Long recipientId = Long.parseLong(recipientIdObj.toString());
                RecipientType recipientType = RecipientType.valueOf(recipientTypeObj.toString());
                
                // IN_APP job with preference checks; an EMAIL job too when the recipient opted in to EMAIL,
                // and a PUSH job when they use the mobile app
                List<NotificationJob> jobs = new java.util.ArrayList<>();
                createJobForRecipient(event, recipientType, recipientId, NotificationChannel.IN_APP).ifPresent(jobs::add);
                if (emailEnabled(event, recipientType, recipientId)) {
                    createJobForRecipient(event, recipientType, recipientId, NotificationChannel.EMAIL).ifPresent(jobs::add);
                }
                // PUSH needs a phone with the app; registering one is the opt-in, a PUSH preference can turn it off
                if (recipientType == RecipientType.EMPLOYEE && !pushDeviceRepository.findReachable(recipientId).isEmpty()) {
                    createJobForRecipient(event, recipientType, recipientId, NotificationChannel.PUSH).ifPresent(jobs::add);
                }
                return jobs;
            } catch (Exception e) {
                log.warn("Failed to parse recipient info from event payload: {}", e.getMessage());
            }
        }
        return List.of();
    }
    
    /**
     * EMAIL is off by default (issue 025): an EMAIL job is created only when the recipient has an enabled EMAIL
     * preference for this event type, or for ALL. Roles have no address and never get email.
     */
    private boolean emailEnabled(NotificationEvent event, RecipientType recipientType, Long recipientId) {
        if (recipientType == RecipientType.ROLE) {
            return false;
        }
        return preferenceRepository.findByPrincipalTypeAndPrincipalIdAndEventTypeAndChannel(
                        toPrincipalType(recipientType), recipientId, event.getEventType(), NotificationChannel.EMAIL)
                .or(() -> preferenceRepository.findByPrincipalTypeAndPrincipalIdAndEventTypeAndChannel(
                        toPrincipalType(recipientType), recipientId,
                        com.wheelshiftpro.enums.notifications.NotificationEventType.ALL, NotificationChannel.EMAIL))
                .map(p -> Boolean.TRUE.equals(p.getEnabled()))
                .orElse(false);
    }

    private Optional<NotificationJob> createJobForRecipient(NotificationEvent event, RecipientType recipientType,
                                      Long recipientId, NotificationChannel channel) {
        // 1. CHECK OPT-OUT & FETCH PREFERENCE
        NotificationPreference preference = preferenceRepository
            .findByPrincipalTypeAndPrincipalIdAndEventTypeAndChannel(
                toPrincipalType(recipientType), 
                recipientId,
                event.getEventType(),
                channel
            )
            .or(() -> preferenceRepository.findByPrincipalTypeAndPrincipalIdAndEventTypeAndChannel(
                toPrincipalType(recipientType), 
                recipientId,
                com.wheelshiftpro.enums.notifications.NotificationEventType.ALL,
                channel
            ))
            .orElse(null);
        
        // Skip if explicitly disabled
        if (preference != null && Boolean.FALSE.equals(preference.getEnabled())) {
            log.debug("Channel {} disabled for recipient {}:{}", 
                channel, recipientType, recipientId);
            return Optional.empty();
        }
        
        // 2. CHECK SEVERITY THRESHOLD
        if (preference != null && preference.getSeverityThreshold() != null) {
            if (event.getSeverity().ordinal() < preference.getSeverityThreshold().ordinal()) {
                log.debug("Event severity {} below threshold {} for recipient {}:{}",
                    event.getSeverity(), preference.getSeverityThreshold(),
                    recipientType, recipientId);
                return Optional.empty();
            }
        }
        
        // 3. HANDLE DIGEST FREQUENCY
        LocalDateTime scheduledFor = null;
        NotificationStatus initialStatus = NotificationStatus.PENDING;
        if (preference != null && preference.getFrequency() == NotificationFrequency.DIGEST) {
            scheduledFor = calculateNextDigestTime();
            initialStatus = NotificationStatus.SCHEDULED;
            log.debug("Digest mode: scheduling notification for {}", scheduledFor);
        }
        
        // 4. BUILD DEDUP KEY
        String dedupKey = generateDedupKey(event.getId(), recipientType, recipientId, channel);
        
        // 5. CHECK DEDUP
        if (jobRepository.existsByDedupKey(dedupKey)) {
            log.debug("Notification job already exists with dedupKey: {}", dedupKey);
            return Optional.empty();
        }
        
        // 6. CREATE JOB
        NotificationJob job = NotificationJob.builder()
                .event(event)
                .recipientType(recipientType)
                .recipientId(recipientId)
                .channel(channel)
                .status(initialStatus)
                .scheduledFor(scheduledFor)
                .dedupKey(dedupKey)
                .retries(0)
                .createdAt(LocalDateTime.now())
                .updatedAt(LocalDateTime.now())
                .build();
        
        jobRepository.save(job);
        log.debug("Created notification job: id={}, status={}, scheduledFor={}", 
            job.getId(), initialStatus, scheduledFor);
        return Optional.of(job);
    }
    
    private String generateDedupKey(Long eventId, RecipientType recipientType,
                                    Long recipientId, NotificationChannel channel) {
        return String.format("%d-%s-%d-%s", eventId, recipientType, recipientId, channel);
    }
    
    private PrincipalType toPrincipalType(RecipientType recipientType) {
        return switch (recipientType) {
            case EMPLOYEE -> PrincipalType.EMPLOYEE;
            case CLIENT -> PrincipalType.CLIENT;
            case ROLE -> PrincipalType.ROLE;
        };
    }
    
    private LocalDateTime calculateNextDigestTime() {
        // Default: next 9 AM
        LocalDateTime now = LocalDateTime.now();
        LocalTime digestTime = LocalTime.of(9, 0);
        LocalDateTime next9AM = now.toLocalDate().atTime(digestTime);
        if (now.toLocalTime().isAfter(digestTime)) {
            next9AM = next9AM.plusDays(1);
        }
        return next9AM;
    }

    private void validateNotificationOwnership(NotificationJob job) {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !(auth.getPrincipal() instanceof EmployeeUserDetails u)) return;
        boolean notificationAdmin = auth.getAuthorities().stream()
                .anyMatch(a -> a.getAuthority().equals(Perm.NOTIFICATIONS_ADMIN));
        if (!notificationAdmin && !Objects.equals(job.getRecipientId(), u.getId())) {
            throw new ForbiddenException(
                    "You can only manage your own notifications", "NOT_NOTIFICATION_RECIPIENT");
        }
    }

    private Employee resolveCurrentEmployee() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof EmployeeUserDetails u) {
            return employeeRepository.getReferenceById(u.getId());
        }
        return null;
    }
    
    @Override
    @Transactional(rollbackFor = Exception.class)
    public NotificationJobResponse createNotificationJob(CreateNotificationJobRequest request) {
        log.info("Creating notification job: eventId={}, recipientType={}, recipientId={}, channel={}",
                request.getEventId(), request.getRecipientType(), request.getRecipientId(), request.getChannel());

        NotificationEvent event = eventRepository.findById(request.getEventId())
                .orElseThrow(() -> new ResourceNotFoundException("NotificationEvent", "id", request.getEventId()));

        String dedupKey = generateDedupKey(request.getEventId(), request.getRecipientType(),
                request.getRecipientId(), request.getChannel());

        // Return existing job unchanged (idempotent)
        Optional<NotificationJob> existing = jobRepository.findByDedupKey(dedupKey);
        if (existing.isPresent()) {
            return mapToJobResponse(existing.get());
        }

        NotificationJob job = NotificationJob.builder()
                .event(event)
                .recipientType(request.getRecipientType())
                .recipientId(request.getRecipientId())
                .channel(request.getChannel())
                .status(NotificationStatus.PENDING)
                .scheduledFor(request.getScheduledFor())
                .dedupKey(dedupKey)
                .retries(0)
                .createdAt(LocalDateTime.now())
                .updatedAt(LocalDateTime.now())
                .build();

        job = jobRepository.save(job);
        // Deliver it like any generated job (previously admin-created jobs were stored and never sent)
        if (job.getStatus() == NotificationStatus.PENDING
                && (job.getScheduledFor() == null || !job.getScheduledFor().isAfter(LocalDateTime.now()))) {
            publishAfterCommit(List.of(job));
        }

        auditService.log(AuditCategory.SYSTEM, job.getId(), "CREATE_NOTIFICATION_JOB",
                AuditLevel.REGULAR, resolveCurrentEmployee(), "dedupKey: " + dedupKey);

        return mapToJobResponse(job);
    }
    
    @Override
    @Transactional(readOnly = true)
    public Page<NotificationJobResponse> getNotificationsForRecipient(
            RecipientType recipientType, Long recipientId, NotificationChannel channel, Pageable pageable) {
        
        Page<NotificationJob> jobs = jobRepository.findByRecipientTypeAndRecipientIdAndChannelOrderByCreatedAtDesc(
                recipientType, recipientId, channel, pageable);
        
        return jobs.map(this::mapToJobResponseWithDetails);
    }
    
    @Override
    @Transactional(readOnly = true)
    public NotificationJobResponse getNotificationById(Long jobId) {
        NotificationJob job = jobRepository.findById(jobId)
                .orElseThrow(() -> new ResourceNotFoundException("NotificationJob", "id", jobId));

        return mapToJobResponseWithDetails(job);
    }
    
    @Override
    @Transactional(rollbackFor = Exception.class)
    public NotificationJobResponse markNotificationAsRead(Long jobId) {
        NotificationJob job = jobRepository.findById(jobId)
                .orElseThrow(() -> new ResourceNotFoundException("NotificationJob", "id", jobId));

        validateNotificationOwnership(job);

        // Read state only: sentAt/status describe delivery and are left alone
        if (job.getReadAt() == null) {
            job.setReadAt(LocalDateTime.now());
            job = jobRepository.save(job);

            auditService.log(AuditCategory.SYSTEM, jobId, "MARK_AS_READ",
                    AuditLevel.REGULAR, resolveCurrentEmployee(),
                    "Notification " + jobId + " marked as read for recipient " + job.getRecipientId());
        }

        // Opened from the phone's push notification: the same item in the inbox is read too
        if (job.getChannel() == NotificationChannel.PUSH) {
            jobRepository.findByDedupKey(generateDedupKey(job.getEvent().getId(), job.getRecipientType(),
                            job.getRecipientId(), NotificationChannel.IN_APP))
                    .filter(inbox -> inbox.getReadAt() == null)
                    .ifPresent(inbox -> {
                        inbox.setReadAt(LocalDateTime.now());
                        jobRepository.save(inbox);
                    });
        }

        return mapToJobResponse(job);
    }
    
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void markAllNotificationsAsRead(RecipientType recipientType, Long recipientId, NotificationChannel channel) {
        // Every unread job, whatever its delivery status (PENDING, SCHEDULED or already SENT)
        int marked = jobRepository.markAllRead(recipientType, recipientId, channel, LocalDateTime.now());
        log.info("Marked {} notifications as read for recipient: {}:{}", marked, recipientType, recipientId);

        auditService.log(AuditCategory.SYSTEM, recipientId, "MARK_ALL_AS_READ",
                AuditLevel.REGULAR, resolveCurrentEmployee(),
                "All " + marked + " notifications marked as read for recipient " + recipientId);
    }
    
    @Override
    @Transactional(readOnly = true)
    public NotificationStatsResponse getNotificationStats(RecipientType recipientType, Long recipientId) {
        // (A null status in the derived count query meant "status IS NULL", so the total was always 0.)
        Long total = jobRepository.countByRecipientTypeAndRecipientId(recipientType, recipientId);
        Long pending = jobRepository.countByRecipientTypeAndRecipientIdAndStatus(
                recipientType, recipientId, NotificationStatus.PENDING);
        Long sent = jobRepository.countByRecipientTypeAndRecipientIdAndStatus(
                recipientType, recipientId, NotificationStatus.SENT);
        Long failed = jobRepository.countByRecipientTypeAndRecipientIdAndStatus(
                recipientType, recipientId, NotificationStatus.FAILED);
        Long cancelled = jobRepository.countByRecipientTypeAndRecipientIdAndStatus(
                recipientType, recipientId, NotificationStatus.CANCELLED);
        Long unread = jobRepository.countUnreadNotifications(
                recipientType, recipientId, NotificationChannel.IN_APP);
        
        return NotificationStatsResponse.builder()
                .totalNotifications(total != null ? total : 0L)
                .unreadNotifications(unread != null ? unread : 0L)
                .pendingNotifications(pending != null ? pending : 0L)
                .sentNotifications(sent != null ? sent : 0L)
                .failedNotifications(failed != null ? failed : 0L)
                .cancelledNotifications(cancelled != null ? cancelled : 0L)
                .build();
    }
    
    @Override
    @Transactional(readOnly = true)
    public Long getUnreadCount(RecipientType recipientType, Long recipientId, NotificationChannel channel) {
        Long count = jobRepository.countUnreadNotifications(recipientType, recipientId, channel);
        return count != null ? count : 0L;
    }
    
    @Override
    @Transactional(readOnly = true)
    public Page<NotificationEventResponse> getAllEvents(Pageable pageable) {
        return eventRepository.findAllByOrderByOccurredAtDesc(pageable)
                .map(this::mapToEventResponse);
    }
    
    private NotificationEventResponse mapToEventResponse(NotificationEvent event) {
        return NotificationEventResponse.builder()
                .id(event.getId())
                .eventType(event.getEventType())
                .entityType(event.getEntityType())
                .entityId(event.getEntityId())
                .payload(event.getPayload())
                .severity(event.getSeverity())
                .occurredAt(event.getOccurredAt())
                .createdAt(event.getCreatedAt())
                .build();
    }
    
    private NotificationJobResponse mapToJobResponse(NotificationJob job) {
        return NotificationJobResponse.builder()
                .id(job.getId())
                .eventId(job.getEvent().getId())
                .recipientType(job.getRecipientType())
                .recipientId(job.getRecipientId())
                .channel(job.getChannel())
                .status(job.getStatus())
                .scheduledFor(job.getScheduledFor())
                .dedupKey(job.getDedupKey())
                .retries(job.getRetries())
                .lastError(job.getLastError())
                .sentAt(job.getSentAt())
                .readAt(job.getReadAt())
                .read(job.getReadAt() != null)
                .createdAt(job.getCreatedAt())
                .updatedAt(job.getUpdatedAt())
                .build();
    }
    
    private NotificationJobResponse mapToJobResponseWithDetails(NotificationJob job) {
        NotificationEvent event = job.getEvent();
        
        // Render template with event payload
        String title = "";
        String message = "";
        
        try {
            NotificationTemplate template = templateRepository
                    .findLatestByNameAndChannelAndLocale(event.getEventType().getTemplateName(), job.getChannel(), "en")
                    .orElse(null);
            
            if (template != null) {
                title = template.getSubject();
                message = templateService.renderTemplate(template.getContent(), event.getPayload());
            } else {
                // Fallback rendering
                title = event.getEventType().name();
                message = event.getPayload().toString();
            }
        } catch (Exception e) {
            log.warn("Failed to render template for job {}: {}", job.getId(), e.getMessage());
            title = event.getEventType().name();
            message = "Notification available";
        }
        
        return NotificationJobResponse.builder()
                .id(job.getId())
                .eventId(event.getId())
                .recipientType(job.getRecipientType())
                .recipientId(job.getRecipientId())
                .channel(job.getChannel())
                .status(job.getStatus())
                .scheduledFor(job.getScheduledFor())
                .dedupKey(job.getDedupKey())
                .retries(job.getRetries())
                .lastError(job.getLastError())
                .sentAt(job.getSentAt())
                .readAt(job.getReadAt())
                .read(job.getReadAt() != null)
                .createdAt(job.getCreatedAt())
                .updatedAt(job.getUpdatedAt())
                .title(title)
                .message(message)
                .eventType(event.getEventType())
                .severity(event.getSeverity())
                .entityType(event.getEntityType())
                .entityId(event.getEntityId())
                .build();
    }
}
